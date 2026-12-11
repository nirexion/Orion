package com.example.orion.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.OrionEmergencyStopBus
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.OrionDatabase
import com.example.data.local.OrionPreferencesStore
import com.example.data.local.OrionUserPreferences
import com.example.orion.accessibility.AccessibilityRuntimeSnapshot
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.core.AgentLoopPhase
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.OrionSecureCredentialVault
import com.example.orion.orchestrator.OrionTaskOrchestrator
import com.example.orion.reasoning.AiProviderConfig
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.orion.spike.SpikeWorkspaceSnapshot
import com.example.overlay.OrionOverlayBus
import com.example.overlay.OverlayBridgeState
import com.example.ui.components.OrionOrbState
import com.example.vision.OrionVisionService
import com.example.vision.OrionVisionStateHolder
import com.example.vision.VisionPerceptionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class OrionTab(val route: String, val label: String) {
    HOME("home", "Home"),
    MISSIONS("missions", "Missions"),
    VISION("vision", "Vision"),
    ACTIVITY("activity", "Activity"),
    SETTINGS("settings", "Settings")
}

data class ProviderPreset(
    val providerId: String,
    val displayName: String,
    val defaultModel: String,
    val defaultEndpoint: String,
    val isLocal: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class OrionAgentViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = OrionDatabase.getInstance(appContext).orionDao()
    private val prefsStore = OrionPreferencesStore(appContext)
    val credentialVault = OrionSecureCredentialVault(appContext)
    val orchestrator = OrionTaskOrchestrator(appContext, dao, viewModelScope)

    val providerPresets: List<ProviderPreset> = listOf(
        ProviderPreset(
            providerId = "GEMINI",
            displayName = "Google Gemini REST",
            defaultModel = "gemini-2.5-flash",
            defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        ),
        ProviderPreset(
            providerId = "OPENAI",
            displayName = "OpenAI",
            defaultModel = "gpt-4o",
            defaultEndpoint = "https://api.openai.com/v1/chat/completions"
        ),
        ProviderPreset(
            providerId = "ANTHROPIC",
            displayName = "Anthropic Claude",
            defaultModel = "claude-3-5-sonnet-latest",
            defaultEndpoint = "https://api.anthropic.com/v1/messages"
        ),
        ProviderPreset(
            providerId = "OLLAMA",
            displayName = "Local Ollama / vLLM",
            defaultModel = "qwen2.5:7b",
            defaultEndpoint = "http://127.0.0.1:11434/v1/chat/completions",
            isLocal = true
        ),
        ProviderPreset(
            providerId = "CUSTOM",
            displayName = "Custom OpenAI-Compatible",
            defaultModel = "custom-multimodal-model",
            defaultEndpoint = "https://openrouter.ai/api/v1/chat/completions"
        )
    )

    private val _currentTab = MutableStateFlow(OrionTab.HOME)
    val currentTab: StateFlow<OrionTab> = _currentTab.asStateFlow()

    private val _missionInputText = MutableStateFlow("")
    val missionInputText: StateFlow<String> = _missionInputText.asStateFlow()

    private val _activityFilter = MutableStateFlow("ALL")
    val activityFilter: StateFlow<String> = _activityFilter.asStateFlow()

    private val _selectedMissionId = MutableStateFlow<Long?>(null)
    val selectedMissionId: StateFlow<Long?> = _selectedMissionId.asStateFlow()

    private val _configuredProviders = MutableStateFlow(credentialVault.listConfiguredProviders())
    val configuredProviders: StateFlow<Set<String>> = _configuredProviders.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    val userPreferences: StateFlow<OrionUserPreferences> = prefsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionUserPreferences())

    val commandCenterState: StateFlow<CommandCenterUiState> = orchestrator.commandCenterState
    val spikeWorkspace: StateFlow<SpikeWorkspaceSnapshot> = orchestrator.spikeWorkspace
    val accessibilitySnapshot: StateFlow<AccessibilityRuntimeSnapshot> = OrionAccessibilityStateBus.snapshot
    val visionState: StateFlow<VisionPerceptionState> = OrionVisionStateHolder.state
    val overlayState: StateFlow<OverlayBridgeState> = OrionOverlayBus.state

    val persistedMissions: StateFlow<List<AgentTaskEntity>> = dao.observeAgentTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val inspectedMissionSteps: StateFlow<List<AgentStepEntity>> = combine(
        _selectedMissionId,
        commandCenterState,
        persistedMissions
    ) { selectedId, cmd, missions ->
        selectedId ?: cmd.activeMissionId ?: missions.firstOrNull()?.id
    }.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else dao.observeStepsForTask(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntity>> = dao.observeRecentAuditLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryFacts: StateFlow<List<MemoryFactEntity>> = dao.observeMemoryFacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val orbState: StateFlow<OrionOrbState> = commandCenterState.combine(accessibilitySnapshot) { cmd, _ ->
        when (cmd.phase) {
            AgentLoopPhase.AWAITING_APPROVAL,
            AgentLoopPhase.AWAITING_USER_INTERVENTION,
            AgentLoopPhase.RECOVERING,
            AgentLoopPhase.EMERGENCY_STOPPED,
            AgentLoopPhase.FAILED -> OrionOrbState.WARNING
            AgentLoopPhase.OBSERVING,
            AgentLoopPhase.UNDERSTANDING,
            AgentLoopPhase.PLANNING -> OrionOrbState.THINKING
            AgentLoopPhase.ACTING,
            AgentLoopPhase.VERIFYING -> OrionOrbState.EXECUTING_PRO
            else -> OrionOrbState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionOrbState.IDLE)

    init {
        OrionEmergencyStopBus.onEmergencyStopRequested = {
            orchestrator.triggerEmergencyStop()
        }
        OrionOverlayBus.onCancelTaskRequested = {
            orchestrator.triggerEmergencyStop()
        }
        OrionOverlayBus.onPauseResumeRequested = {
            orchestrator.togglePauseResume()
        }
        OrionOverlayBus.onApprovePendingRequested = {
            orchestrator.respondToPendingApproval(true)
        }
        OrionOverlayBus.onRefreshObservationRequested = {
            orchestrator.refreshLiveObservationNow()
        }
        OrionOverlayBus.onQuickPromptSubmitted = { objective ->
            planMissionFromInput(objective)
        }
        viewModelScope.launch {
            userPreferences.collect { prefs ->
                orchestrator.updateSpikeConfig(prefs.colabNotebookUrl, prefs.spikeDriveRootPath)
                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = prefs.reasoningModelId,
                        selectedModelDisplay = prefs.reasoningModelId,
                        activeProviderId = prefs.reasoningProviderId
                    )
                }
                com.example.overlay.OrionOverlayService.syncTelemetry(appContext)
            }
        }
        viewModelScope.launch {
            commandCenterState.collect { cmd ->
                OrionOverlayBus.updateState {
                    it.copy(
                        taskStatusText = "${cmd.phase.label} • ${cmd.completedSteps}/${cmd.totalSteps} verified",
                        lastMiniChatReply = cmd.aiReasoningSummary,
                        hasPendingApproval = cmd.pendingApproval != null
                    )
                }
                com.example.overlay.OrionOverlayService.syncTelemetry(appContext)
            }
        }
    }

    fun selectTab(tab: OrionTab) {
        _currentTab.value = tab
    }

    fun updateMissionInput(text: String) {
        _missionInputText.value = text
    }

    fun setActivityFilter(filter: String) {
        _activityFilter.value = filter
    }

    fun selectMissionForInspection(taskId: Long) {
        _selectedMissionId.value = taskId
    }

    fun dismissToast() {
        _toastBanner.value = null
    }

    fun refreshScreenObservation() {
        orchestrator.refreshLiveObservationNow()
    }

    fun planMissionFromInput(customObjective: String? = null) {
        val objective = (customObjective ?: _missionInputText.value).trim()
        if (objective.isEmpty()) {
            _toastBanner.value = "Enter a natural-language objective for ORION first."
            return
        }
        _missionInputText.value = objective
        orchestrator.generateMissionPlanPreview(
            objective = objective,
            providerConfig = buildCurrentProviderConfig()
        )
        _currentTab.value = OrionTab.MISSIONS
    }

    fun planSpikeAutonomousMission() {
        val prompt = "Continue developing my SPIKE LLM project autonomously: open Google Colab notebook, mount Google Drive, inspect SPIKE/teacher_student_v2 workspace, create missing folders safely, validate Qwen teacher & tokenizer vocab IDs, and continue training without overwriting original weights."
        _missionInputText.value = prompt
        orchestrator.generateMissionPlanPreview(
            objective = prompt,
            providerConfig = buildCurrentProviderConfig()
        )
        _currentTab.value = OrionTab.MISSIONS
    }

    fun authorizeAndStartMission() {
        val prefs = userPreferences.value
        orchestrator.authorizeAndLaunchDraftMission(
            providerConfig = buildCurrentProviderConfig(),
            maxRetries = prefs.maxRetryLimit
        )
        _currentTab.value = OrionTab.HOME
    }

    fun resumeMission(taskId: Long) {
        val prefs = userPreferences.value
        orchestrator.resumePersistedMission(
            taskId = taskId,
            providerConfig = buildCurrentProviderConfig(),
            maxRetries = prefs.maxRetryLimit
        )
        _currentTab.value = OrionTab.HOME
    }

    fun respondToApproval(approved: Boolean) {
        orchestrator.respondToPendingApproval(approved)
    }

    fun togglePauseResume() {
        orchestrator.togglePauseResume()
    }

    fun triggerEmergencyStop() {
        orchestrator.triggerEmergencyStop()
        _toastBanner.value = "Emergency Stop activated. All autonomous actions halted."
    }

    fun startLiveMediaProjection(resultCode: Int, resultData: Intent) {
        OrionVisionService.startWithConsent(appContext, resultCode, resultData)
    }

    fun stopLiveMediaProjection() {
        OrionVisionService.stopCapture(appContext)
    }

    fun analyzeImportedScreenshot(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.analyzeImageUriWithMlKit(appContext, uri)
            orchestrator.refreshLiveObservationNow()
        }
    }

    fun saveProviderConfig(
        providerId: String,
        modelId: String,
        endpointUrl: String,
        apiKeyInput: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setReasoningProvider(providerId, modelId, endpointUrl)
            if (apiKeyInput.isNotBlank()) {
                val ok = credentialVault.saveApiKey(providerId, apiKeyInput)
                _configuredProviders.value = credentialVault.listConfiguredProviders()
                _toastBanner.value = if (ok) {
                    "Encrypted $providerId credentials saved in AndroidKeyStore."
                } else {
                    "Saved endpoint, but AndroidKeyStore encryption failed on this device."
                }
            } else {
                _toastBanner.value = "Active AI provider updated to $providerId ($modelId)."
            }
        }
    }

    fun clearProviderApiKey(providerId: String) {
        credentialVault.clearApiKey(providerId)
        _configuredProviders.value = credentialVault.listConfiguredProviders()
        _toastBanner.value = "Removed stored API key for $providerId."
    }

    fun saveSpikeSettings(
        colabUrl: String,
        driveRoot: String,
        maxRetries: Int,
        preserveWeightsLock: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setSpikeConfiguration(colabUrl, driveRoot, maxRetries, preserveWeightsLock)
            _toastBanner.value = "SPIKE workspace & safety configuration saved."
        }
    }

    fun addManualMemoryNote(title: String, content: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = "WORKFLOW",
                    title = title.trim(),
                    content = content.trim(),
                    linkedModelId = userPreferences.value.reasoningModelId,
                    linkedProviderId = userPreferences.value.reasoningProviderId,
                    isPinned = true
                )
            )
            _toastBanner.value = "Saved directive to ORION Memory Engine."
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteMemoryFact(factId)
        }
    }

    private fun buildCurrentProviderConfig(): AiProviderConfig {
        val prefs = userPreferences.value
        val preset = providerPresets.find { it.providerId == prefs.reasoningProviderId }
            ?: providerPresets.first()
        return AiProviderConfig(
            providerId = prefs.reasoningProviderId,
            displayName = preset.displayName,
            modelId = prefs.reasoningModelId,
            endpointUrl = prefs.reasoningEndpointUrl,
            apiKey = credentialVault.getApiKey(prefs.reasoningProviderId),
            isLocalModel = preset.isLocal
        )
    }

    override fun onCleared() {
        OrionEmergencyStopBus.onEmergencyStopRequested = null
        super.onCleared()
    }
}
