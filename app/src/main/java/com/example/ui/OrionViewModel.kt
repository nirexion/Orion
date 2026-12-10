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

    val conversations: StateFlow<List<ConversationEntity>> = dao.observeConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeMessages: StateFlow<List<ChatMessageEntity>> = combine(
        _activeConversationId,
        conversations
    ) { selectedId, convList ->
        selectedId ?: convList.firstOrNull()?.id
    }.flatMapLatest { convId ->
        if (convId == null) flowOf(emptyList()) else dao.observeMessages(convId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    val filteredConversationsInMemory: StateFlow<List<ConversationEntity>> = _memorySearchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) dao.observeConversations() else dao.searchConversations(query.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        // Wire Floating Overlay Assistant callbacks into OrionViewModel
        OrionOverlayBus.onQuickPromptSubmitted = { quickPrompt ->
            sendChatMessage(quickPrompt)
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

        // Keep overlay telemetry synchronized with active model, profile, and task state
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
                        "Agent Runtime Standby • ${prefs.selectedProfile} Profile"
                }
                Triple(model.displayName, prefs.selectedProfile, taskLabel)
            }.collect { (modelName, profile, taskStatus) ->
                OrionOverlayBus.updateState {
                    it.copy(
                        selectedModelDisplay = modelName,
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

    fun startNewConversation() {
        viewModelScope.launch {
            val model = activeModelDescriptor.value
            val id = dao.insertConversation(
                ConversationEntity(
                    title = "New Orion Session (${model.displayName})",
                    modelId = model.modelId,
                    providerId = model.provider.providerId,
                    messageCount = 0
                )
            )
            _activeConversationId.value = id
        }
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

            // Ensure an active conversation exists
            val currentConversations = conversations.value
            val convId = _activeConversationId.value
                ?: currentConversations.firstOrNull()?.id
                ?: dao.insertConversation(
                    ConversationEntity(
                        title = prompt.take(44),
                        modelId = model.modelId,
                        providerId = model.provider.providerId,
                        messageCount = 0
                    )
                )
            _activeConversationId.value = convId

            // Insert user turn
            dao.insertMessage(
                ChatMessageEntity(
                    conversationId = convId,
                    role = "USER",
                    content = prompt,
                    modelId = model.modelId,
                    providerId = model.provider.providerId,
                    attachedImageUri = imageUri,
                    ocrSummary = ocrSnapshot
                )
            )

            // Auto-capture user preference to Memory Vault if enabled and prompt mentions preference/remember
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
            _streamingPreviewText.value = "Routing to ${model.displayName}…"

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

            dao.insertMessage(
                ChatMessageEntity(
                    conversationId = convId,
                    role = "ASSISTANT",
                    content = finalGatewayText,
                    modelId = model.modelId,
                    providerId = model.provider.providerId,
                    latencyMs = finalLatency,
                    isSamplePlaceholder = isPlaceholder
                )
            )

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
                _statusToastMessage.value = "${model.displayName} dispatched mobile operation (${prefs.selectedProfile} Profile)."
            }

            // Update conversation metadata
            val existingConv = conversations.value.find { it.id == convId }
            if (existingConv != null) {
                dao.updateConversation(
                    existingConv.copy(
                        title = if (existingConv.messageCount == 0) prompt.take(44) else existingConv.title,
                        modelId = model.modelId,
                        providerId = model.provider.providerId,
                        updatedAt = System.currentTimeMillis(),
                        messageCount = existingConv.messageCount + 2
                    )
                )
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
     * Explicitly persists the user's choice in DataStore. Never silently switches models.
     */
    fun selectActiveModel(modelId: String) {
        viewModelScope.launch {
            preferencesStore.setSelectedModel(modelId)
            val chosen = modelCatalog.value.find { it.modelId == modelId }
            _statusToastMessage.value = "Locked active model to ${chosen?.displayName ?: modelId}."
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
            _statusToastMessage.value = "Saved memory record linked to ${activeModel.displayName}."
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
            if (_activeConversationId.value == conversationId) {
                _activeConversationId.value = null
            }
        }
    }

    fun purgeAllMemoryFacts() {
        viewModelScope.launch {
            dao.clearAllMemoryFacts()
            _statusToastMessage.value = "Purged all memory facts from local Room storage."
        }
    }

    fun exportMemoryVaultJson(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val facts = dao.getAllMemoryFactsSnapshot()
            val messages = dao.getRecentMessagesSnapshot()
            val prefs = preferencesStore.preferencesFlow.first()

            val exportJson = JSONObject().apply {
                put("application", "Orion Native Android AI Agent")
                put("package", "com.nirexion.orion")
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
                put(
                    "recentMessages",
                    JSONArray().apply {
                        messages.take(30).forEach { msg ->
                            put(
                                JSONObject().apply {
                                    put("role", msg.role)
                                    put("modelId", msg.modelId)
                                    put("providerId", msg.providerId)
                                    put("content", msg.content)
                                    put("timestamp", msg.timestamp)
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
            _statusToastMessage.value = "Memory Vault exported to JSON (${facts.size} facts, ${messages.size} messages) & copied to clipboard."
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
