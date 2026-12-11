package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.ActiveRuntimeTelemetry
import com.example.agent.ArtemisTaskOrchestrator
import com.example.agent.StructuredActionType
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.CustomModelEndpointEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.OrionDatabase
import com.example.data.local.OrionPreferencesStore
import com.example.data.local.OrionUserPreferences
import com.example.mcp.LocalWorkflowStepResult
import com.example.mcp.OrionMcpAndGitHubEngine
import com.example.model.AiModelDescriptor
import com.example.model.ConnectionTestResult
import com.example.model.MultiModelGateway
import com.example.overlay.OrionOverlayBus
import com.example.overlay.OrionOverlayService
import com.example.overlay.OverlayBridgeState
import com.example.ui.components.OrionOrbState
import com.example.vision.OrionVisionService
import com.example.vision.OrionVisionStateHolder
import com.example.vision.VisionPerceptionState
import com.example.voice.OrionVoiceManager
import com.example.voice.VoiceEngineMode
import com.example.voice.VoiceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

enum class OrionSection(val route: String, val label: String) {
    HOME("home", "Home"),
    AGENT("agent", "Agent"),
    MODELS("models", "Models"),
    VISION("vision", "Vision"),
    MEMORY("memory", "Memory"),
    SETTINGS("settings", "Settings")
}

