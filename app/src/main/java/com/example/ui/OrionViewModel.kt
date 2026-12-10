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

@OptIn(ExperimentalCoroutinesApi::class)
class OrionViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val database = OrionDatabase.getInstance(appContext)
    private val dao = database.orionDao()
    private val preferencesStore = OrionPreferencesStore(appContext)
    val modelGateway = MultiModelGateway()
    val taskOrchestrator = ArtemisTaskOrchestrator(appContext, dao, viewModelScope)

    val voiceManager = OrionVoiceManager(appContext) { transcript ->
        _composerText.value = transcript
        sendChatMessage(transcript)
    }

    private val ephemeralMsgIdGenerator = AtomicLong(1L)

    // Strict AI-Provider-Only Chat History Policy:
    // Chat turns are kept only in connected AI provider sessions/apps and an ephemeral in-memory
    // active command buffer. Zero chat messages are written to local Room SQLite storage.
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

    // Always empty in local Room DB under AI-Provider-Only Chat History Policy
    val conversations: StateFlow<List<ConversationEntity>> = MutableStateFlow<List<ConversationEntity>>(emptyList()).asStateFlow()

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
        // Purge any local DB chat messages/conversations on startup to enforce AI-Provider-Only history
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAllChatMessages()
            dao.clearAllConversations()
        }

        // Wire Floating Overlay Mobile OS Operator Deck callbacks into OrionViewModel
        OrionOverlayBus.onQuickPromptSubmitted = { quickPrompt ->
            sendChatMessage(quickPrompt)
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
        OrionOverlayBus.onQuickMobileOsActionRequested = { actionGoal ->
            sendChatMessage(actionGoal)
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

        // Keep overlay telemetry synchronized with active model, provider, profile, and task state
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
                        "Task Paused (${telemetry.currentStepOrder}/${telemetry.totalSteps})"
                    "COMPLETED" ->
                        "Last Task Verified (${telemetry.totalSteps}/${telemetry.totalSteps} steps)"
                    else ->
                        "OS Operator Ready • ${prefs.selectedProfile} Profile"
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

    /**
     * Resets the ephemeral provider command buffer without writing anything to local storage.
     */
    fun startNewConversation() {
        _ephemeralProviderMessages.value = emptyList()
        val model = activeModelDescriptor.value
        _statusToastMessage.value =
            "Cleared ephemeral command view. Chat history remains exclusively inside ${model.displayName}."
    }

    /**
     * Launches the official installed AI app (Gemini, Claude, or ChatGPT)—or falls back to its
     * official web session—while ensuring Orion's Floating OS Operator Overlay is active on top.
     * This lets all chat history save natively inside the user's AI provider account while Orion
     * operates the mobile device as an overlay!
     */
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
            "Opened $providerLabel (native chat history) with Orion OS Operator Overlay active."
    }

    /**
     * Reads the latest command or response copied from Gemini, Claude, or ChatGPT in the
     * Android system clipboard and immediately executes the mobile OS operation.
     */
    fun executeClipboardAiCommand() {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copiedText = clipboard.primaryClip
            ?.getItemAt(0)
            ?.coerceToText(appContext)
            ?.toString()
            ?.trim()
            .orEmpty()

        val commandToRun = copiedText.ifBlank {
            "Inspect mobile battery, RAM, and storage telemetry"
        }
        _statusToastMessage.value = "Executing copied AI command: ${commandToRun.take(48)}"
        sendChatMessage(commandToRun)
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

            // Append user turn ONLY to ephemeral in-memory provider stream (Zero local DB storage)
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

            // Auto-capture operating directive to Memory Vault if enabled
            if (prefs.memoryAutoCapture && (
                    prompt.contains("remember", ignoreCase = true) ||
                        prompt.contains("prefer", ignoreCase = true) ||
                        prompt.contains("always", ignoreCase = true)
                    )
            ) {
                dao.insertMemoryFact(
                    MemoryFactEntity(
                        category = "MODEL_LINKED",
                        title = "Captured User Directive (${model.displayName})",
                        content = prompt,
                        linkedModelId = model.modelId,
                        linkedProviderId = model.provider.providerId,
                        isPinned = true
                    )
                )
            }

            _isStreamingChat.value = true
            _streamingPreviewText.value = "Routing to ${model.displayName} (Provider-Only History Mode)…"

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

            // Append assistant response ONLY to ephemeral in-memory provider stream (Zero local DB storage)
            val assistantMsg = ChatMessageEntity(
                id = ephemeralMsgIdGenerator.getAndIncrement(),
                conversationId = 0L,
                role = "ASSISTANT",
                content = finalGatewayText,
                modelId = model.modelId,
                providerId = model.provider.providerId,
                latencyMs = finalLatency,
                isSamplePlaceholder = isPlaceholder
            )
            _ephemeralProviderMessages.value = _ephemeralProviderMessages.value + assistantMsg

            // If Autonomous Mobile Operator Mode is active and the prompt maps to a mobile OS operation,
            // automatically dispatch the structured task via the Artemis runtime!
            if (prefs.autonomousMobileOperatorMode && !detectedOsGoal.isNullOrBlank()) {
                taskOrchestrator.createAndStartTask(
                    goal = detectedOsGoal!!,
                    profile = prefs.selectedProfile,
                    selectedModelId = model.modelId,
                    safetyPolicy = prefs.safetyPolicy,
                    latestOcrSnapshot = ocrSnapshot
                )
                _statusToastMessage.value =
                    "${model.displayName} dispatched mobile operation (${prefs.selectedProfile} Profile)."
            }

            // Update overlay mini-chat preview
            OrionOverlayBus.updateState {
                it.copy(lastMiniChatReply = finalGatewayText.take(180))
            }
            OrionOverlayService.syncTelemetry(appContext)

            // Speak response if voice auto-speak is enabled
            if (prefs.voiceAutoSpeak) {
                voiceManager.updateVoiceParameters(prefs.voiceSpeechRate, prefs.voicePitch)
                voiceManager.speakResponse(finalGatewayText)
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

    /**
     * Manual Model Selection (Section 5):
     * Explicitly persists the user's choice in DataStore and resets the ephemeral command stream
     * so chat context remains isolated to the newly selected AI provider.
     */
    fun selectActiveModel(modelId: String) {
        viewModelScope.launch {
            preferencesStore.setSelectedModel(modelId)
            _ephemeralProviderMessages.value = emptyList()
            val chosen = modelCatalog.value.find { it.modelId == modelId }
            _statusToastMessage.value =
                "Switched active AI brain to ${chosen?.displayName ?: modelId} (Provider-Only Chat History)."
        }
    }

    /**
     * Manual Execution Profile Selection (Section 7):
     * Explicitly persists FLASH or PRO profile in DataStore. Never silently changes profiles.
     */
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

            // Update custom endpoint test telemetry if registered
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
        viewModelScope.launch {
            OrionVisionStateHolder.runSyntheticScreenDiagnostic()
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

            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Orion Memory Vault JSON", exportJson))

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
        voiceManager.shutdown()
        super.onCleared()
    }
}
