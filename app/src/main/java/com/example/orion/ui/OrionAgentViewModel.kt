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
import com.example.orion.bridge.BridgeProviderConfig
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationBridgeManager
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ProviderBridgeSessionState
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.core.AgentLoopPhase
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.OrionSecureCredentialVault
import com.example.orion.engines.OrionObservationEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.orchestrator.OrionTaskOrchestrator
import com.example.orion.reasoning.AiProviderConfig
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

/**
 * Exact 5-Tab Navigation Architecture (Section 11):
 * 1. Bridge     — AI connection and current provider-owned session
 * 2. Vision     — Live authorized screen observation
 * 3. Automation — Active task and verified action execution
 * 4. Activity   — Operational logs and recovery
 * 5. Settings   — Provider, permissions, and security
 */
enum class OrionTab(val route: String, val label: String) {
    BRIDGE("bridge", "Bridge"),
    VISION("vision", "Vision"),
    AUTOMATION("automation", "Automation"),
    ACTIVITY("activity", "Activity"),
    SETTINGS("settings", "Settings")
}

@OptIn(ExperimentalCoroutinesApi::class)
class OrionAgentViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = OrionDatabase.getInstance(appContext).orionDao()
    private val prefsStore = OrionPreferencesStore(appContext)
    val credentialVault = OrionSecureCredentialVault(appContext)

    val bridgeManager = ConversationBridgeManager(
        onPersistConversationPointer = { providerId, convId, respId ->
            prefsStore.saveProviderConversationPointer(providerId, convId, respId)
        }
    )

    val orchestrator = OrionTaskOrchestrator(appContext, dao, bridgeManager, viewModelScope)

    val providerTypes: List<BridgeProviderType> = BridgeProviderType.entries

    private val _currentTab = MutableStateFlow(OrionTab.BRIDGE)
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

    val bridgeSessionState: StateFlow<ProviderBridgeSessionState> = bridgeManager.sessionState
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
            AgentLoopPhase.UNSUPPORTED_BLOCKED,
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
            orchestrator.refreshLiveObservationNow(requestVisualFrame = true)
        }
        OrionOverlayBus.onQuickPromptSubmitted = { objective ->
            planMissionFromInput(objective)
        }

        viewModelScope.launch {
            userPreferences.collect { prefs ->
                val providerType = BridgeProviderType.fromId(prefs.reasoningProviderId)
                val ownership = runCatching {
                    ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode)
                }.getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
                val obsMode = ObservationCaptureMode.fromCode(prefs.observationCaptureMode)
                val retPolicy = ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy)

                OrionVisionStateHolder.configurePolicies(obsMode, retPolicy)
                orchestrator.updateSpikeConfig(
                    prefs.colabNotebookUrl,
                    prefs.spikeDriveRootPath,
                    prefs.preserveOriginalWeightsLock
                )
                bridgeManager.hydrateFromPreferences(
                    providerType = providerType,
                    modelId = prefs.reasoningModelId,
                    ownershipMode = ownership,
                    hasApiKey = !credentialVault.getApiKey(providerType.id).isNullOrBlank(),
                    savedConversationId = prefs.providerConversationId,
                    savedLastResponseId = prefs.lastProviderResponseId
                )

                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = prefs.reasoningModelId,
                        selectedModelDisplay = "${providerType.displayName} • ${prefs.reasoningModelId}",
                        activeProviderId = providerType.id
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

    fun dismissToast() {
        _toastBanner.value = null
    }

    fun refreshScreenObservation(requestVisualFrame: Boolean = true) {
        orchestrator.refreshLiveObservationNow(requestVisualFrame = requestVisualFrame)
    }

    fun observeAndSendToSelectedAi(customPrompt: String = "") {
        val objective = customPrompt.ifBlank { _missionInputText.value }
        orchestrator.observeAndSendToSelectedAi(
            objective = objective,
            bridgeConfig = buildCurrentBridgeConfig()
        )
    }

    fun launchLiveAiBridgeSession(customObjective: String? = null) {
        val objective = (customObjective ?: _missionInputText.value).trim()
        if (objective.isEmpty()) {
            _toastBanner.value = "Enter an objective first, or choose the SPIKE or Colab Verification mission."
            return
        }
        _missionInputText.value = objective
        orchestrator.launchLiveAiControlledBridgeSession(
            objective = objective,
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = userPreferences.value.maxRetryLimit
        )
        _currentTab.value = OrionTab.BRIDGE
    }

    fun handoffCurrentScreenToChatGptApp() {
        val observer = OrionObservationEngine(appContext)
        val understandingEngine = OrionUiUnderstandingEngine()
        val observed = observer.observeCurrentScreen(requestVisualFrame = false)
        val understood = understandingEngine.understand(observed)
        val (_, msg) = bridgeManager.launchExplicitChatGptAppHandoff(
            context = appContext,
            objective = _missionInputText.value,
            observed = observed,
            understanding = understood
        )
        _toastBanner.value = msg
    }

    fun planMissionFromInput(customObjective: String? = null) {
        val objective = (customObjective ?: _missionInputText.value).trim()
        if (objective.isEmpty()) {
            _toastBanner.value = "Enter an objective for ORION first."
            return
        }
        _missionInputText.value = objective
        orchestrator.generateMissionPlanPreview(
            objective = objective,
            providerConfig = buildLegacyReasoningConfig()
        )
        _currentTab.value = OrionTab.AUTOMATION
    }

    fun planSpikeAutonomousMission() {
        val prompt = "Continue developing my SPIKE LLM project."
        _missionInputText.value = prompt
        orchestrator.generateMissionPlanPreview(
            objective = prompt,
            providerConfig = buildLegacyReasoningConfig()
        )
        _currentTab.value = OrionTab.AUTOMATION
    }

    fun planColabVerificationMission() {
        val prompt = "Open Google Colab, inspect notebook state, execute harmless Python test cell, and verify output."
        _missionInputText.value = prompt
        orchestrator.generateMissionPlanPreview(
            objective = prompt,
            providerConfig = buildLegacyReasoningConfig(),
            isColabVerificationCell = true
        )
        _currentTab.value = OrionTab.AUTOMATION
    }

    fun authorizeAndStartMission() {
        val prefs = userPreferences.value
        orchestrator.authorizeAndLaunchDraftMission(
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = prefs.maxRetryLimit
        )
        _currentTab.value = OrionTab.BRIDGE
    }

    fun resumeMission(taskId: Long) {
        val prefs = userPreferences.value
        orchestrator.resumePersistedMission(
            taskId = taskId,
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = prefs.maxRetryLimit
        )
        _currentTab.value = OrionTab.BRIDGE
    }

    fun respondToApproval(approved: Boolean) {
        orchestrator.respondToPendingApproval(approved)
    }

    fun togglePauseResume() {
        orchestrator.togglePauseResume()
    }

    fun triggerEmergencyStop() {
        orchestrator.triggerEmergencyStop()
        _toastBanner.value = "Emergency Stop activated. All Android actions halted immediately."
    }

    fun terminateActiveSession() {
        orchestrator.triggerEmergencyStop()
        OrionVisionStateHolder.purgeTemporaryScreenshots("Session terminated; temporary screenshots purged.")
        viewModelScope.launch(Dispatchers.IO) {
            bridgeManager.resetProviderConversation(userPreferences.value.reasoningProviderId)
            _toastBanner.value = "Bridge session terminated and temporary screenshots purged."
        }
    }

    fun startLiveMediaProjection(resultCode: Int, resultData: Intent) {
        OrionVisionService.startWithConsent(appContext, resultCode, resultData)
    }

    fun stopLiveMediaProjection() {
        OrionVisionService.stopCapture(appContext)
    }

    fun purgeTemporaryScreenshots() {
        OrionVisionStateHolder.purgeTemporaryScreenshots("Temporary screenshots purged manually.")
        _toastBanner.value = "Temporary screenshot cache cleared."
    }

    fun analyzeImportedScreenshot(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.analyzeImageUriWithMlKit(appContext, uri)
            orchestrator.refreshLiveObservationNow(requestVisualFrame = false)
        }
    }

    fun updateObservationPolicies(
        captureMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setObservationPolicies(captureMode, retentionPolicy)
            _toastBanner.value = "Observation: ${captureMode.label} • Retention: ${retentionPolicy.label}"
        }
    }

    fun saveProviderConfig(
        providerId: String,
        modelId: String,
        endpointUrl: String,
        apiKeyInput: String,
        ownershipMode: ConversationOwnershipMode,
        enableStreaming: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setReasoningProvider(
                providerId = providerId,
                modelId = modelId,
                endpointUrl = endpointUrl,
                ownershipMode = ownershipMode,
                enableStreaming = enableStreaming
            )
            if (apiKeyInput.isNotBlank()) {
                val ok = credentialVault.saveApiKey(providerId, apiKeyInput)
                _configuredProviders.value = credentialVault.listConfiguredProviders()
                val pType = BridgeProviderType.fromId(providerId)
                bridgeManager.hydrateFromPreferences(
                    providerType = pType,
                    modelId = modelId,
                    ownershipMode = ownershipMode,
                    hasApiKey = ok,
                    savedConversationId = userPreferences.value.providerConversationId,
                    savedLastResponseId = userPreferences.value.lastProviderResponseId
                )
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
        val prefs = userPreferences.value
        val pType = BridgeProviderType.fromId(prefs.reasoningProviderId)
        val ownership = runCatching { ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode) }
            .getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
        bridgeManager.hydrateFromPreferences(
            providerType = pType,
            modelId = prefs.reasoningModelId,
            ownershipMode = ownership,
            hasApiKey = !credentialVault.getApiKey(pType.id).isNullOrBlank(),
            savedConversationId = prefs.providerConversationId,
            savedLastResponseId = prefs.lastProviderResponseId
        )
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
            _toastBanner.value = "Colab & SPIKE safety configuration saved."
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
            _toastBanner.value = "Saved operational guardrail."
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteMemoryFact(factId)
        }
    }

    private fun buildCurrentBridgeConfig(): BridgeProviderConfig {
        val prefs = userPreferences.value
        val type = BridgeProviderType.fromId(prefs.reasoningProviderId)
        val ownership = runCatching {
            ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode)
        }.getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
        return BridgeProviderConfig(
            providerType = type,
            modelId = prefs.reasoningModelId.ifBlank { type.defaultModel },
            endpointUrl = prefs.reasoningEndpointUrl.ifBlank { type.defaultEndpoint },
            apiKey = credentialVault.getApiKey(type.id),
            ownershipMode = ownership,
            enableStreaming = prefs.enableStreamingResponses
        )
    }

    private fun buildLegacyReasoningConfig(): AiProviderConfig {
        val b = buildCurrentBridgeConfig()
        return AiProviderConfig(
            providerId = b.providerType.id,
            displayName = b.providerType.displayName,
            modelId = b.modelId,
            endpointUrl = b.endpointUrl,
            apiKey = b.apiKey,
            isLocalModel = b.providerType.isLocalModel
        )
    }

    override fun onCleared() {
        OrionEmergencyStopBus.onEmergencyStopRequested = null
        super.onCleared()
    }
}