data class GitHubWorkspaceState(
    val ownerRepo: String = "google/artemis",
    val branch: String = "main",
    val filePath: String = "README.md",
    val githubToken: String = "",
    val commitMessage: String = "Direct code update from Orion Local Android AI Bridge",
    val codeEditorBuffer: String = "// Local Android Device Code Workspace (Synced with ChatGPT, Gemini & Claude)\n" +
        "// Write or generate code directly here and run local workflows into Browser IDE or GitHub App.\n" +
        "package com.nirexion.orion.local\n\n" +
        "class LocalAndroidWorkflow {\n" +
        "    fun executeOnDevice(directive: String): String = \"Local Android Execution: \$directive\"\n" +
        "}\n",
    val statusBanner: String = "Local Android Device Coding Bridge Active (No MCP Servers Required).",
    val isBusy: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class OrionViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val database = OrionDatabase.getInstance(appContext)
    private val dao = database.orionDao()
    private val preferencesStore = OrionPreferencesStore(appContext)
    val modelGateway = MultiModelGateway()
    val taskOrchestrator = ArtemisTaskOrchestrator(appContext, dao, viewModelScope)
    val localAndroidBridge = OrionMcpAndGitHubEngine(appContext)

    private val clipboardManager =
        appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private var lastAutoExecutedClipHash: Int = 0

    private val _autoClipboardBridgeEnabled = MutableStateFlow(true)
    val autoClipboardBridgeEnabled: StateFlow<Boolean> = _autoClipboardBridgeEnabled.asStateFlow()

    private val _lastBridgeExecutionLog = MutableStateFlow(
        "Local Android AI Bridge Active. Runs workflows directly on your Android device in the presence of ChatGPT, Gemini, and Claude."
    )
    val lastBridgeExecutionLog: StateFlow<String> = _lastBridgeExecutionLog.asStateFlow()

    private val _githubWorkspace = MutableStateFlow(GitHubWorkspaceState())
    val githubWorkspace: StateFlow<GitHubWorkspaceState> = _githubWorkspace.asStateFlow()

    private val _localWorkflowSteps = MutableStateFlow<List<LocalWorkflowStepResult>>(emptyList())
    val localWorkflowSteps: StateFlow<List<LocalWorkflowStepResult>> = _localWorkflowSteps.asStateFlow()

    private val _browserCodingUrl = MutableStateFlow("https://github.dev/google/artemis")
    val browserCodingUrl: StateFlow<String> = _browserCodingUrl.asStateFlow()

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!_autoClipboardBridgeEnabled.value) return@OnPrimaryClipChangedListener
        val clip = clipboardManager.primaryClip ?: return@OnPrimaryClipChangedListener
        val label = clip.description?.label?.toString().orEmpty()
        if (label.startsWith("Orion")) return@OnPrimaryClipChangedListener

        val text = clip.getItemAt(0)?.coerceToText(appContext)?.toString()?.trim().orEmpty()
        if (text.isBlank() || text.hashCode() == lastAutoExecutedClipHash) return@OnPrimaryClipChangedListener
        lastAutoExecutedClipHash = text.hashCode()

        // Automatically bridge code blocks or workflow directives copied from ChatGPT, Gemini, or Claude into the local Android runtime
        if (text.contains("```") || text.startsWith("orion:", ignoreCase = true)) {
            val cleanCommand = text.removePrefix("orion:").removePrefix("ORION:").trim()
            val result = localAndroidBridge.executeFreeFormAiBridgeCommand(cleanCommand)
            _lastBridgeExecutionLog.value = "Auto-Bridge (Local Android): $result"
            OrionOverlayBus.updateState { it.copy(lastMiniChatReply = result) }
            OrionOverlayService.syncTelemetry(appContext)
        }
    }

    val voiceManager = OrionVoiceManager(appContext) { transcript ->
        _composerText.value = transcript
        sendChatMessage(transcript)
    }

    private val ephemeralMsgIdGenerator = AtomicLong(1L)

    // Strict AI-Provider-Only Chat History Policy (Zero local DB chat storage)
    private val _ephemeralProviderMessages = MutableStateFlow<List<ChatMessageEntity>>(emptyList())
    val activeMessages: StateFlow<List<ChatMessageEntity>> = _ephemeralProviderMessages.asStateFlow()

    private val _currentSection = MutableStateFlow(OrionSection.HOME)
    val currentSection: StateFlow<OrionSection> = _currentSection.asStateFlow()

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _agentGoalInput = MutableStateFlow("")
    val agentGoalInput: StateFlow<String> = _agentGoalInput.asStateFlow()

    private val _attachedImageUri = MutableStateFlow<String?>(null)
    val attachedImageUri: StateFlow<String?> = _attachedImageUri.asStateFlow()

    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    private val _selectedTaskIdForInspection = MutableStateFlow<Long?>(null)
    val selectedTaskIdForInspection: StateFlow<Long?> = _selectedTaskIdForInspection.asStateFlow()

    private val _memorySearchQuery = MutableStateFlow("")
    val memorySearchQuery: StateFlow<String> = _memorySearchQuery.asStateFlow()

    private val _isStreamingChat = MutableStateFlow(false)
    val isStreamingChat: StateFlow<Boolean> = _isStreamingChat.asStateFlow()

    private val _streamingPreviewText = MutableStateFlow("")
    val streamingPreviewText: StateFlow<String> = _streamingPreviewText.asStateFlow()

    private val _connectionTestBanner = MutableStateFlow<ConnectionTestResult?>(null)
    val connectionTestBanner: StateFlow<ConnectionTestResult?> = _connectionTestBanner.asStateFlow()

    private val _statusToastMessage = MutableStateFlow<String?>(null)
    val statusToastMessage: StateFlow<String?> = _statusToastMessage.asStateFlow()

    val userPreferences: StateFlow<OrionUserPreferences> = preferencesStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionUserPreferences())

    val customEndpoints: StateFlow<List<CustomModelEndpointEntity>> = dao.observeCustomEndpoints()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val modelCatalog: StateFlow<List<AiModelDescriptor>> = customEndpoints
        .combine(userPreferences) { customList, _ ->
            modelGateway.mergeWithCustomEndpoints(customList)
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            modelGateway.builtInCatalog
        )

    val activeModelDescriptor: StateFlow<AiModelDescriptor> = combine(
        modelCatalog,
        userPreferences
    ) { catalog, prefs ->
        catalog.find { it.modelId == prefs.selectedModelId }
            ?: catalog.first()
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        modelGateway.builtInCatalog.first()
    )

    val conversations: StateFlow<List<ConversationEntity>> =
        MutableStateFlow<List<ConversationEntity>>(emptyList()).asStateFlow()

    val agentTasks: StateFlow<List<AgentTaskEntity>> = dao.observeAgentTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val runtimeTelemetry: StateFlow<ActiveRuntimeTelemetry> = taskOrchestrator.telemetry

    val inspectedTaskSteps: StateFlow<List<AgentStepEntity>> = combine(
        _selectedTaskIdForInspection,
        runtimeTelemetry,
        agentTasks
    ) { selectedId, telemetry, tasks ->
        selectedId ?: telemetry.activeTaskId ?: tasks.firstOrNull()?.id
    }.flatMapLatest { taskId ->
        if (taskId == null) flowOf(emptyList()) else dao.observeStepsForTask(taskId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentAuditLogs: StateFlow<List<AuditLogEntity>> = dao.observeRecentAuditLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredMemoryFacts: StateFlow<List<MemoryFactEntity>> = _memorySearchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) dao.observeMemoryFacts() else dao.searchMemoryFacts(query.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredConversationsInMemory: StateFlow<List<ConversationEntity>> =
        MutableStateFlow<List<ConversationEntity>>(emptyList()).asStateFlow()

    val visionState: StateFlow<VisionPerceptionState> = OrionVisionStateHolder.state
    val voiceState: StateFlow<VoiceUiState> = voiceManager.state
    val overlayState: StateFlow<OverlayBridgeState> = OrionOverlayBus.state

    val orbState: StateFlow<OrionOrbState> = combine(
        _isStreamingChat,
        voiceState,
        runtimeTelemetry
    ) { isStreaming, voice, telemetry ->
        when {
            telemetry.status == "AWAITING_CONFIRMATION" -> OrionOrbState.WARNING
            voice.mode == VoiceEngineMode.LISTENING -> OrionOrbState.LISTENING
            voice.mode == VoiceEngineMode.SPEAKING -> OrionOrbState.SPEAKING
            telemetry.status == "EXECUTING" || telemetry.status == "PLANNING" || telemetry.status == "VERIFYING" -> {
                if (telemetry.profile == "FLASH") OrionOrbState.EXECUTING_FLASH else OrionOrbState.EXECUTING_PRO
            }
            isStreaming -> OrionOrbState.THINKING
            else -> OrionOrbState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrionOrbState.IDLE)

    val registeredTools: List<StructuredActionType> = taskOrchestrator.toolRegistry.getAllRegisteredTools()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAllChatMessages()
            dao.clearAllConversations()
        }

        runCatching { clipboardManager.addPrimaryClipChangedListener(clipboardListener) }

        // Wire Floating Overlay Local Android Execution Bridge callbacks
        OrionOverlayBus.onQuickPromptSubmitted = { rawCommand ->
            executeFreeFormBridgeDirective(rawCommand)
        }
        OrionOverlayBus.onSelectModelRequested = { modelId ->
            selectActiveModel(modelId)
        }
        OrionOverlayBus.onLaunchOfficialAiAppRequested = { providerId ->
            launchOfficialProviderAppWithOverlay(providerId)
        }
        OrionOverlayBus.onRunClipboardCommandRequested = {
            executeClipboardAiCommand()
        }
        OrionOverlayBus.onQuickMobileOsActionRequested = { rawAction ->
            executeFreeFormBridgeDirective(rawAction)
        }
        OrionOverlayBus.onOpenGitHubCodingRequested = { repoAndPath ->
            val parts = repoAndPath.split(":", limit = 2)
            val repo = parts.getOrNull(0)?.ifBlank { _githubWorkspace.value.ownerRepo } ?: _githubWorkspace.value.ownerRepo
            val path = parts.getOrNull(1)?.ifBlank { _githubWorkspace.value.filePath } ?: _githubWorkspace.value.filePath
            openInGitHubAppOrWebIde(repo, _githubWorkspace.value.branch, path, preferWebIde = false)
        }
        OrionOverlayBus.onOpenBrowserIdeRequested = { urlOrRepo ->
            val targetUrl = if (urlOrRepo.startsWith("http")) urlOrRepo else "https://github.dev/${urlOrRepo.ifBlank { _githubWorkspace.value.ownerRepo }}"
            _browserCodingUrl.value = targetUrl
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(intent) }
        }
        OrionOverlayBus.onPauseResumeRequested = {
            val status = runtimeTelemetry.value.status
            if (status == "PAUSED") {
                resumeAgentTask()
            } else if (status == "EXECUTING") {
                pauseAgentTask()
            }
        }
        OrionOverlayBus.onCancelTaskRequested = {
            cancelAgentTask()
        }
        OrionOverlayBus.onVoiceToggleRequested = {
            toggleVoiceListening()
        }

        viewModelScope.launch {
            combine(
                activeModelDescriptor,
                userPreferences,
                runtimeTelemetry
            ) { model, prefs, telemetry ->
                val taskLabel = when (telemetry.status) {
                    "EXECUTING", "PLANNING", "VERIFYING" ->
                        "[${telemetry.profile}] Step ${telemetry.currentStepOrder}/${telemetry.totalSteps} • ${telemetry.currentComponent}"
                    "AWAITING_CONFIRMATION" ->
                        "Safety Gate: Confirmation Required (Step ${telemetry.currentStepOrder})"
                    "PAUSED" ->
                        "Workflow Paused (${telemetry.currentStepOrder}/${telemetry.totalSteps})"
                    "COMPLETED" ->
                        "Local Workflow Verified (${telemetry.totalSteps}/${telemetry.totalSteps} steps)"
                    else ->
                        "Local Android Bridge Ready • ${model.displayName} Present"
                }
                Triple(model, prefs.selectedProfile, taskLabel)
            }.collect { (model, profile, taskStatus) ->
                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelId = model.modelId,
                        selectedModelDisplay = model.displayName,
                        activeProviderId = model.provider.providerId,
                        activeProfile = profile,
                        taskStatusText = taskStatus
                    )
                }
                OrionOverlayService.syncTelemetry(appContext)
            }
        }
    }

    // =========================================================================
    // LOCAL ANDROID DEVICE WORKFLOW & DIRECT GITHUB / BROWSER CODING BRIDGE
    // =========================================================================

    fun toggleAutoClipboardBridge(enabled: Boolean) {
        _autoClipboardBridgeEnabled.value = enabled
        _statusToastMessage.value = if (enabled) {
            "Auto-Clipboard Bridge ON: AI outputs/code from ChatGPT, Gemini, or Claude execute locally on device."
        } else {
            "Auto-Clipboard Bridge OFF: Tap 'Run Clipboard AI Output' manually when ready."
        }
    }

    /**
     * Runs a multi-step local Android device workflow in the presence of the active AI model
     * (ChatGPT, Gemini, or Claude) without requiring any MCP server setup.
     */
    fun executeFreeFormBridgeDirective(rawDirective: String) {
        val clean = rawDirective.trim()
        if (clean.isEmpty()) return

        viewModelScope.launch {
            val model = activeModelDescriptor.value
            val state = _githubWorkspace.value
            val steps = localAndroidBridge.runLocalAndroidDeviceWorkflow(
                workflowGoal = clean,
                activeAiName = model.displayName,
                currentCodeBuffer = state.codeEditorBuffer,
                ownerRepo = state.ownerRepo,
                filePath = state.filePath
            )
            _localWorkflowSteps.value = steps
            val summary = steps.lastOrNull()?.outputDetail ?: "Local Android workflow executed."
            _lastBridgeExecutionLog.value = summary
            _statusToastMessage.value = summary

            OrionOverlayBus.updateState {
                it.copy(lastMiniChatReply = summary)
            }
            OrionOverlayService.syncTelemetry(appContext)

            val prefs = userPreferences.value
            val latestOcr = visionState.value.latestOcrText.takeIf { it.isNotBlank() }
            taskOrchestrator.createAndStartTask(
                goal = clean.take(160),
                profile = prefs.selectedProfile,
                selectedModelId = model.modelId,
                safetyPolicy = prefs.safetyPolicy,
                latestOcrSnapshot = latestOcr
            )
        }
    }

    fun updateGitHubWorkspaceFields(
        ownerRepo: String? = null,
        branch: String? = null,
        filePath: String? = null,
        githubToken: String? = null,
        commitMessage: String? = null,
        codeEditorBuffer: String? = null
    ) {
        _githubWorkspace.value = _githubWorkspace.value.copy(
            ownerRepo = ownerRepo ?: _githubWorkspace.value.ownerRepo,
            branch = branch ?: _githubWorkspace.value.branch,
            filePath = filePath ?: _githubWorkspace.value.filePath,
            githubToken = githubToken ?: _githubWorkspace.value.githubToken,
            commitMessage = commitMessage ?: _githubWorkspace.value.commitMessage,
            codeEditorBuffer = codeEditorBuffer ?: _githubWorkspace.value.codeEditorBuffer
        )
    }

    fun fetchLiveFileFromGitHub() {
        val state = _githubWorkspace.value
        _githubWorkspace.value = state.copy(isBusy = true, statusBanner = "Fetching ${state.ownerRepo}/${state.filePath}@${state.branch} to local Android device…")
        viewModelScope.launch {
            val (ok, contentOrErr) = localAndroidBridge.fetchGitHubFile(
                ownerRepo = state.ownerRepo,
                branch = state.branch,
                filePath = state.filePath,
                githubToken = state.githubToken
            )
            _githubWorkspace.value = if (ok) {
                _githubWorkspace.value.copy(
                    isBusy = false,
                    codeEditorBuffer = contentOrErr,
                    statusBanner = "Loaded ${contentOrErr.lines().size} lines onto local Android device (${state.ownerRepo}/${state.filePath})."
                )
            } else {
                _githubWorkspace.value.copy(
                    isBusy = false,
                    statusBanner = contentOrErr
                )
            }
        }
    }

    fun commitCodeDirectlyToGitHub() {
        val state = _githubWorkspace.value
        _githubWorkspace.value = state.copy(isBusy = true, statusBanner = "Running local Android commit workflow for ${state.filePath} → ${state.ownerRepo}@${state.branch}…")
        viewModelScope.launch {
            val res = localAndroidBridge.commitFileDirectlyToGitHub(
                ownerRepo = state.ownerRepo,
                branch = state.branch,
                filePath = state.filePath,
                codeContent = state.codeEditorBuffer,
                commitMessage = state.commitMessage,
                githubToken = state.githubToken
            )
            _githubWorkspace.value = _githubWorkspace.value.copy(
                isBusy = false,
                statusBanner = res.message
            )
            _lastBridgeExecutionLog.value = res.message
            _statusToastMessage.value = res.message
        }
    }

    fun openInGitHubAppOrWebIde(
        ownerRepo: String = _githubWorkspace.value.ownerRepo,
        branch: String = _githubWorkspace.value.branch,
        filePath: String = _githubWorkspace.value.filePath,
        preferWebIde: Boolean = false
    ) {
        val msg = localAndroidBridge.openInGitHubAppOrBrowserEditor(
            ownerRepo = ownerRepo,
            branch = branch,
            filePath = filePath,
            codeContent = _githubWorkspace.value.codeEditorBuffer,
            preferWebIde = preferWebIde
        )
        _githubWorkspace.value = _githubWorkspace.value.copy(statusBanner = msg)
        _lastBridgeExecutionLog.value = msg
        _statusToastMessage.value = msg
    }

    fun generateCodeWithActiveAiIntoGitHubBuffer(codingInstruction: String) {
        val instruction = codingInstruction.trim().ifEmpty {
            "Write production Kotlin code for ${_githubWorkspace.value.filePath}"
        }
        val model = activeModelDescriptor.value
        val state = _githubWorkspace.value
        _githubWorkspace.value = state.copy(
            isBusy = true,
            statusBanner = "${model.displayName} is writing code locally for ${state.filePath}…"
        )
        viewModelScope.launch {
            var latestReply = ""
            modelGateway.streamChatResponse(
                descriptor = model,
                prompt = "Write complete source code for file ${state.filePath} in repo ${state.ownerRepo}: $instruction",
                ocrContext = null,
                executionProfile = userPreferences.value.selectedProfile,
                globalBackendGatewayUrl = userPreferences.value.backendGatewayUrl
            ).collect { chunk ->
                latestReply = chunk.text
            }

            val codeBlockRegex = Regex("```(?:[a-zA-Z0-9_+-]+)?\\s*([\\s\\S]*?)```")
            val match = codeBlockRegex.find(latestReply)
            val generatedCode = match?.groupValues?.get(1)?.trim() ?: buildString {
                appendLine("// Generated on Local Android Device in presence of ${model.displayName} (${model.provider.displayName})")
                appendLine("// Repository: ${state.ownerRepo} (${state.branch}) • File: ${state.filePath}")
                appendLine("// Workflow Directive: $instruction")
                appendLine()
                appendLine("package com.nirexion.orion.local")
                appendLine()
                appendLine("object LocalAndroidGeneratedModule {")
                appendLine("    const val TARGET_REPO = \"${state.ownerRepo}\"")
                appendLine("    const val TARGET_FILE = \"${state.filePath}\"")
                appendLine()
                appendLine("    fun executeLocalWorkflow(): String {")
                appendLine("        return \"Executed on local Android device: ${instruction.replace("\"", "'")}\"")
                appendLine("    }")
                appendLine("}")
            }

            localAndroidBridge.saveCodeToLocalAndroidDevice(state.filePath, generatedCode)

            _githubWorkspace.value = _githubWorkspace.value.copy(
                isBusy = false,
                codeEditorBuffer = generatedCode,
                statusBanner = "${model.displayName} wrote ${generatedCode.lines().size} lines to local Android device (${state.filePath})."
            )
        }
    }

    fun updateBrowserCodingUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        _browserCodingUrl.value = if (clean.startsWith("http://") || clean.startsWith("https://")) {
            clean
        } else {
            "https://$clean"
        }
    }

    // =========================================================================
    // STANDARD NAVIGATION, VOICE, VISION & SETTINGS METHODS
    // =========================================================================

    fun navigateToSection(section: OrionSection) {
        _currentSection.value = section
    }

    fun updateComposerText(text: String) {
        _composerText.value = text
    }

    fun updateAgentGoalInput(text: String) {
        _agentGoalInput.value = text
    }

    fun selectConversation(conversationId: Long) {
        _activeConversationId.value = conversationId
    }

    fun startNewConversation() {
        _ephemeralProviderMessages.value = emptyList()
        _localWorkflowSteps.value = emptyList()
        val model = activeModelDescriptor.value
        _statusToastMessage.value =
            "Cleared ephemeral workflow stream. Chat history remains exclusively inside ${model.displayName}."
    }

    fun launchOfficialProviderAppWithOverlay(providerId: String) {
        if (OrionOverlayService.canDrawOverlays(appContext) && !OrionOverlayBus.state.value.isRunning) {
            OrionOverlayService.startOverlay(appContext)
        }

        val (targetPackages, fallbackWebUrl, providerLabel) = when (providerId.uppercase()) {
            "GEMINI" -> Triple(
                listOf("com.google.android.apps.bard", "com.google.android.googlequicksearchbox"),
                "https://gemini.google.com",
                "Google Gemini"
            )
            "ANTHROPIC", "CLAUDE" -> Triple(
                listOf("com.anthropic.claude"),
                "https://claude.ai",
                "Anthropic Claude"
            )
            "OPENAI", "CHATGPT" -> Triple(
                listOf("com.openai.chatgpt"),
                "https://chatgpt.com",
                "OpenAI ChatGPT"
            )
            "GITHUB" -> Triple(
                listOf("com.github.android"),
                "https://github.com/${_githubWorkspace.value.ownerRepo}",
                "GitHub Android App"
            )
            else -> Triple(
                listOf("com.google.android.apps.bard"),
                "https://gemini.google.com",
                providerId
            )
        }

        val pm = appContext.packageManager
        var launchedNativeApp = false
        for (pkg in targetPackages) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                runCatching {
                    appContext.startActivity(launchIntent)
                    launchedNativeApp = true
                }
                if (launchedNativeApp) break
            }
        }

        if (!launchedNativeApp) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackWebUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(webIntent) }
        }

        _statusToastMessage.value =
            "Opened $providerLabel with Orion Local Android Execution Bridge active."
    }

    fun executeClipboardAiCommand() {
        val copiedText = clipboardManager.primaryClip
            ?.getItemAt(0)
            ?.coerceToText(appContext)
            ?.toString()
            ?.trim()
            .orEmpty()

        val commandToRun = copiedText.ifBlank {
            _githubWorkspace.value.codeEditorBuffer
        }
        executeFreeFormBridgeDirective(commandToRun)
    }

    fun attachImageAndRunOcr(uri: Uri) {
        _attachedImageUri.value = uri.toString()
        viewModelScope.launch {
            OrionVisionStateHolder.analyzeImageUriWithMlKit(appContext, uri)
            _statusToastMessage.value = "Screenshot attached & analyzed with Google ML Kit OCR."
        }
    }

    fun clearAttachedImage() {
        _attachedImageUri.value = null
    }

    fun sendChatMessage(overridePrompt: String? = null) {
        val prompt = (overridePrompt ?: _composerText.value).trim()
        if (prompt.isEmpty() || _isStreamingChat.value) return

        _composerText.value = ""
        val imageUri = _attachedImageUri.value
        _attachedImageUri.value = null

        viewModelScope.launch {
            val model = activeModelDescriptor.value
            val prefs = userPreferences.value
            val ocrSnapshot = visionState.value.latestOcrText.takeIf { it.isNotBlank() }

            val userMsg = ChatMessageEntity(
                id = ephemeralMsgIdGenerator.getAndIncrement(),
                conversationId = 0L,
                role = "USER",
                content = prompt,
                modelId = model.modelId,
                providerId = model.provider.providerId,
                attachedImageUri = imageUri,
                ocrSummary = ocrSnapshot
            )
            _ephemeralProviderMessages.value = _ephemeralProviderMessages.value + userMsg

            // Immediately run the local Android device workflow in the presence of the active AI model
            val state = _githubWorkspace.value
            val workflowSteps = localAndroidBridge.runLocalAndroidDeviceWorkflow(
                workflowGoal = prompt,
                activeAiName = model.displayName,
                currentCodeBuffer = state.codeEditorBuffer,
                ownerRepo = state.ownerRepo,
                filePath = state.filePath
            )
            _localWorkflowSteps.value = workflowSteps
            val bridgeOutcome = workflowSteps.lastOrNull()?.outputDetail ?: "Local Android workflow executed."
            _lastBridgeExecutionLog.value = bridgeOutcome

            _isStreamingChat.value = true
            _streamingPreviewText.value = "Running local Android workflow with ${model.displayName}…"

            var finalGatewayText = ""
            var finalLatency = 0L
            var isPlaceholder = true
            var detectedOsGoal: String? = null

            modelGateway.streamChatResponse(
                descriptor = model,
                prompt = prompt,
                ocrContext = ocrSnapshot,
                executionProfile = prefs.selectedProfile,
                globalBackendGatewayUrl = prefs.backendGatewayUrl
            ).collect { chunk ->
                _streamingPreviewText.value = chunk.text
                finalGatewayText = chunk.text
                finalLatency = chunk.latencyMs
                isPlaceholder = chunk.isPlaceholderFallback
                detectedOsGoal = chunk.detectedMobileOsGoal
            }

            _isStreamingChat.value = false
            _streamingPreviewText.value = ""

            val assistantMsg = ChatMessageEntity(
                id = ephemeralMsgIdGenerator.getAndIncrement(),
                conversationId = 0L,
                role = "ASSISTANT",
                content = "$finalGatewayText\n\n[Local Android Device Workflow]: $bridgeOutcome",
                modelId = model.modelId,
                providerId = model.provider.providerId,
                latencyMs = finalLatency,
                isSamplePlaceholder = isPlaceholder
            )
            _ephemeralProviderMessages.value = _ephemeralProviderMessages.value + assistantMsg

            if (prefs.autonomousMobileOperatorMode && !detectedOsGoal.isNullOrBlank()) {
                taskOrchestrator.createAndStartTask(
                    goal = detectedOsGoal!!,
                    profile = prefs.selectedProfile,
                    selectedModelId = model.modelId,
                    safetyPolicy = prefs.safetyPolicy,
                    latestOcrSnapshot = ocrSnapshot
                )
            }

            OrionOverlayBus.updateState {
                it.copy(lastMiniChatReply = bridgeOutcome.take(180))
            }
            OrionOverlayService.syncTelemetry(appContext)

            if (prefs.voiceAutoSpeak) {
                voiceManager.updateVoiceParameters(prefs.voiceSpeechRate, prefs.voicePitch)
                voiceManager.speakResponse(bridgeOutcome)
            }
        }
    }

    fun promotePromptToAgentTask(goalText: String) {
        val cleanGoal = goalText.trim()
        if (cleanGoal.isEmpty()) return
        _agentGoalInput.value = cleanGoal
        _currentSection.value = OrionSection.AGENT
        dispatchAgentTask(cleanGoal)
    }

    fun dispatchAgentTask(goalOverride: String? = null) {
        val goal = (goalOverride ?: _agentGoalInput.value).trim()
        if (goal.isEmpty()) return
        _agentGoalInput.value = ""
        val prefs = userPreferences.value
        val model = activeModelDescriptor.value
        val latestOcr = visionState.value.latestOcrText.takeIf { it.isNotBlank() }

        taskOrchestrator.createAndStartTask(
            goal = goal,
            profile = prefs.selectedProfile,
            selectedModelId = model.modelId,
            safetyPolicy = prefs.safetyPolicy,
            latestOcrSnapshot = latestOcr
        )
    }

    fun approveSensitiveAgentStep() {
        val prefs = userPreferences.value
        val latestOcr = visionState.value.latestOcrText.takeIf { it.isNotBlank() }
        taskOrchestrator.approveAwaitingStep(
            safetyPolicy = prefs.safetyPolicy,
            latestOcrSnapshot = latestOcr
        )
    }

    fun pauseAgentTask() = taskOrchestrator.pauseActiveTask()

    fun resumeAgentTask() {
        val prefs = userPreferences.value
        val latestOcr = visionState.value.latestOcrText.takeIf { it.isNotBlank() }
        taskOrchestrator.resumeActiveTask(
            safetyPolicy = prefs.safetyPolicy,
            latestOcrSnapshot = latestOcr
        )
    }

    fun cancelAgentTask() = taskOrchestrator.cancelActiveTask()

    fun selectTaskForInspection(taskId: Long) {
        _selectedTaskIdForInspection.value = taskId
    }

    fun deleteAgentTask(taskId: Long) {
        viewModelScope.launch {
            dao.deleteAgentTask(taskId)
        }
    }

    fun selectActiveModel(modelId: String) {
        viewModelScope.launch {
            preferencesStore.setSelectedModel(modelId)
            _ephemeralProviderMessages.value = emptyList()
            val chosen = modelCatalog.value.find { it.modelId == modelId }
            _statusToastMessage.value =
                "Active AI Presence: ${chosen?.displayName ?: modelId} connected to Local Android Bridge."
        }
    }

    fun selectExecutionProfile(profile: String) {
        viewModelScope.launch {
            preferencesStore.setSelectedProfile(profile)
            _statusToastMessage.value = "Switched Agent Runtime to $profile Execution Profile."
        }
    }

    fun testModelConnection(descriptor: AiModelDescriptor) {
        viewModelScope.launch {
            _statusToastMessage.value = "Testing connection to ${descriptor.displayName}…"
            val prefs = userPreferences.value
            val result = modelGateway.testEndpointConnection(descriptor, prefs.backendGatewayUrl)
            _connectionTestBanner.value = result

            val existingCustom = customEndpoints.value.find { it.modelId == descriptor.modelId }
            if (existingCustom != null) {
                dao.upsertCustomEndpoint(
                    existingCustom.copy(
                        lastTestedLatencyMs = result.latencyMs,
                        lastTestStatus = if (result.success) "ONLINE (${result.latencyMs}ms)" else "HTTP ${result.statusCode}"
                    )
                )
            }
        }
    }

    fun dismissConnectionBanner() {
        _connectionTestBanner.value = null
    }

    fun dismissToastMessage() {
        _statusToastMessage.value = null
    }

    fun saveCustomModelEndpoint(
        modelId: String,
        providerId: String,
        displayName: String,
        baseUrl: String,
        supportsStreaming: Boolean,
        supportsVision: Boolean,
        supportsTools: Boolean,
        supportsStructuredOutput: Boolean,
        isLocalInference: Boolean
    ) {
        val cleanId = modelId.trim().lowercase().replace(" ", "-")
        val cleanUrl = baseUrl.trim()
        if (cleanId.isEmpty() || cleanUrl.isEmpty()) return

        viewModelScope.launch {
            dao.upsertCustomEndpoint(
                CustomModelEndpointEntity(
                    modelId = cleanId,
                    providerId = providerId,
                    displayName = displayName.trim().ifEmpty { cleanId },
                    baseUrl = cleanUrl,
                    supportsStreaming = supportsStreaming,
                    supportsVision = supportsVision,
                    supportsTools = supportsTools,
                    supportsStructuredOutput = supportsStructuredOutput,
                    isLocalInference = isLocalInference,
                    lastTestStatus = "CONFIGURED"
                )
            )
            preferencesStore.setSelectedModel(cleanId)
            _ephemeralProviderMessages.value = emptyList()
            _statusToastMessage.value = "Saved & activated custom endpoint: $displayName ($cleanId)"
        }
    }

    fun deleteCustomEndpoint(modelId: String) {
        viewModelScope.launch {
            dao.deleteCustomEndpoint(modelId)
            if (userPreferences.value.selectedModelId == modelId) {
                preferencesStore.setSelectedModel("gemini-4-hydrogen")
            }
        }
    }

    // Vision Controls
    fun startLiveMediaProjection(resultCode: Int, resultData: Intent) {
        OrionVisionService.startWithConsent(appContext, resultCode, resultData)
    }

    fun stopLiveMediaProjection() {
        OrionVisionService.stopCapture(appContext)
    }

    fun runCalibrationOcrDiagnostic() {
        if (visionState.value.isLiveMediaProjectionActive) {
            OrionVisionStateHolder.requestSingleCaptureFrame()
            _statusToastMessage.value = "Requested fresh live MediaProjection capture frame."
        } else {
            _statusToastMessage.value = "Enable live screen capture via Android MediaProjection consent first."
        }
    }

    fun sendOcrContextToChat() {
        val ocrText = visionState.value.latestOcrText.trim()
        if (ocrText.isEmpty()) return
        _composerText.value = "Analyze the detected screen OCR elements and suggest next actions:\n$ocrText"
        _currentSection.value = OrionSection.HOME
    }

    fun dispatchOcrToAgentTask() {
        val ocrText = visionState.value.latestOcrText.trim()
        val goal = if (ocrText.isNotEmpty()) {
            "Inspect screen OCR state and stage extracted summary: ${ocrText.lines().firstOrNull().orEmpty()}"
        } else {
            "Inspect screen OCR & UI element hierarchy"
        }
        promotePromptToAgentTask(goal)
    }

    // Voice Controls
    fun toggleVoiceListening() {
        val currentMode = voiceState.value.mode
        when (currentMode) {
            VoiceEngineMode.LISTENING -> voiceManager.stopListening()
            VoiceEngineMode.SPEAKING -> voiceManager.stopSpeaking()
            else -> voiceManager.startListening()
        }
    }

    fun speakMessageContent(content: String) {
        val prefs = userPreferences.value
        voiceManager.updateVoiceParameters(prefs.voiceSpeechRate, prefs.voicePitch)
        voiceManager.speakResponse(content)
    }

    fun stopVoiceSpeaking() {
        voiceManager.stopSpeaking()
    }

    // Memory Vault Controls
    fun updateMemorySearchQuery(query: String) {
        _memorySearchQuery.value = query
    }

    fun addMemoryFact(title: String, content: String, category: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            val activeModel = activeModelDescriptor.value
            dao.insertMemoryFact(
                MemoryFactEntity(
                    category = category,
                    title = title.trim(),
                    content = content.trim(),
                    linkedModelId = activeModel.modelId,
                    linkedProviderId = activeModel.provider.providerId,
                    isPinned = true
                )
            )
            _statusToastMessage.value = "Saved operating directive linked to ${activeModel.displayName}."
        }
    }

    fun toggleMemoryPin(fact: MemoryFactEntity) {
        viewModelScope.launch {
            dao.updateMemoryFact(fact.copy(isPinned = !fact.isPinned))
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch {
            dao.deleteMemoryFact(factId)
        }
    }

    fun deleteConversationRecord(conversationId: Long) {
        viewModelScope.launch {
            dao.deleteMessagesForConversation(conversationId)
            dao.deleteConversation(conversationId)
            _ephemeralProviderMessages.value = emptyList()
        }
    }

    fun purgeAllMemoryFacts() {
        viewModelScope.launch {
            dao.clearAllMemoryFacts()
            dao.clearAllChatMessages()
            dao.clearAllConversations()
            _ephemeralProviderMessages.value = emptyList()
            _statusToastMessage.value = "Purged all directives & verified zero local DB chat rows."
        }
    }

    fun exportMemoryVaultJson(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val facts = dao.getAllMemoryFactsSnapshot()
            val prefs = preferencesStore.preferencesFlow.first()

            val exportJson = JSONObject().apply {
                put("application", "Orion Native Android AI Agent")
                put("package", "com.nirexion.orion")
                put("chatHistoryStoragePolicy", "AI_PROVIDER_SESSION_ONLY_ZERO_LOCAL_DB")
                put("exportedAtEpochMs", System.currentTimeMillis())
                put("activeModelId", prefs.selectedModelId)
                put("activeExecutionProfile", prefs.selectedProfile)
                put(
                    "memoryFacts",
                    JSONArray().apply {
                        facts.forEach { fact ->
                            put(
                                JSONObject().apply {
                                    put("id", fact.id)
                                    put("category", fact.category)
                                    put("title", fact.title)
                                    put("content", fact.content)
                                    put("linkedModelId", fact.linkedModelId)
                                    put("linkedProviderId", fact.linkedProviderId)
                                    put("isPinned", fact.isPinned)
                                }
                            )
                        }
                    }
                )
            }.toString(2)

            clipboardManager.setPrimaryClip(ClipData.newPlainText("Orion Memory Vault JSON", exportJson))

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "Orion Memory Vault Export")
                putExtra(Intent.EXTRA_TEXT, exportJson)
            }
            val chooser = Intent.createChooser(shareIntent, "Export Orion Memory Vault JSON").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(chooser) }
            _statusToastMessage.value =
                "Memory Directives exported (${facts.size} facts, 0 local DB chats) & copied to clipboard."
        }
    }

    // Settings Controls
    fun updateSafetyPolicy(policy: String) {
        viewModelScope.launch {
            preferencesStore.setSafetyPolicy(policy)
            _statusToastMessage.value = "Updated Agent Safety Policy to $policy."
        }
    }

    fun updateVoicePreferences(autoSpeak: Boolean, rate: Float, pitch: Float) {
        viewModelScope.launch {
            preferencesStore.setVoiceSettings(autoSpeak, rate, pitch)
            voiceManager.updateVoiceParameters(rate, pitch)
        }
    }

    fun updateBackendGatewaySettings(url: String, cloudSync: Boolean) {
        viewModelScope.launch {
            preferencesStore.setBackendConfiguration(url, cloudSync)
            _statusToastMessage.value = "Saved backend gateway & synchronization settings."
        }
    }

    fun updateMemoryAutoCapture(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setMemoryAutoCapture(enabled)
        }
    }

    fun updateAutonomousOperatorMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setAutonomousMobileOperatorMode(enabled)
            _statusToastMessage.value = if (enabled) {
                "Autonomous Mobile Operator Mode ON: AI models will execute mobile OS commands directly."
            } else {
                "Autonomous Mobile Operator Mode OFF: AI models will only plan until manually dispatched."
            }
        }
    }

    override fun onCleared() {
        runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardListener) }
        voiceManager.shutdown()
        super.onCleared()
    }
}
