package com.example.orion.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import com.example.orion.orchestrator.OrionTaskOrchestrator
import com.example.orion.reasoning.AiProviderConfig
import com.example.orion.spike.SpikeWorkspaceSnapshot
import com.example.overlay.OrionOverlayBus
import com.example.overlay.OrionOverlayService
import com.example.overlay.OverlayBridgeState
import com.example.ui.components.OrionOrbState
import com.example.vision.OrionVisionService
import com.example.vision.OrionVisionStateHolder
import com.example.vision.VisionPerceptionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
    BRIDGE("bridge", "Bridge"),
    VISION("vision", "Vision"),
    AUTOMATION("automation", "Automation"),
    ACTIVITY("activity", "Activity"),
    SETTINGS("settings", "Settings")
}

data class OpenAiModelPreset(
    val id: String,
    val label: String,
    val subtitle: String
)

@OptIn(ExperimentalCoroutinesApi::class)
class OrionAgentViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = OrionDatabase.getInstance(appContext).orionDao()
    private val prefsStore = OrionPreferencesStore(appContext)
    val credentialVault = OrionSecureCredentialVault(appContext)

    val openAiModels: List<OpenAiModelPreset> = listOf(
        OpenAiModelPreset("gpt-4o", "GPT-4o", "Fast multimodal screen vision & tool calling"),
        OpenAiModelPreset("gpt-4.1", "GPT-4.1", "High-precision Colab code & UI reasoning"),
        OpenAiModelPreset("o4-mini", "o4-mini", "Deep multi-step error & traceback reasoning")
    )

    val providerTypes: List<BridgeProviderType> = listOf(BridgeProviderType.OPENAI)

    val bridgeManager = ConversationBridgeManager(
        onPersistConversationPointer = { providerId, convId, respId ->
            prefsStore.saveProviderConversationPointer(providerId, convId, respId)
        }
    )

    val orchestrator = OrionTaskOrchestrator(appContext, dao, bridgeManager, viewModelScope)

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
        OrionOverlayBus.onDenyPendingRequested = {
            orchestrator.respondToPendingApproval(false)
        }
        OrionOverlayBus.onRefreshObservationRequested = {
            orchestrator.refreshLiveObservationNow(requestVisualFrame = true)
        }
        OrionOverlayBus.onStepObserveAndSendRequested = {
            observeAndSendToSelectedAi()
        }
        OrionOverlayBus.onRunLiveLoopRequested = { promptFromOverlay ->
            val targetObjective = promptFromOverlay.ifBlank {
                _missionInputText.value.ifBlank {
                    "Inspect the visible Google Colab screen, connect runtime if needed, and continue the active workflow."
                }
            }
            launchLiveAiBridgeSession(targetObjective)
        }
        OrionOverlayBus.onQuickPromptSubmitted = { objective ->
            launchLiveAiBridgeSession(objective)
        }

        // Keep OpenAI Responses API server-side state hydrated & synced with the Floating HUD
        viewModelScope.launch {
            userPreferences.collect { prefs ->
                val resolvedModel = prefs.reasoningModelId
                    .takeIf { id -> openAiModels.any { it.id == id } || id.startsWith("gpt-") || id.startsWith("o") }
                    ?: BridgeProviderType.OPENAI.defaultModel
                val obsMode = ObservationCaptureMode.fromCode(prefs.observationCaptureMode)
                val retPolicy = ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy)

                OrionVisionStateHolder.configurePolicies(obsMode, retPolicy)
                orchestrator.updateSpikeConfig(
                    prefs.colabNotebookUrl,
                    prefs.spikeDriveRootPath,
                    prefs.preserveOriginalWeightsLock
                )
                bridgeManager.hydrateFromPreferences(
                    providerType = BridgeProviderType.OPENAI,
                    modelId = resolvedModel,
                    ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
                    hasApiKey = hasOpenAiApiKey(),
                    savedConversationId = prefs.providerConversationId,
                    savedLastResponseId = prefs.lastProviderResponseId
                )

                val pointerLabel = prefs.lastProviderResponseId.ifBlank {
                    prefs.providerConversationId.ifBlank { "New OpenAI Thread" }
                }

                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = resolvedModel,
                        selectedModelDisplay = "OpenAI • $resolvedModel",
                        activeProviderId = BridgeProviderType.OPENAI.id,
                        serverThreadPointer = pointerLabel,
                        chatHistoryPolicyLabel = "History on OpenAI Servers Only"
                    )
                }
                OrionOverlayService.syncTelemetry(appContext)
            }
        }

        viewModelScope.launch {
            combine(commandCenterState, bridgeSessionState) { cmd, session -> cmd to session }
                .collect { (cmd, session) ->
                    val pointer = session.lastProviderResponseId?.ifBlank { null }
                        ?: session.providerConversationId?.ifBlank { null }
                        ?: "New OpenAI Thread"
                    val isActiveLoop = cmd.phase in setOf(
                        AgentLoopPhase.OBSERVING,
                        AgentLoopPhase.UNDERSTANDING,
                        AgentLoopPhase.PLANNING,
                        AgentLoopPhase.ACTING,
                        AgentLoopPhase.VERIFYING,
                        AgentLoopPhase.RECOVERING
                    )
                    OrionOverlayBus.updateState {
                        it.copy(
                            serverThreadPointer = pointer,
                            taskStatusText = "${cmd.phase.label} • ${cmd.completedSteps}/${cmd.totalSteps} verified",
                            lastMiniChatReply = cmd.aiReasoningSummary,
                            isLoopActive = isActiveLoop,
                            isPaused = cmd.isPaused,
                            hasPendingApproval = cmd.pendingApproval != null,
                            pendingApprovalSummary = cmd.pendingApproval?.let { req ->
                                "${req.stepTitle}: ${req.reason}"
                            }.orEmpty()
                        )
                    }
                    OrionOverlayService.syncTelemetry(appContext)
                }
        }
    }

    fun hasOpenAiApiKey(): Boolean =
        !credentialVault.getApiKey(BridgeProviderType.OPENAI.id).isNullOrBlank()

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
        if (!hasOpenAiApiKey()) {
            _toastBanner.value = "Add your OpenAI API key in the OpenAI Vault sheet first."
            return
        }
        val objective = customPrompt.ifBlank { _missionInputText.value }
        orchestrator.observeAndSendToSelectedAi(
            objective = objective,
            bridgeConfig = buildCurrentBridgeConfig()
        )
    }

    /**
     * Primary minimal-launcher flow:
     * 1. Saves Colab URL preference.
     * 2. Docks the Floating Control Overlay HUD over Google Colab.
     * 3. Opens Google Colab directly in the Android browser.
     * 4. Optionally arms/starts the verified OpenAI Responses API loop once Colab comes to foreground.
     */
    fun launchFloatingBridgeAndOpenColab(
        colabUrlInput: String,
        objectiveInput: String,
        startLoopImmediately: Boolean = true
    ) {
        val cleanUrl = colabUrlInput.trim().ifBlank { "https://colab.research.google.com/" }
        val normalizedUrl = if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            cleanUrl
        } else {
            "https://$cleanUrl"
        }

        if (!hasOpenAiApiKey()) {
            _toastBanner.value = "Configure your OpenAI API key in the Vault before launching the bridge."
            return
        }

        if (!Settings.canDrawOverlays(appContext)) {
            _toastBanner.value = "Grant Floating Overlay permission so ORION can dock over Google Colab."
            return
        }

        val cleanObjective = objectiveInput.trim().ifBlank {
            "Inspect the open Google Colab notebook, check runtime status, and help complete the active workflow."
        }
        _missionInputText.value = cleanObjective

        viewModelScope.launch(Dispatchers.IO) {
            val prefs = userPreferences.value
            prefsStore.setSpikeConfiguration(
                colabNotebookUrl = normalizedUrl,
                driveRootPath = prefs.spikeDriveRootPath,
                maxRetries = prefs.maxRetryLimit,
                preserveWeightsLock = prefs.preserveOriginalWeightsLock
            )
        }

        // 1. Start the draggable Floating Control Overlay HUD
        OrionOverlayService.startOverlay(appContext)

        // 2. Open Google Colab directly in the browser
        val browserOpened = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(viewIntent)
            true
        }.getOrDefault(false)

        if (!browserOpened) {
            _toastBanner.value = "Floating HUD active, but could not open URL: $normalizedUrl"
            return
        }

        // 3. Start verified OpenAI loop after giving Colab a brief moment to draw
        if (startLoopImmediately) {
            viewModelScope.launch {
                delay(1400L)
                orchestrator.launchLiveAiControlledBridgeSession(
                    objective = cleanObjective,
                    bridgeConfig = buildCurrentBridgeConfig(),
                    maxRetries = userPreferences.value.maxRetryLimit
                )
            }
        } else {
            _toastBanner.value = "Floating ORION orb docked over Google Colab. Tap the orb to Send Screen or Run Loop."
        }
    }

    fun launchLiveAiBridgeSession(customObjective: String? = null) {
        if (!hasOpenAiApiKey()) {
            _toastBanner.value = "Add your OpenAI API key in the OpenAI Vault first."
            return
        }
        val objective = (customObjective ?: _missionInputText.value).trim()
        if (objective.isEmpty()) {
            _toastBanner.value = "Enter a Google Colab objective first."
            return
        }
        _missionInputText.value = objective
        orchestrator.launchLiveAiControlledBridgeSession(
            objective = objective,
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = userPreferences.value.maxRetryLimit
        )
    }

    fun toggleFloatingOverlay() {
        if (!Settings.canDrawOverlays(appContext)) {
            _toastBanner.value = "Grant Display Over Other Apps permission first."
            return
        }
        if (overlayState.value.isRunning) {
            OrionOverlayService.stopOverlay(appContext)
            _toastBanner.value = "Floating ORION HUD hidden."
        } else {
            OrionOverlayService.startOverlay(appContext)
            _toastBanner.value = "Floating ORION HUD docked."
        }
    }

    fun respondToApproval(approved: Boolean) {
        orchestrator.respondToPendingApproval(approved)
    }

    fun togglePauseResume() {
        orchestrator.togglePauseResume()
    }

    fun triggerEmergencyStop() {
        orchestrator.triggerEmergencyStop()
        _toastBanner.value = "Emergency Stop activated. All automation halted immediately."
    }

    fun startNewOpenAiServerThread() {
        viewModelScope.launch(Dispatchers.IO) {
            bridgeManager.resetProviderConversation(BridgeProviderType.OPENAI.id)
            OrionVisionStateHolder.purgeTemporaryScreenshots("Started new OpenAI server-side thread; temporary screenshots purged.")
            _toastBanner.value = "Started a clean OpenAI server-side thread. Zero local chat retained."
        }
    }

    fun terminateActiveSession() {
        orchestrator.triggerEmergencyStop()
        OrionVisionStateHolder.purgeTemporaryScreenshots("Session terminated; temporary screenshots purged.")
        viewModelScope.launch(Dispatchers.IO) {
            bridgeManager.resetProviderConversation(BridgeProviderType.OPENAI.id)
            _toastBanner.value = "Session stopped, OpenAI thread pointer cleared, temporary frames purged."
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
        _toastBanner.value = "Temporary screenshot buffer cleared."
    }

    fun analyzeImportedScreenshot(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.analyzeImageUriWithMlKit(appContext, uri)
            orchestrator.refreshLiveObservationNow(requestVisualFrame = false)
        }
    }

    fun saveOpenAiBridgeSettings(
        modelId: String,
        apiKeyInput: String,
        enableStreaming: Boolean,
        observationMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy,
        colabUrl: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val cleanModel = modelId.trim().ifBlank { BridgeProviderType.OPENAI.defaultModel }
            prefsStore.setReasoningProvider(
                providerId = BridgeProviderType.OPENAI.id,
                modelId = cleanModel,
                endpointUrl = BridgeProviderType.OPENAI.defaultEndpoint,
                ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
                enableStreaming = enableStreaming
            )
            prefsStore.setObservationPolicies(observationMode, retentionPolicy)
            val currentPrefs = userPreferences.value
            prefsStore.setSpikeConfiguration(
                colabNotebookUrl = colabUrl.trim().ifBlank { currentPrefs.colabNotebookUrl },
                driveRootPath = currentPrefs.spikeDriveRootPath,
                maxRetries = currentPrefs.maxRetryLimit,
                preserveWeightsLock = currentPrefs.preserveOriginalWeightsLock
            )

            if (apiKeyInput.isNotBlank()) {
                val ok = credentialVault.saveApiKey(BridgeProviderType.OPENAI.id, apiKeyInput)
                _configuredProviders.value = credentialVault.listConfiguredProviders()
                bridgeManager.hydrateFromPreferences(
                    providerType = BridgeProviderType.OPENAI,
                    modelId = cleanModel,
                    ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
                    hasApiKey = ok,
                    savedConversationId = currentPrefs.providerConversationId,
                    savedLastResponseId = currentPrefs.lastProviderResponseId
                )
                _toastBanner.value = if (ok) {
                    "OpenAI key encrypted in Android Keystore • Model: $cleanModel"
                } else {
                    "Settings saved, but Keystore encryption failed on this device."
                }
            } else {
                _toastBanner.value = "OpenAI bridge settings saved ($cleanModel)."
            }
        }
    }

    fun clearOpenAiApiKey() {
        credentialVault.clearApiKey(BridgeProviderType.OPENAI.id)
        _configuredProviders.value = credentialVault.listConfiguredProviders()
        val prefs = userPreferences.value
        bridgeManager.hydrateFromPreferences(
            providerType = BridgeProviderType.OPENAI,
            modelId = prefs.reasoningModelId,
            ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
            hasApiKey = false,
            savedConversationId = prefs.providerConversationId,
            savedLastResponseId = prefs.lastProviderResponseId
        )
        _toastBanner.value = "Removed stored OpenAI API key from Android Keystore."
    }

    // Legacy compatibility helpers retained for existing screens/tests if referenced
    fun handoffCurrentScreenToChatGptApp() {
        _toastBanner.value = "ORION is configured in OpenAI API server-side history mode."
    }

    fun planMissionFromInput(customObjective: String? = null) {
        launchLiveAiBridgeSession(customObjective)
    }

    fun planSpikeAutonomousMission() {
        launchLiveAiBridgeSession("Continue developing my SPIKE LLM project in Google Colab without modifying original teacher weights.")
    }

    fun planColabVerificationMission() {
        launchLiveAiBridgeSession("Open Google Colab, inspect notebook runtime state, run a harmless Python print('ORION_COLAB_VERIFY_OK') test cell, and verify output.")
    }

    fun authorizeAndStartMission() {
        orchestrator.authorizeAndLaunchDraftMission(
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = userPreferences.value.maxRetryLimit
        )
    }

    fun resumeMission(taskId: Long) {
        orchestrator.resumePersistedMission(
            taskId = taskId,
            bridgeConfig = buildCurrentBridgeConfig(),
            maxRetries = userPreferences.value.maxRetryLimit
        )
    }

    fun updateObservationPolicies(captureMode: ObservationCaptureMode, retentionPolicy: ScreenshotRetentionPolicy) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setObservationPolicies(captureMode, retentionPolicy)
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
        saveOpenAiBridgeSettings(
            modelId = modelId,
            apiKeyInput = apiKeyInput,
            enableStreaming = enableStreaming,
            observationMode = ObservationCaptureMode.fromCode(userPreferences.value.observationCaptureMode),
            retentionPolicy = ScreenshotRetentionPolicy.fromCode(userPreferences.value.screenshotRetentionPolicy),
            colabUrl = userPreferences.value.colabNotebookUrl
        )
    }

    fun clearProviderApiKey(providerId: String) = clearOpenAiApiKey()

    fun saveSpikeSettings(colabUrl: String, driveRoot: String, maxRetries: Int, preserveWeightsLock: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setSpikeConfiguration(colabUrl, driveRoot, maxRetries, preserveWeightsLock)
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
                    linkedProviderId = BridgeProviderType.OPENAI.id,
                    isPinned = true
                )
            )
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteMemoryFact(factId)
        }
    }

    private fun buildCurrentBridgeConfig(): BridgeProviderConfig {
        val prefs = userPreferences.value
        val model = prefs.reasoningModelId
            .takeIf { it.startsWith("gpt-") || it.startsWith("o") }
            ?: BridgeProviderType.OPENAI.defaultModel
        return BridgeProviderConfig(
            providerType = BridgeProviderType.OPENAI,
            modelId = model,
            endpointUrl = BridgeProviderType.OPENAI.defaultEndpoint,
            apiKey = credentialVault.getApiKey(BridgeProviderType.OPENAI.id),
            ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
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
            isLocalModel = false
        )
    }

    override fun onCleared() {
        OrionEmergencyStopBus.onEmergencyStopRequested = null
        super.onCleared()
    }
}
