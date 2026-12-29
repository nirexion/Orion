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
import com.example.data.local.OrionDao
import com.example.data.local.OrionDatabase
import com.example.data.local.OrionNoOpDao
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
import com.example.orion.bridge.ProviderHealthStatus
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.OrionSecureCredentialVault
import com.example.orion.core.OrionWorkflowController
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.core.OrionWorkflowRuntimeSnapshot
import com.example.orion.mcp.AndroidMcpToolExecutor
import com.example.orion.mcp.InstalledLaunchableApp
import com.example.orion.mcp.McpConformanceCheckResult
import com.example.orion.mcp.McpInspectorCallResult
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpServerService
import com.example.orion.mcp.OrionMcpStateBus
import com.example.orion.mcp.OrionPublicRelayBridge
import com.example.orion.mcp.PublicBridgeStatus
import com.example.orion.orchestrator.OrionTaskOrchestrator
import com.example.orion.reasoning.AiProviderConfig
import com.example.orion.spike.HttpSpikeAdapter
import com.example.orion.spike.SpikeConfig
import com.example.orion.spike.SpikeHealthResult
import com.example.orion.spike.SpikeWorkspaceSnapshot
import com.example.orion.update.InAppUpdateUiState
import com.example.orion.update.OrionInAppUpdateBus
import com.example.overlay.OrionOverlayBus
import com.example.overlay.OrionOverlayService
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
    BRIDGE("bridge", "Bridge"),
    VISION("vision", "Vision"),
    AUTOMATION("automation", "Automation"),
    ACTIVITY("activity", "Activity"),
    SETTINGS("settings", "Settings")
}

