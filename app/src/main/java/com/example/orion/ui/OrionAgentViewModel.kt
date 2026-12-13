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
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.OrionSecureCredentialVault
import com.example.orion.mcp.AndroidMcpToolExecutor
import com.example.orion.mcp.InstalledLaunchableApp
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpServerService
import com.example.orion.mcp.OrionMcpStateBus
import com.example.orion.orchestrator.OrionTaskOrchestrator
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
        badge = "Custom MCP Connector",
        androidPackage = "com.openai.chatgpt",
        webUrl = "https://chatgpt.com/",
        steps = listOf(
            "Start ORION MCP Server and expose port 8765 over an HTTPS tunnel (Cloudflare Tunnel / ngrok / Tailscale Funnel).",
            "Open ChatGPT → Settings → Connectors → Developer Mode → Add Custom MCP Server.",
            "Paste the ORION Connector URL (/mcp) and Bearer Token below, then chat naturally in ChatGPT to control your phone."
        )
    ),
    CLAUDE(
        displayName = "Claude",
        badge = "Remote MCP Integration",
        androidPackage = "com.anthropic.claude",
        webUrl = "https://claude.ai/",
        steps = listOf(
            "Start ORION MCP Server and copy your HTTPS tunnel URL (or Wi-Fi LAN URL for Claude Desktop on the same network).",
            "Open Claude → Settings → Connectors / Integrations → Add Custom Remote MCP Server.",
            "Paste the ORION Connector URL (/mcp) and Authorization Bearer header, then give Claude autonomous mobile tasks."
        )
    ),
    GEMINI(
        displayName = "Gemini",
        badge = "Gemini MCP Connector",
        androidPackage = "com.google.android.apps.bard",
        webUrl = "https://gemini.google.com/",
        steps = listOf(
            "Start ORION MCP Server on your Android device (no Gemini API key needed).",
            "Copy the ready-to-paste MCP Client JSON below into Gemini CLI (~/.gemini/settings.json) or your Gemini MCP connector.",
            "Ask Gemini to inspect your screen, open Google Colab or any selected app, and execute verified mobile actions."
        )
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class OrionAgentViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = OrionDatabase.getInstance(appContext).orionDao()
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

    private val _mcpPairingToken = MutableStateFlow(OrionMcpServerService.ensurePairingToken(credentialVault))
    val mcpPairingToken: StateFlow<String> = _mcpPairingToken.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledLaunchableApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledLaunchableApp>> = _installedApps.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    private val _selfTestResult = MutableStateFlow<String?>(null)
    val selfTestResult: StateFlow<String?> = _selfTestResult.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    val userPreferences: StateFlow<OrionUserPreferences> = prefsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionUserPreferences())

    val mcpState: StateFlow<McpServerRuntimeState> = OrionMcpStateBus.state
    val bridgeSessionState: StateFlow<ProviderBridgeSessionState> = bridgeManager.sessionState
    val commandCenterState: StateFlow<CommandCenterUiState> = orchestrator.commandCenterState
    val spikeWorkspace: StateFlow<SpikeWorkspaceSnapshot> = orchestrator.spikeWorkspace
    val accessibilitySnapshot: StateFlow<AccessibilityRuntimeSnapshot> = OrionAccessibilityStateBus.snapshot
    val visionState: StateFlow<VisionPerceptionState> = OrionVisionStateHolder.state
    val overlayState: StateFlow<OverlayBridgeState> = OrionOverlayBus.state
    val inAppUpdateState: StateFlow<InAppUpdateUiState> = OrionInAppUpdateBus.state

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
        refreshInstalledAppsList()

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

        // Sync DataStore preferences -> Vision & MCP State Bus
        viewModelScope.launch {
            userPreferences.collect { prefs ->
                val obsMode = ObservationCaptureMode.fromCode(prefs.observationCaptureMode)
                val retPolicy = ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy)
                OrionVisionStateHolder.configurePolicies(obsMode, retPolicy)
                OrionMcpStateBus.update {
                    it.copy(
                        port = if (it.isRunning) it.port else prefs.mcpServerPort,
                        addressName = prefs.mcpAddressName,
                        localLanIp = OrionMcpHttpServer.resolveLocalWifiIpv4(),
                        publicTunnelUrl = prefs.mcpPublicTunnelUrl,
                        scopeMode = prefs.mcpScopeMode,
                        targetAppPackage = prefs.mcpTargetAppPackage,
                        targetAppLabel = prefs.mcpTargetAppLabel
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
                    mcp.isRunning -> "MCP LIVE :${mcp.port} • ${mcp.totalToolCalls} calls"
                    else -> "MCP Standby • Start server to connect"
                }
                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = "mcp-server",
                        selectedModelDisplay = mcp.lastConnectedClient,
                        activeProviderId = "MCP",
                        serverThreadPointer = "Scope: ${mcp.scopeDisplayLabel}",
                        chatHistoryPolicyLabel = "Native AI Chat History Only (Zero Local DB)",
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
        _toastBanner.value = "ORION MCP Server starting on port ${userPreferences.value.mcpServerPort} (Zero AI API keys required)."
    }

    fun stopMcpServer() {
        OrionMcpServerService.stopServer(appContext)
        _toastBanner.value = "ORION MCP Server stopped."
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
            _toastBanner.value = "Rotated encrypted MCP Bearer pairing token."
        }
    }

    fun setWorkScopeEntireScreen() {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setMcpWorkScope(scopeMode = "ENTIRE_SCREEN")
            _toastBanner.value = "Work Scope: Entire Screen — AI connectors can work across any app."
        }
    }

    fun setWorkScopeSelectedApp(app: InstalledLaunchableApp, launchNow: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setMcpWorkScope(
                scopeMode = "SELECTED_APP",
                targetAppPackage = app.packageName,
                targetAppLabel = app.label
            )
            _toastBanner.value = "Pinned autonomous scope to ${app.label}."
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

    fun runLiveMcpSelfTest() {
        if (!mcpState.value.isRunning) {
            _toastBanner.value = "Start the MCP Server first, then run the live handshake test."
            return
        }
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            val port = mcpState.value.port
            val token = _mcpPairingToken.value
            val addressName = mcpState.value.displayHostLabel
            val result = OrionMcpHttpServer.runLocalHandshakeSelfTest(port, token, addressName)
            _isRunningSelfTest.value = false
            result.onSuccess { summary ->
                _selfTestResult.value = summary
                _toastBanner.value = summary
            }.onFailure { err ->
                val msg = "MCP self-test failed: ${err.localizedMessage}"
                _selfTestResult.value = msg
                _toastBanner.value = msg
            }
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
                MCP Server URL: $url
                Authentication: Bearer Token
                Header: Authorization: Bearer $token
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
            prefsStore.setMcpAddressAndLink(
                addressName = if (trimmed.isEmpty()) "" else McpServerRuntimeState.extractDisplayHost(formatted),
                publicTunnelUrl = if (isPublicHttps) formatted else trimmed
            )
            _toastBanner.value = "Updated MCP link -> $formatted"
        }
        return null
    }

    fun resetMcpLinkToLocalIp() {
        viewModelScope.launch(Dispatchers.IO) {
            prefsStore.setMcpAddressAndLink(addressName = "", publicTunnelUrl = "")
            val lan = "http://${mcpState.value.localLanIp}:${mcpState.value.port}/mcp"
            _toastBanner.value = "Reset MCP link -> $lan"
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
            prefsStore.setMcpServerConfiguration(
                port = port,
                addressName = if (trimmed.isEmpty()) "" else McpServerRuntimeState.extractDisplayHost(formatted),
                publicTunnelUrl = trimmed,
                requireApprovalForSensitive = requireApprovalForSensitive
            )
            prefsStore.setObservationPolicies(observationMode, retentionPolicy)
            if (mcpState.value.isRunning && port != oldPort) {
                OrionMcpServerService.stopServer(appContext)
                OrionMcpServerService.startServer(appContext)
            }
            _toastBanner.value = "Saved MCP link -> $formatted (port $port)"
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

    // Legacy compatibility helpers retained so older unused screens/tests continue to compile cleanly
    fun selectTab(tab: OrionTab) { _currentTab.value = tab }
    fun updateMissionInput(text: String) { _missionInputText.value = text }
    fun refreshScreenObservation(requestVisualFrame: Boolean = true) =
        orchestrator.refreshLiveObservationNow(requestVisualFrame)
    fun observeAndSendToSelectedAi(customPrompt: String = "") {
        _toastBanner.value = "Connect ChatGPT, Claude, or Gemini to ORION MCP Server and call observe_screen."
    }
    fun launchLiveAiBridgeSession(customObjective: String? = null) = startMcpServer(true)
    fun handoffCurrentScreenToChatGptApp() = openOfficialAiConnector(AiConnectorTarget.CHATGPT)
    fun planMissionFromInput(customObjective: String? = null) = startMcpServer(true)
    fun planSpikeAutonomousMission() = startMcpServer(true)
    fun planColabVerificationMission() = startMcpServer(true)
    fun authorizeAndStartMission() = startMcpServer(true)
    fun resumeMission(taskId: Long) = startMcpServer(true)
    fun respondToApproval(approved: Boolean) = resolvePendingApproval(approved)
    fun togglePauseResume() = toggleMcpPauseResume()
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
        ownershipMode: ConversationOwnershipMode,
        enableStreaming: Boolean
    ) {
        _toastBanner.value = "ORION runs as a Zero-API-Key MCP Server for ChatGPT, Claude, and Gemini."
    }
    fun clearProviderApiKey(providerId: String) = Unit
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
                    linkedModelId = "mcp-server",
                    linkedProviderId = "MCP",
                    isPinned = true
                )
            )
        }
    }
    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteMemoryFact(factId) }
    }

    override fun onCleared() {
        OrionEmergencyStopBus.onEmergencyStopRequested = null
        super.onCleared()
    }
}