enum class AiConnectorTarget(
    val displayName: String,
    val badge: String,
    val androidPackage: String,
    val webUrl: String,
    val steps: List<String>
) {
    CHATGPT(
        displayName = "ChatGPT",
        badge = "Streamable HTTP · OAuth 2.1",
        androidPackage = "com.openai.chatgpt",
        webUrl = "https://chatgpt.com/",
        steps = listOf(
            "Configure custom MCP connectors in ChatGPT Web or Desktop (not local LAN directly from the mobile app).",
            "Expose your ORION /mcp endpoint over public HTTPS so OpenAI cloud can reach it.",
            "Authenticate with OAuth 2.1 PKCE (auto-discovered via /.well-known/oauth-protected-resource) or Bearer token."
        )
    ),
    CLAUDE(
        displayName = "Claude",
        badge = "Remote MCP · HTTPS",
        androidPackage = "com.anthropic.claude",
        webUrl = "https://claude.ai/",
        steps = listOf(
            "Register your public HTTPS ORION /mcp endpoint in claude.ai or Claude Desktop -> Settings -> Connectors.",
            "For Claude Code CLI, run `claude mcp add --transport http orion <MCP_URL>`.",
            "Anthropic cloud dispatches requests over HTTPS; sensitive T2 actions pause for approval on Android."
        )
    ),
    GEMINI(
        displayName = "Gemini",
        badge = "Gemini CLI & Enterprise",
        androidPackage = "com.google.android.apps.bard",
        webUrl = "https://gemini.google.com/",
        steps = listOf(
            "Note: The consumer Gemini mobile app does not support arbitrary custom MCP server endpoints.",
            "For Gemini CLI, add the ORION Streamable HTTP `httpUrl` and Bearer header to ~/.gemini/settings.json.",
            "For Gemini Enterprise, register a public HTTPS Streamable HTTP MCP data store (SSE is unsupported)."
        )
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class OrionAgentViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val database: OrionDatabase? = OrionDatabase.getInstanceOrNull(appContext)
    private val dao: OrionDao = database?.orionDao() ?: OrionNoOpDao
    private val prefsStore = OrionPreferencesStore(appContext)
    val credentialVault = OrionSecureCredentialVault(appContext)

    val providerTypes: List<BridgeProviderType> = BridgeProviderType.entries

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

    private val _mcpPairingToken = MutableStateFlow("")
    val mcpPairingToken: StateFlow<String> = _mcpPairingToken.asStateFlow()

    private val _hasPublicBridgeSecret = MutableStateFlow(false)
    val hasPublicBridgeSecret: StateFlow<Boolean> = _hasPublicBridgeSecret.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledLaunchableApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledLaunchableApp>> = _installedApps.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    private val _selfTestResult = MutableStateFlow<String?>(null)
    val selfTestResult: StateFlow<String?> = _selfTestResult.asStateFlow()

    private val _conformanceChecks = MutableStateFlow<List<McpConformanceCheckResult>>(emptyList())
    val conformanceChecks: StateFlow<List<McpConformanceCheckResult>> = _conformanceChecks.asStateFlow()

    private val _isRunningInspectorCall = MutableStateFlow(false)
    val isRunningInspectorCall: StateFlow<Boolean> = _isRunningInspectorCall.asStateFlow()

    private val _inspectorResult = MutableStateFlow<McpInspectorCallResult?>(null)
    val inspectorResult: StateFlow<McpInspectorCallResult?> = _inspectorResult.asStateFlow()

    private val peerAiMcpBridge = com.example.orion.mcp.OrionPeerAiMcpBridge()
    val peerAiMcpState: StateFlow<com.example.orion.mcp.PeerAiMcpRuntimeState> =
        com.example.orion.mcp.OrionPeerAiMcpStateBus.state

    private val _isConnectingPeerAiMcp = MutableStateFlow(false)
    val isConnectingPeerAiMcp: StateFlow<Boolean> = _isConnectingPeerAiMcp.asStateFlow()

    private val _peerAiCallResult = MutableStateFlow<com.example.orion.mcp.PeerMcpCallOutcome?>(null)
    val peerAiCallResult: StateFlow<com.example.orion.mcp.PeerMcpCallOutcome?> = _peerAiCallResult.asStateFlow()

    private val _isProbingExternalConnectivity = MutableStateFlow(false)
    val isProbingExternalConnectivity: StateFlow<Boolean> = _isProbingExternalConnectivity.asStateFlow()

    private val _externalConnectivityResult = MutableStateFlow<String?>(null)
    val externalConnectivityResult: StateFlow<String?> = _externalConnectivityResult.asStateFlow()

    private val _isCheckingProviderHealth = MutableStateFlow(false)
    val isCheckingProviderHealth: StateFlow<Boolean> = _isCheckingProviderHealth.asStateFlow()

    private val _providerHealthStatus = MutableStateFlow<ProviderHealthStatus?>(null)
    val providerHealthStatus: StateFlow<ProviderHealthStatus?> = _providerHealthStatus.asStateFlow()

    private val _isCheckingSpikeHealth = MutableStateFlow(false)
    val isCheckingSpikeHealth: StateFlow<Boolean> = _isCheckingSpikeHealth.asStateFlow()

    private val _spikeHealthResult = MutableStateFlow<SpikeHealthResult?>(null)
    val spikeHealthResult: StateFlow<SpikeHealthResult?> = _spikeHealthResult.asStateFlow()

    private val _isRunningMcpAgent = MutableStateFlow(false)
    val isRunningMcpAgent: StateFlow<Boolean> = _isRunningMcpAgent.asStateFlow()

    private val _lastMcpAgentRun = MutableStateFlow<com.example.orion.mcp.McpAgentRunResult?>(null)
    val lastMcpAgentRun: StateFlow<com.example.orion.mcp.McpAgentRunResult?> = _lastMcpAgentRun.asStateFlow()

    private val _mcpAgentProgress = MutableStateFlow("")
    val mcpAgentProgress: StateFlow<String> = _mcpAgentProgress.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    private val spikeAdapter = HttpSpikeAdapter()

    val userPreferences: StateFlow<OrionUserPreferences> = prefsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionUserPreferences())

    val mcpState: StateFlow<McpServerRuntimeState> = OrionMcpStateBus.state
    val workflowRuntimeSnapshot: StateFlow<OrionWorkflowRuntimeSnapshot> = OrionWorkflowRuntimeBus.snapshot
    val bridgeSessionState: StateFlow<ProviderBridgeSessionState> = bridgeManager.sessionState
    val commandCenterState: StateFlow<CommandCenterUiState> = orchestrator.commandCenterState
    val spikeWorkspace: StateFlow<SpikeWorkspaceSnapshot> = orchestrator.spikeWorkspace
    val accessibilitySnapshot: StateFlow<AccessibilityRuntimeSnapshot> = OrionAccessibilityStateBus.snapshot
    val visionState: StateFlow<VisionPerceptionState> = OrionVisionStateHolder.state
    val overlayState: StateFlow<OverlayBridgeState> = OrionOverlayBus.state
    val inAppUpdateState: StateFlow<InAppUpdateUiState> = OrionInAppUpdateBus.state

    private val workflowController = object : OrionWorkflowController {
        override fun startWorkflow(
            goal: String,
            maxSteps: Int,
            providerOverride: String?
        ): OrionWorkflowRuntimeSnapshot {
            val overrideType = providerOverride?.let { BridgeProviderType.fromId(it) }
            val cfg = buildActiveBridgeProviderConfig(overrideType)
            orchestrator.launchLiveAiControlledBridgeSession(
                objective = goal,
                bridgeConfig = cfg,
                maxTurns = maxSteps,
                maxRetries = userPreferences.value.maxRetryLimit
            )
            return OrionWorkflowRuntimeBus.snapshot.value
        }

        override fun stopWorkflow(workflowId: String?, reason: String): OrionWorkflowRuntimeSnapshot {
            orchestrator.triggerEmergencyStop()
            val updated = OrionWorkflowRuntimeBus.snapshot.value.copy(
                state = "STOPPED",
                updatedAtMs = System.currentTimeMillis(),
                finalResult = reason
            )
            OrionWorkflowRuntimeBus.publish(updated)
            return updated
        }

        override fun getWorkflowStatus(workflowId: String?): OrionWorkflowRuntimeSnapshot {
            return OrionWorkflowRuntimeBus.snapshot.value
        }
    }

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

    val orbState: StateFlow<OrionOrbState> = mcpState.combine(accessibilitySnapshot) { mcp, _ ->
        when {
            mcp.emergencyStopped || mcp.pendingApproval != null || mcp.isPaused -> OrionOrbState.WARNING
            mcp.activeToolName != null -> OrionOrbState.EXECUTING_PRO
            mcp.isRunning -> OrionOrbState.THINKING
            else -> OrionOrbState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionOrbState.IDLE)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { prefsStore.migrateLegacyPlaintextEntries() }
            runCatching {
                _mcpPairingToken.value = OrionMcpServerService.ensurePairingToken(credentialVault)
                _hasPublicBridgeSecret.value =
                    OrionMcpServerService.getPublicBridgeSecret(credentialVault).isNotBlank()
            }
        }
        refreshInstalledAppsList()
        OrionWorkflowRuntimeBus.attachController(workflowController)

        OrionEmergencyStopBus.onEmergencyStopRequested = {
            triggerMcpEmergencyStop()
        }
        OrionOverlayBus.onCancelTaskRequested = {
            triggerMcpEmergencyStop()
        }
        OrionOverlayBus.onPauseResumeRequested = {
            toggleMcpPauseResume()
        }
        OrionOverlayBus.onApprovePendingRequested = {
            OrionMcpStateBus.resolveHumanApproval(true)
            orchestrator.respondToPendingApproval(true)
        }
        OrionOverlayBus.onDenyPendingRequested = {
            OrionMcpStateBus.resolveHumanApproval(false)
            orchestrator.respondToPendingApproval(false)
        }
        OrionOverlayBus.onRefreshObservationRequested = {
            orchestrator.refreshLiveObservationNow(requestVisualFrame = true)
        }

        // Sync DataStore preferences -> Vision, Orchestrator, Bridge & MCP State Bus
        viewModelScope.launch {
            userPreferences.collect { prefs ->
                val obsMode = ObservationCaptureMode.fromCode(prefs.observationCaptureMode)
                val retPolicy = ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy)
                OrionVisionStateHolder.configurePolicies(obsMode, retPolicy)
                val autonomy = AutonomyLevel.fromLevel(prefs.autonomyLevel)
                orchestrator.updateAutonomyLevel(autonomy)
                orchestrator.updateSpikeConfig(
                    colabUrl = prefs.colabNotebookUrl,
                    driveRootPath = prefs.spikeDriveRootPath,
                    preserveWeights = prefs.preserveOriginalWeightsLock
                )
                val providerType = BridgeProviderType.fromId(prefs.reasoningProviderId)
                val ownership = runCatching {
                    ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode)
                }.getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
                bridgeManager.hydrateFromPreferences(
                    providerType = providerType,
                    modelId = prefs.reasoningModelId,
                    ownershipMode = ownership,
                    hasApiKey = credentialVault.hasApiKey(providerType.id),
                    savedConversationId = prefs.providerConversationId,
                    savedLastResponseId = prefs.lastProviderResponseId
                )
                OrionMcpStateBus.update {
                    it.copy(
                        port = if (it.isRunning) it.port else prefs.mcpServerPort,
                        addressName = prefs.mcpAddressName,
                        localLanIp = OrionMcpHttpServer.resolveLocalWifiIpv4(),
                        publicTunnelUrl = prefs.mcpPublicTunnelUrl,
                        scopeMode = prefs.mcpScopeMode,
                        targetAppPackage = prefs.mcpTargetAppPackage,
                        targetAppLabel = prefs.mcpTargetAppLabel,
                        autonomyLevel = prefs.autonomyLevel
                    )
                }
            }
        }

        // Sync live MCP Server state -> Floating STOP & Status HUD
        viewModelScope.launch {
            mcpState.collect { mcp ->
                val statusLabel = when {
                    mcp.emergencyStopped -> "STOPPED • Emergency Halt Active"
                    mcp.isPaused -> "PAUSED • Incoming AI calls held"
                    mcp.activeToolName != null -> "RUNNING • ${mcp.activeToolName}"
                    mcp.publicBridgeStatus == PublicBridgeStatus.LIVE_PUBLIC -> "PUBLIC MCP LIVE • ${mcp.totalToolCalls} calls"
                    mcp.publicBridgeStatus == PublicBridgeStatus.CONNECTING -> "CONNECTING PUBLIC MCP…"
                    mcp.hasPublicGateway -> "RECONNECTING PUBLIC MCP…"
                    else -> "SET PUBLIC MCP URL"
                }
                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = "mcp-server",
                        selectedModelDisplay = mcp.lastConnectedClient,
                        activeProviderId = "MCP",
                        serverThreadPointer = "Scope: ${mcp.scopeDisplayLabel}",
                        chatHistoryPolicyLabel = "Public HTTPS MCP • Zero In-App Chat • Zero Local DB",
                        taskStatusText = statusLabel,
                        lastMiniChatReply = mcp.lastStatusMessage,
                        isLoopActive = mcp.isRunning && !mcp.isPaused && !mcp.emergencyStopped,
                        isPaused = mcp.isPaused,
                        hasPendingApproval = mcp.pendingApproval != null,
                        pendingApprovalSummary = mcp.pendingApproval?.let { req ->
                            "${req.clientName} -> ${req.toolName}: ${req.reason}"
                        }.orEmpty()
                    )
                }
                OrionOverlayService.syncTelemetry(appContext)
            }
        }
    }

    fun refreshInstalledAppsList() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = AndroidMcpToolExecutor.queryLaunchableApps(appContext)
        }
    }

    /**
     * Automatically keeps the outbound public MCP bridge service armed whenever
     * onboarding is complete and Emergency Stop is not engaged.
     */
    fun ensureBridgeAutoStarted() {
        if (mcpState.value.emergencyStopped) return
        if (!mcpState.value.isRunning) {
            OrionMcpServerService.startServer(appContext)
        }
    }

    fun toggleMcpServer() {
        if (mcpState.value.isRunning) {
            stopMcpServer()
        } else {
            startMcpServer(dockFloatingOrb = true)
        }
    }

    fun startMcpServer(dockFloatingOrb: Boolean = true) {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpServerService.startServer(appContext)
        if (dockFloatingOrb && Settings.canDrawOverlays(appContext) && !overlayState.value.isRunning) {
            OrionOverlayService.startOverlay(appContext)
        }
        _toastBanner.value = if (userPreferences.value.mcpPublicTunnelUrl.isNotBlank()) {
            "Connecting Orion to your public HTTPS MCP server."
        } else {
            "Bridge armed — add your public HTTPS MCP server URL to connect AI clients."
        }
    }

    fun stopMcpServer() {
        OrionMcpServerService.stopServer(appContext)
        _toastBanner.value = "Orion bridge paused."
    }

    fun toggleMcpPauseResume() {
        val current = mcpState.value
        if (current.emergencyStopped) {
            OrionMcpStateBus.clearEmergencyStop()
            if (!current.isRunning) {
                OrionMcpServerService.startServer(appContext)
            }
            _toastBanner.value = "Emergency Stop cleared — MCP Server resumed."
            return
        }
        val nextPaused = !current.isPaused
        OrionMcpStateBus.update {
            it.copy(
                isPaused = nextPaused,
                lastStatusMessage = if (nextPaused) {
                    "MCP paused by user — ChatGPT/Claude/Gemini calls are held."
                } else {
                    "MCP resumed — accepting autonomous AI connector commands."
                }
            )
        }
    }

    fun triggerMcpEmergencyStop() {
        OrionMcpStateBus.triggerEmergencyStop()
        OrionMcpServerService.stopServer(appContext)
        orchestrator.triggerEmergencyStop()
        OrionVisionStateHolder.purgeTemporaryScreenshots("Emergency Stop activated; temporary screenshots purged.")
        _toastBanner.value = "EMERGENCY STOP activated — MCP Server halted and all mobile actions stopped."
    }

    fun resolvePendingApproval(approved: Boolean) {
        OrionMcpStateBus.resolveHumanApproval(approved)
    }

    fun rotateMcpPairingToken() {
        viewModelScope.launch(Dispatchers.IO) {
            val fresh = OrionMcpServerService.rotatePairingToken(credentialVault)
            _mcpPairingToken.value = fresh
            OrionMcpStateBus.revokeAllOAuthSessions()
            _toastBanner.value = "Rotated MCP Bearer token and revoked prior OAuth 2.1 sessions."
        }
    }

    fun revokeMcpClientSession(sessionId: String) {
        OrionMcpStateBus.revokeSession(sessionId)
        _toastBanner.value = "Disconnected MCP client session."
    }

    fun revokeAllMcpOAuthSessions() {
        OrionMcpStateBus.revokeAllOAuthSessions()
        _toastBanner.value = "Revoked all active OAuth 2.1 client tokens and sessions."
    }

    fun clearMcpWireLogs() {
        OrionMcpStateBus.clearWireLogs()
    }

    fun setMasterAutomationEnabled(enabled: Boolean) {
        OrionMcpStateBus.setMasterAutomationEnabled(enabled)
        _toastBanner.value = if (enabled) {
            "Master automation switch enabled."
        } else {
            "Master automation disabled — all incoming tool requests are blocked."
        }
    }

    fun setToolPermissionAllowed(toolName: String, allowed: Boolean) {
        OrionMcpStateBus.setToolAllowed(toolName, allowed)
        _toastBanner.value = if (allowed) {
            "Tool permission enabled: $toolName"
        } else {
            "Tool permission revoked: $toolName"
        }
    }

    fun clearAllLocalOperationalData() {
        OrionMcpStateBus.clearAllLocalOperationalData()
        OrionVisionStateHolder.purgeTemporaryScreenshots("Local operational data cleared by user.")
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                dao.clearAllAuditLogs()
                dao.clearAllAgentSteps()
                dao.clearAllAgentTasks()
                dao.clearAllChatMessages()
                dao.clearAllConversations()
                dao.clearAllMemoryFacts()
            }
        }
        _toastBanner.value = "Cleared all local logs, history, and cached screenshots."
    }

    fun setWorkScopeEntireScreen() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefsStore.setMcpWorkScope(scopeMode = "ENTIRE_SCREEN")
            }.onSuccess {
                _toastBanner.value = "Work Scope: Entire Screen — AI connectors can work across any app."
            }.onFailure {
                _toastBanner.value = "Could not save work scope preference."
            }
        }
    }

    fun setWorkScopeSelectedApp(app: InstalledLaunchableApp, launchNow: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefsStore.setMcpWorkScope(
                    scopeMode = "SELECTED_APP",
                    targetAppPackage = app.packageName,
                    targetAppLabel = app.label
                )
            }.onSuccess {
                _toastBanner.value = "Pinned autonomous scope to ${app.label}."
            }.onFailure {
                _toastBanner.value = "Could not save work scope preference."
            }
        }
        if (launchNow) {
            openInstalledApp(app.packageName, app.label)
        }
    }

    fun openInstalledApp(packageName: String, label: String = packageName) {
        if (packageName.isBlank()) return
        val launched = runCatching {
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return@runCatching false
            appContext.startActivity(launchIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            _toastBanner.value = "Could not launch $label on this device."
        }
    }

    fun openOfficialAiConnector(target: AiConnectorTarget) {
        val appLaunched = runCatching {
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(target.androidPackage)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return@runCatching false
            appContext.startActivity(launchIntent)
            true
        }.getOrDefault(false)
        if (!appLaunched) {
            runCatching {
                appContext.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(target.webUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun runLiveMcpSelfTest(usePublicUrlWhenLive: Boolean = false) {
        if (!mcpState.value.isRunning) {
            _toastBanner.value = "Start the MCP Server first, then run the live conformance check."
            return
        }
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            val port = mcpState.value.port
            val token = _mcpPairingToken.value
            val publicOverride = if (usePublicUrlWhenLive && mcpState.value.isPublicHttpsTunnel) {
                mcpState.value.effectiveOriginUrl
            } else {
                null
            }
            val targetLabel = publicOverride ?: "${mcpState.value.displayHostLabel} (:$port)"
            val checks = OrionMcpHttpServer.runChatGptConformanceSuite(
                port = port,
                bearerToken = token,
                baseUrlOverride = publicOverride
            )
            _conformanceChecks.value = checks
            val passedCount = checks.count { it.passed }
            val summary = if (passedCount == checks.size) {
                "All $passedCount/${checks.size} Website, OAuth 2.1 & ChatGPT MCP checks passed on $targetLabel"
            } else {
                val failed = checks.firstOrNull { !it.passed }
                "Conformance $passedCount/${checks.size}: ${failed?.label} (${failed?.detail})"
            }
            _isRunningSelfTest.value = false
            _selfTestResult.value = summary
            _toastBanner.value = summary
        }
    }

    fun connectPublicWebsiteAndMcp(gatewayUrlInput: String, bridgeSecretInput: String? = null): String? {
        val normalized = OrionPublicRelayBridge.normalizePublicGatewayBaseUrl(gatewayUrlInput)
        if (normalized == null) {
            val err = "Enter your deployed public https:// gateway URL (for example https://orion-gateway.yourname.workers.dev or https://your-service.run.app)."
            _toastBanner.value = err
            return err
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (bridgeSecretInput != null && bridgeSecretInput.isNotBlank()) {
                    OrionMcpServerService.savePublicBridgeSecret(credentialVault, bridgeSecretInput)
                    _hasPublicBridgeSecret.value = true
                }
                val hostLabel = McpServerRuntimeState.extractDisplayHost(normalized)
                prefsStore.setMcpAddressAndLink(
                    addressName = hostLabel,
                    publicTunnelUrl = normalized
                )
                prefsStore.setMcpPublicBridgeEnabled(true)
            }.onSuccess {
                OrionMcpStateBus.clearEmergencyStop()
                OrionMcpServerService.startServer(appContext)
                _toastBanner.value = "Connecting public HTTPS website & MCP server -> $normalized/"
            }.onFailure {
                _toastBanner.value = "Could not persist public bridge settings on this device."
            }
        }
        return null
    }

    fun disconnectPublicWebsiteAndMcp() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefsStore.setMcpPublicBridgeEnabled(false)
            }.onSuccess {
                _toastBanner.value = "Disconnected public HTTPS cloud bridge."
            }.onFailure {
                _toastBanner.value = "Could not update public bridge preference."
            }
        }
    }

    fun clearPublicBridgeSecret() {
        OrionMcpServerService.savePublicBridgeSecret(credentialVault, "")
        _hasPublicBridgeSecret.value = false
        _toastBanner.value = "Cleared saved Public Bridge Secret."
    }

    fun openLiveWebsiteInBrowser() {
        val url = mcpState.value.effectiveWebsiteUrl
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _toastBanner.value = "No valid website URL configured yet."
            return
        }
        runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            _toastBanner.value = "Could not open $url in a browser."
        }
    }

    fun executeLiveInspectorRpc(rpcMethod: String, paramsJson: String = "{}") {
        if (!mcpState.value.isRunning) {
            _toastBanner.value = "Start the MCP Server first to send live requests."
            return
        }
        viewModelScope.launch {
            _isRunningInspectorCall.value = true
            val res = OrionMcpHttpServer.executeLiveInspectorRpc(
                port = mcpState.value.port,
                bearerToken = _mcpPairingToken.value,
                rpcMethod = rpcMethod,
                paramsJson = paramsJson
            )
            _inspectorResult.value = res
            _isRunningInspectorCall.value = false
        }
    }

    fun executeLiveInspectorTool(toolName: String, argumentsJson: String = "{}") {
        val cleanArgs = argumentsJson.trim().ifEmpty { "{}" }
        val paramsJson = """{"name":"$toolName","arguments":$cleanArgs}"""
        executeLiveInspectorRpc("tools/call", paramsJson)
    }

    fun connectPeerAiMcpServer(serverName: String, serverUrl: String, bearerTokenInput: String?) {
        val normalized = com.example.orion.mcp.OrionPeerAiMcpBridge.normalizePeerMcpUrl(serverUrl)
        if (normalized == null) {
            _toastBanner.value = "Enter a valid http:// or https:// AI MCP Server URL."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isConnectingPeerAiMcp.value = true
            prefsStore.setPeerAiMcpServer(serverName, normalized)
            if (bearerTokenInput != null && bearerTokenInput.isNotBlank()) {
                credentialVault.saveApiKey(
                    com.example.orion.mcp.OrionPeerAiMcpBridge.VAULT_PEER_AI_MCP_TOKEN_KEY,
                    bearerTokenInput.trim()
                )
            }
            val token = credentialVault.getApiKey(
                com.example.orion.mcp.OrionPeerAiMcpBridge.VAULT_PEER_AI_MCP_TOKEN_KEY
            ).orEmpty()
            val res = peerAiMcpBridge.connectAndDiscover(
                rawServerUrl = normalized,
                serverLabel = serverName.ifBlank { "External AI MCP Server" },
                bearerToken = token
            )
            _isConnectingPeerAiMcp.value = false
            res.fold(
                onSuccess = { st -> _toastBanner.value = st.lastMessage },
                onFailure = { err -> _toastBanner.value = err.localizedMessage ?: "Peer AI MCP handshake failed." }
            )
        }
    }

    fun invokePeerAiMcpTool(toolName: String, argumentsJson: String = "{}") {
        val url = peerAiMcpState.value.serverUrl.ifBlank { userPreferences.value.peerAiMcpServerUrl }
        if (url.isBlank()) {
            _toastBanner.value = "Connect a Peer AI MCP Server first."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isConnectingPeerAiMcp.value = true
            val token = credentialVault.getApiKey(
                com.example.orion.mcp.OrionPeerAiMcpBridge.VAULT_PEER_AI_MCP_TOKEN_KEY
            ).orEmpty()
            val moshi = com.squareup.moshi.Moshi.Builder().build()
            val mapType = com.squareup.moshi.Types.newParameterizedType(
                Map::class.java,
                String::class.java,
                Any::class.java
            )
            val parsedArgs = runCatching {
                moshi.adapter<Map<String, Any?>>(mapType).fromJson(argumentsJson.trim().ifEmpty { "{}" })
            }.getOrNull().orEmpty()
            val outcome = peerAiMcpBridge.callPeerTool(
                rawServerUrl = url,
                toolName = toolName,
                arguments = parsedArgs,
                bearerToken = token
            )
            _peerAiCallResult.value = outcome
            _isConnectingPeerAiMcp.value = false
            _toastBanner.value = if (outcome.ok) {
                "Peer AI MCP '$toolName' succeeded (${outcome.latencyMs}ms)."
            } else {
                outcome.error ?: "Peer AI MCP tool failed."
            }
        }
    }

    fun disconnectPeerAiMcpServer() {
        com.example.orion.mcp.OrionPeerAiMcpStateBus.reset()
        _peerAiCallResult.value = null
        _toastBanner.value = "Disconnected from Peer AI MCP Server."
    }

    fun runAutonomousMcpTaskWithAi(
        target: AiConnectorTarget,
        goal: String,
        apiKeyInput: String? = null
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) {
            _toastBanner.value = "Enter a task for ${target.displayName} to run on your device."
            return
        }
        val provider = when (target) {
            AiConnectorTarget.GEMINI -> BridgeProviderType.GEMINI
            AiConnectorTarget.CHATGPT -> BridgeProviderType.OPENAI
            AiConnectorTarget.CLAUDE -> BridgeProviderType.ANTHROPIC
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!apiKeyInput.isNullOrBlank()) {
                val saved = credentialVault.saveApiKey(provider.id, apiKeyInput.trim())
                if (!saved) {
                    _toastBanner.value = "Android Keystore failed to save ${target.displayName} key."
                    return@launch
                }
                _configuredProviders.value = credentialVault.listConfiguredProviders()
            }
            val key = credentialVault.getApiKey(provider.id).orEmpty()
            val prefs = userPreferences.value
            val modelId = if (prefs.reasoningProviderId.equals(provider.id, ignoreCase = true)) {
                prefs.reasoningModelId.ifBlank { provider.defaultModel }
            } else {
                provider.defaultModel
            }
            val endpointUrl = if (prefs.reasoningProviderId.equals(provider.id, ignoreCase = true)) {
                prefs.reasoningEndpointUrl.ifBlank { provider.defaultEndpoint }
            } else {
                provider.defaultEndpoint
            }

            _isRunningMcpAgent.value = true
            _mcpAgentProgress.value = "Starting ${target.displayName} MCP loop…"
            OrionMcpStateBus.clearEmergencyStop()

            val executor = com.example.orion.mcp.AndroidMcpToolExecutor(
                context = appContext,
                dao = dao,
                auditScope = viewModelScope,
                requireApprovalForSensitive = { userPreferences.value.mcpRequireApprovalForSensitive },
                preserveOriginalWeightsLock = { userPreferences.value.preserveOriginalWeightsLock },
                autonomyLevelProvider = { AutonomyLevel.fromLevel(userPreferences.value.autonomyLevel) }
            )
            val loop = com.example.orion.mcp.OrionMcpAiAgentLoop(executor)
            val res = loop.runAutonomousGoal(
                provider = provider,
                modelId = modelId,
                endpointUrl = endpointUrl,
                apiKey = key,
                goal = cleanGoal,
                maxTurns = AutonomyLevel.fromLevel(prefs.autonomyLevel).maxActionsPerWorkflow.coerceIn(1, 10),
                onProgress = { msg -> _mcpAgentProgress.value = msg }
            )
            _lastMcpAgentRun.value = res
            _isRunningMcpAgent.value = false
            _mcpAgentProgress.value = ""
            _toastBanner.value = if (res.ok) {
                "${target.displayName} completed (${res.steps.size} MCP tool calls)."
            } else {
                res.errorMessage ?: "${target.displayName} autonomous MCP task stopped."
            }
        }
    }

    fun buildConnectorCliCommand(target: AiConnectorTarget): String {
        val state = mcpState.value
        val url = state.effectiveConnectorUrl
        val serverKey = state.sanitizedAddressName
        val token = _mcpPairingToken.value
        return when (target) {
            AiConnectorTarget.GEMINI ->
                "gemini mcp add --transport http $serverKey $url --header \"Authorization: Bearer $token\""
            AiConnectorTarget.CLAUDE ->
                "claude mcp add --transport http $serverKey $url --header \"Authorization: Bearer $token\""
            AiConnectorTarget.CHATGPT ->
                "MCP URL: $url\nAuthorization: Bearer $token"
        }
    }

    fun buildConnectorConfigJson(target: AiConnectorTarget): String {
        val state = mcpState.value
        val url = state.effectiveConnectorUrl
        val serverKey = state.sanitizedAddressName
        val token = _mcpPairingToken.value
        return when (target) {
            AiConnectorTarget.GEMINI -> """
                {
                  "mcpServers": {
                    "$serverKey": {
                      "httpUrl": "$url",
                      "headers": {
                        "Authorization": "Bearer $token"
                      }
                    }
                  }
                }
            """.trimIndent()
            AiConnectorTarget.CLAUDE -> """
                {
                  "mcpServers": {
                    "$serverKey": {
                      "type": "http",
                      "url": "$url",
                      "headers": {
                        "Authorization": "Bearer $token"
                      }
                    }
                  }
                }
            """.trimIndent()
            AiConnectorTarget.CHATGPT -> """
                Connector Name: ${state.displayHostLabel}
                Live Website Portal: ${state.effectiveWebsiteUrl}
                MCP Server URL: $url
                OAuth 2.1 Discovery: ${state.oauthProtectedResourceUrl}
                OAuth Auth Server: ${state.oauthAuthorizationServerUrl}
                Auth Modes: OAuth 2.1 (PKCE S256) OR Bearer Token
                Bearer Header: Authorization: Bearer $token
            """.trimIndent()
        }
    }

    fun updateMcpAddressAndLink(customAddressOrUrl: String): String? {
        val trimmed = customAddressOrUrl.trim()
        val validationError = McpServerRuntimeState.validateAddressInput(trimmed)
        if (validationError != null) {
            _toastBanner.value = validationError
            return validationError
        }
        viewModelScope.launch(Dispatchers.IO) {
            val formatted = McpServerRuntimeState.buildEffectiveConnectorUrl(
                customAddressOrUrl = trimmed,
                localLanIp = mcpState.value.localLanIp,
                port = mcpState.value.port
            )
            val isPublicHttps = formatted.startsWith("https://", ignoreCase = true)
            runCatching {
                prefsStore.setMcpAddressAndLink(
                    addressName = if (trimmed.isEmpty()) "" else McpServerRuntimeState.extractDisplayHost(formatted),
                    publicTunnelUrl = if (isPublicHttps) formatted.removeSuffix("/mcp") else trimmed
                )
                if (isPublicHttps) {
                    prefsStore.setMcpPublicBridgeEnabled(true)
                }
            }.onSuccess {
                _toastBanner.value = "Updated Website & MCP link -> $formatted"
            }.onFailure {
                _toastBanner.value = "Could not persist MCP link setting."
            }
        }
        return null
    }

    fun resetMcpLinkToLocalIp() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefsStore.setMcpPublicBridgeEnabled(false)
                prefsStore.setMcpAddressAndLink(addressName = "", publicTunnelUrl = "")
            }.onSuccess {
                val lan = "http://${mcpState.value.localLanIp}:${mcpState.value.port}/mcp"
                _toastBanner.value = "Reset MCP link -> $lan"
            }.onFailure {
                _toastBanner.value = "Could not reset MCP link setting."
            }
        }
    }

    fun saveMcpServerSettings(
        portInput: String,
        publicTunnelUrl: String,
        requireApprovalForSensitive: Boolean,
        observationMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy
    ) {
        val trimmed = publicTunnelUrl.trim()
        val validationError = McpServerRuntimeState.validateAddressInput(trimmed)
        if (validationError != null) {
            _toastBanner.value = validationError
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val port = portInput.trim().toIntOrNull()?.coerceIn(1024, 65535) ?: 8765
            val oldPort = userPreferences.value.mcpServerPort
            val formatted = McpServerRuntimeState.buildEffectiveConnectorUrl(
                customAddressOrUrl = trimmed,
                localLanIp = mcpState.value.localLanIp,
                port = port
            )
            runCatching {
                prefsStore.setMcpServerConfiguration(
                    port = port,
                    addressName = if (trimmed.isEmpty()) "" else McpServerRuntimeState.extractDisplayHost(formatted),
                    publicTunnelUrl = trimmed,
                    requireApprovalForSensitive = requireApprovalForSensitive
                )
                prefsStore.setObservationPolicies(observationMode, retentionPolicy)
            }.onSuccess {
                if (mcpState.value.isRunning && port != oldPort) {
                    OrionMcpServerService.stopServer(appContext)
                    OrionMcpServerService.startServer(appContext)
                }
                _toastBanner.value = "Saved MCP link -> $formatted (port $port)"
            }.onFailure {
                _toastBanner.value = "Could not save MCP settings on this device."
            }
        }
    }

    fun checkForAppUpdates() {
        val trigger = OrionInAppUpdateBus.onManualCheckRequested
        if (trigger != null) {
            trigger.invoke()
        } else {
            _toastBanner.value = "Reopen ORION from the launcher to check Google Play for updates."
        }
    }

    fun launchImmediateAppUpdateNow() {
        val trigger = OrionInAppUpdateBus.onLaunchImmediateUpdateRequested
        if (trigger != null) {
            trigger.invoke()
        } else {
            checkForAppUpdates()
        }
    }

    fun toggleFloatingOverlay() {
        if (!Settings.canDrawOverlays(appContext)) {
            _toastBanner.value = "Grant Display Over Other Apps permission first."
            return
        }
        if (overlayState.value.isRunning) {
            OrionOverlayService.stopOverlay(appContext)
            _toastBanner.value = "Floating STOP orb hidden."
        } else {
            OrionOverlayService.startOverlay(appContext)
            _toastBanner.value = "Floating STOP orb docked."
        }
    }

    fun showToast(message: String) {
        _toastBanner.value = message
    }

    fun dismissToast() {
        _toastBanner.value = null
    }

    fun setActivityFilter(filter: String) {
        _activityFilter.value = filter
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

    fun buildActiveBridgeProviderConfig(
        overrideType: BridgeProviderType? = null
    ): BridgeProviderConfig {
        val prefs = userPreferences.value
        val provider = overrideType ?: BridgeProviderType.fromId(prefs.reasoningProviderId)
        val modelId = when {
            provider == BridgeProviderType.SPIKE -> prefs.spikeModelId
            overrideType != null && overrideType.id != prefs.reasoningProviderId -> overrideType.defaultModel
            else -> prefs.reasoningModelId.ifBlank { provider.defaultModel }
        }
        val endpoint = when {
            provider == BridgeProviderType.SPIKE -> prefs.spikeEndpointUrl
            overrideType != null && overrideType.id != prefs.reasoningProviderId -> overrideType.defaultEndpoint
            else -> prefs.reasoningEndpointUrl.ifBlank { provider.defaultEndpoint }
        }
        val ownership = runCatching {
            ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode)
        }.getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
        return BridgeProviderConfig(
            providerType = provider,
            modelId = modelId,
            endpointUrl = endpoint,
            apiKey = credentialVault.getApiKey(provider.id),
            ownershipMode = ownership,
            enableStreaming = prefs.enableStreamingResponses,
            contextTokenLimit = prefs.spikeContextTokenLimit,
            allowExternalScreenTransmission = prefs.allowExternalScreenTransmission
        )
    }

    fun setAutonomyLevel(level: Int) {
        val clamped = level.coerceIn(0, 4)
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setAutonomyLevel(clamped)
            val resolved = AutonomyLevel.fromLevel(clamped)
            orchestrator.updateAutonomyLevel(resolved)
            _toastBanner.value = "Autonomy set to ${resolved.title}"
        }
    }

    fun setAllowExternalScreenTransmission(allowed: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setAllowExternalScreenTransmission(allowed)
            _toastBanner.value = if (allowed) {
                "External cloud AI screen transmission enabled (passwords/MFA remain redacted)."
            } else {
                "External cloud AI screen transmission blocked — local SPIKE/Ollama still allowed."
            }
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefsStore.setThemeMode(mode)
            }.onFailure {
                _toastBanner.value = "Could not persist theme setting on this device."
            }
        }
    }

    fun setExecutionProfile(profile: String) {
        val normalized = if (profile.equals("FLASH", ignoreCase = true)) "FLASH" else "PRO"
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setSelectedProfile(normalized)
            _toastBanner.value = if (normalized == "PRO") {
                "Switched to Deep Mode (multi-step planning & verification)."
            } else {
                "Switched to Fast Mode (quick reactive execution)."
            }
        }
    }

    fun probeExternalMcpConnectivity() {
        viewModelScope.launch {
            _isProbingExternalConnectivity.value = true
            val url = mcpState.value.effectiveConnectorUrl
            val token = _mcpPairingToken.value
            val result = OrionMcpHttpServer.probeExternalEndpointReachability(url, token)
            _isProbingExternalConnectivity.value = false
            result.onSuccess { msg ->
                _externalConnectivityResult.value = msg
                _toastBanner.value = msg
            }.onFailure { err ->
                val msg = "External probe failed for $url: ${err.localizedMessage ?: "Unreachable"}"
                _externalConnectivityResult.value = msg
                _toastBanner.value = msg
            }
        }
    }

    fun saveSpikeInferenceConfig(
        endpointUrl: String,
        modelId: String,
        contextTokenLimitInput: String,
        apiKeyInput: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val limit = contextTokenLimitInput.trim().toIntOrNull()?.coerceIn(512, 32768) ?: 4096
            prefsStore.setSpikeInferenceSettings(endpointUrl, modelId, limit)
            if (apiKeyInput.isNotBlank()) {
                credentialVault.saveApiKey(BridgeProviderType.SPIKE.id, apiKeyInput.trim())
                _configuredProviders.value = credentialVault.listConfiguredProviders()
            }
            _toastBanner.value = "Saved SPIKE inference settings (${modelId.ifBlank { "spike-local" }})."
        }
    }

    fun activateSpikeAsPrimaryProvider() {
        viewModelScope.launch(Dispatchers.IO) {
            val prefs = userPreferences.value
            prefsStore.setReasoningProvider(
                providerId = BridgeProviderType.SPIKE.id,
                modelId = prefs.spikeModelId,
                endpointUrl = prefs.spikeEndpointUrl,
                ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
                enableStreaming = true
            )
            _toastBanner.value = "Active Reasoning Brain switched to SPIKE (${prefs.spikeModelId})."
        }
    }

    fun checkSpikeHealth() {
        viewModelScope.launch {
            _isCheckingSpikeHealth.value = true
            val prefs = userPreferences.value
            val cfg = SpikeConfig(
                endpointUrl = prefs.spikeEndpointUrl,
                modelId = prefs.spikeModelId,
                apiKey = credentialVault.getApiKey(BridgeProviderType.SPIKE.id),
                contextTokenLimit = prefs.spikeContextTokenLimit,
                preserveOriginalWeightsLock = prefs.preserveOriginalWeightsLock
            )
            val result = spikeAdapter.checkHealth(cfg)
            _spikeHealthResult.value = result
            _isCheckingSpikeHealth.value = false
            _toastBanner.value = result.message
        }
    }

    fun checkSelectedProviderHealth() {
        viewModelScope.launch {
            _isCheckingProviderHealth.value = true
            val cfg = buildActiveBridgeProviderConfig()
            val health = bridgeManager.checkProviderHealth(cfg)
            _providerHealthStatus.value = health
            _isCheckingProviderHealth.value = false
            _toastBanner.value = health.message
        }
    }

    fun hasActiveReasoningCredentials(overrideType: BridgeProviderType? = null): Boolean {
        val cfg = buildActiveBridgeProviderConfig(overrideType)
        return cfg.providerType.isLocalModel || !cfg.apiKey.isNullOrBlank()
    }

    fun clearDraftPlan() {
        orchestrator.clearDraftPlan()
    }

    fun selectMissionForInspection(taskId: Long) {
        _selectedMissionId.value = taskId
    }

    fun runLiveDeviceStatusCheck() {
        viewModelScope.launch(Dispatchers.IO) {
            val executor = com.example.orion.mcp.AndroidMcpToolExecutor(
                context = appContext,
                dao = dao,
                auditScope = viewModelScope,
                requireApprovalForSensitive = { userPreferences.value.mcpRequireApprovalForSensitive },
                preserveOriginalWeightsLock = { userPreferences.value.preserveOriginalWeightsLock },
                autonomyLevelProvider = { AutonomyLevel.fromLevel(userPreferences.value.autonomyLevel) }
            )
            val result = executor.executeTool("get_device_status", emptyMap(), "Orion Local Check")
            val text = result.content.mapNotNull { it["text"] as? String }.joinToString(" ").trim()
            _toastBanner.value = if (!result.isError && text.isNotBlank()) {
                "Device check: ${text.take(120)}"
            } else {
                "Device check completed with issues."
            }
        }
    }

    fun runDeviceControlsCheck() {
        viewModelScope.launch(Dispatchers.IO) {
            val executor = com.example.orion.mcp.AndroidMcpToolExecutor(
                context = appContext,
                dao = dao,
                auditScope = viewModelScope,
                requireApprovalForSensitive = { userPreferences.value.mcpRequireApprovalForSensitive },
                preserveOriginalWeightsLock = { userPreferences.value.preserveOriginalWeightsLock },
                autonomyLevelProvider = { AutonomyLevel.fromLevel(userPreferences.value.autonomyLevel) }
            )
            val result = executor.executeTool("get_device_controls", emptyMap(), "Orion Controls Check")
            val text = result.content.mapNotNull { it["text"] as? String }.joinToString(" ").trim()
            _toastBanner.value = if (!result.isError && text.isNotBlank()) {
                "Controls: ${text.take(140)}"
            } else {
                "Could not read device controls."
            }
        }
    }

    fun setRequireApprovalForSensitive(required: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val prefs = userPreferences.value
            runCatching {
                prefsStore.setMcpServerConfiguration(
                    port = prefs.mcpServerPort,
                    addressName = prefs.mcpAddressName,
                    publicTunnelUrl = prefs.mcpPublicTunnelUrl,
                    requireApprovalForSensitive = required
                )
            }.onSuccess {
                _toastBanner.value = if (required) {
                    "Approval gate enabled for sensitive device actions."
                } else {
                    "Sensitive device actions follow Autonomy Level rules."
                }
            }.onFailure {
                _toastBanner.value = "Could not persist approval setting."
            }
        }
    }

    fun copyScreenContextToClipboard() {
        val acc = accessibilitySnapshot.value
        val vis = visionState.value
        val sanitizedNodes = acc.nodes
            .filter { !it.isPassword && (it.primaryLabel.isNotBlank() || it.viewIdResourceName.isNotBlank()) }
            .take(40)
            .joinToString("\n") { node ->
                val bounds = "[${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}]"
                val label = node.primaryLabel.ifBlank { node.viewIdResourceName }
                "- $label (${node.className.substringAfterLast('.')}) $bounds"
            }
        val contextText = buildString {
            appendLine("ORION Android Screen Context")
            appendLine("Foreground Package: ${acc.activePackageName.ifBlank { "unknown" }}")
            appendLine("Accessibility Connected: ${acc.isConnected}")
            if (sanitizedNodes.isNotBlank()) {
                appendLine("UI Elements:")
                appendLine(sanitizedNodes)
            }
            if (vis.latestOcrText.isNotBlank()) {
                appendLine("OCR Text:")
                appendLine(vis.latestOcrText.take(1500))
            }
        }.trim()
        val cm = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("ORION Screen Context", contextText))
        _toastBanner.value = "Copied sanitized screen context (${acc.nodes.size} nodes) to clipboard."
    }

    fun launchAutonomousWorkflow(
        goal: String,
        providerOverride: BridgeProviderType? = null
    ): Boolean {
        val clean = goal.trim()
        if (clean.isEmpty()) {
            _toastBanner.value = "Enter an automation goal first."
            return false
        }
        val autonomy = AutonomyLevel.fromLevel(userPreferences.value.autonomyLevel)
        if (autonomy == AutonomyLevel.LEVEL_0_OBSERVE_ONLY) {
            _toastBanner.value = "Blocked by Level 0 (Observe Only). Raise Autonomy Level to run workflows."
            return false
        }
        val cfg = buildActiveBridgeProviderConfig(providerOverride)
        if (!cfg.providerType.isLocalModel && cfg.apiKey.isNullOrBlank()) {
            _toastBanner.value = "No ${cfg.providerType.displayName} API key configured. Open Connections or Models to add a key or connect via MCP."
            return false
        }
        orchestrator.launchLiveAiControlledBridgeSession(
            objective = clean,
            bridgeConfig = cfg,
            maxTurns = autonomy.maxActionsPerWorkflow.coerceAtLeast(1),
            maxRetries = userPreferences.value.maxRetryLimit
        )
        _toastBanner.value = "Live workflow started via ${cfg.providerType.displayName} (${autonomy.shortLabel})."
        return true
    }

    fun stopActiveWorkflow(reason: String = "Stopped by user") {
        orchestrator.triggerEmergencyStop()
        OrionWorkflowRuntimeBus.update {
            it.copy(state = "STOPPED", updatedAtMs = System.currentTimeMillis(), finalResult = reason)
        }
        _toastBanner.value = "Active workflow stopped."
    }

    fun selectTab(tab: OrionTab) { _currentTab.value = tab }
    fun updateMissionInput(text: String) { _missionInputText.value = text }
    fun refreshScreenObservation(requestVisualFrame: Boolean = true) =
        orchestrator.refreshLiveObservationNow(requestVisualFrame)

    fun observeAndSendToSelectedAi(customPrompt: String = "") {
        val cfg = buildActiveBridgeProviderConfig()
        if (!cfg.providerType.isLocalModel && cfg.apiKey.isNullOrBlank()) {
            _toastBanner.value = "Add a ${cfg.providerType.displayName} API key in Models/Connections first, or connect via MCP Server."
            return
        }
        orchestrator.observeAndSendToSelectedAi(
            objective = customPrompt.ifBlank { _missionInputText.value },
            bridgeConfig = cfg
        )
    }

    fun launchLiveAiBridgeSession(customObjective: String? = null) {
        val goal = (customObjective ?: _missionInputText.value).trim()
        if (goal.isBlank()) {
            _toastBanner.value = "Enter an objective for the autonomous session."
            return
        }
        launchAutonomousWorkflow(goal)
    }

    fun handoffCurrentScreenToChatGptApp() = openOfficialAiConnector(AiConnectorTarget.CHATGPT)

    fun planMissionFromInput(customObjective: String? = null) {
        val goal = (customObjective ?: _missionInputText.value).trim()
        if (goal.isBlank()) return
        val prefs = userPreferences.value
        val provider = BridgeProviderType.fromId(prefs.reasoningProviderId)
        orchestrator.generateMissionPlanPreview(
            objective = goal,
            providerConfig = AiProviderConfig(
                providerId = provider.id,
                displayName = provider.displayName,
                modelId = prefs.reasoningModelId,
                endpointUrl = prefs.reasoningEndpointUrl,
                apiKey = credentialVault.getApiKey(provider.id)
            ),
            isColabVerificationCell = false
        )
    }

    fun planSpikeAutonomousMission() {
        planMissionFromInput("SPIKE LLM Colab teacher-student workspace inspection and safe checkpoint verification")
    }

    fun planColabVerificationMission() {
        val prefs = userPreferences.value
        val provider = BridgeProviderType.fromId(prefs.reasoningProviderId)
        orchestrator.generateMissionPlanPreview(
            objective = "Verify Google Colab GPU runtime and harmless Python cell execution",
            providerConfig = AiProviderConfig(
                providerId = provider.id,
                displayName = provider.displayName,
                modelId = prefs.reasoningModelId,
                endpointUrl = prefs.reasoningEndpointUrl,
                apiKey = credentialVault.getApiKey(provider.id)
            ),
            isColabVerificationCell = true
        )
    }

    fun authorizeAndStartMission() {
        val cfg = buildActiveBridgeProviderConfig()
        orchestrator.authorizeAndLaunchDraftMission(
            bridgeConfig = cfg,
            maxRetries = userPreferences.value.maxRetryLimit
        )
    }

    fun resumeMission(taskId: Long) {
        val cfg = buildActiveBridgeProviderConfig()
        orchestrator.resumePersistedMission(
            taskId = taskId,
            bridgeConfig = cfg,
            maxRetries = userPreferences.value.maxRetryLimit
        )
    }

    fun respondToApproval(approved: Boolean) {
        resolvePendingApproval(approved)
        orchestrator.respondToPendingApproval(approved)
    }

    fun togglePauseResume() {
        toggleMcpPauseResume()
        orchestrator.togglePauseResume()
    }

    fun triggerEmergencyStop() = triggerMcpEmergencyStop()
    fun terminateActiveSession() = triggerMcpEmergencyStop()

    fun analyzeImportedScreenshot(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.analyzeImageUriWithMlKit(appContext, uri)
        }
    }

    fun updateObservationPolicies(captureMode: ObservationCaptureMode, retentionPolicy: ScreenshotRetentionPolicy) {
        viewModelScope.launch(Dispatchers.IO) { prefsStore.setObservationPolicies(captureMode, retentionPolicy) }
    }

    fun saveProviderConfig(
        providerId: String,
        modelId: String,
        endpointUrl: String,
        apiKeyInput: String,
        ownershipMode: ConversationOwnershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
        enableStreaming: Boolean = true
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val provider = BridgeProviderType.fromId(providerId)
            if (apiKeyInput.isNotBlank()) {
                credentialVault.saveApiKey(provider.id, apiKeyInput.trim())
                _configuredProviders.value = credentialVault.listConfiguredProviders()
            }
            prefsStore.setReasoningProvider(
                providerId = provider.id,
                modelId = modelId.trim().ifBlank { provider.defaultModel },
                endpointUrl = endpointUrl.trim().ifBlank { provider.defaultEndpoint },
                ownershipMode = ownershipMode,
                enableStreaming = enableStreaming
            )
            if (provider == BridgeProviderType.SPIKE) {
                prefsStore.setSpikeInferenceSettings(
                    endpointUrl = endpointUrl.trim().ifBlank { provider.defaultEndpoint },
                    modelId = modelId.trim().ifBlank { provider.defaultModel },
                    contextTokenLimit = userPreferences.value.spikeContextTokenLimit
                )
            }
            _toastBanner.value = "Saved ${provider.displayName} (${modelId.ifBlank { provider.defaultModel }})."
        }
    }

    fun clearProviderApiKey(providerId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            credentialVault.clearApiKey(providerId.uppercase().trim())
            _configuredProviders.value = credentialVault.listConfiguredProviders()
            _toastBanner.value = "Removed Keystore API key for ${providerId.uppercase()}."
        }
    }

    fun saveSpikeSettings(colabUrl: String, driveRoot: String, maxRetries: Int, preserveWeightsLock: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setSpikeConfiguration(colabUrl, driveRoot, maxRetries, preserveWeightsLock)
            _toastBanner.value = "Saved SPIKE workspace & weight-protection lock."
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
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteMemoryFact(factId) }
    }

    override fun onCleared() {
        OrionWorkflowRuntimeBus.detachController(workflowController)
        OrionEmergencyStopBus.onEmergencyStopRequested = null
        super.onCleared()
    }
}
