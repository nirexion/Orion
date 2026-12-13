package com.example.orion.bridge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.UiUnderstandingResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Conversation Bridge & Session Manager (conversation-bridge + session-manager).
 *
 * Enforces ORION's core conversation-history architectural invariants:
 * - Conversation history belongs exclusively to the selected AI provider.
 * - Never silently switches providers.
 * - Never stores chat transcripts in Room or any local history table.
 * - Preserves ONLY the opaque providerConversationId / lastProviderResponseId across turns & restarts.
 * - Provides explicit, user-controlled ChatGPT Android App Handoff without accessing private app storage.
 */
class ConversationBridgeManager(
    private val adapters: Map<BridgeProviderType, AiProviderAdapter> = defaultAdapters(),
    private val onPersistConversationPointer: suspend (providerId: String, conversationId: String, lastResponseId: String) -> Unit = { _, _, _ -> }
) {
    private val _sessionState = MutableStateFlow(ProviderBridgeSessionState())
    val sessionState: StateFlow<ProviderBridgeSessionState> = _sessionState.asStateFlow()

    fun hydrateFromPreferences(
        providerType: BridgeProviderType,
        modelId: String,
        ownershipMode: ConversationOwnershipMode,
        hasApiKey: Boolean,
        savedConversationId: String,
        savedLastResponseId: String
    ) {
        val current = _sessionState.value
        val providerChanged = current.providerType != providerType
        val status = when {
            ownershipMode == ConversationOwnershipMode.CHATGPT_APP_HANDOFF ->
                BridgeConnectionStatus.HANDOFF_MODE
            hasApiKey || providerType.isLocalModel ->
                BridgeConnectionStatus.READY
            else ->
                BridgeConnectionStatus.DISCONNECTED
        }
        _sessionState.value = current.copy(
            providerType = providerType,
            modelId = modelId,
            ownershipMode = ownershipMode,
            connectionStatus = if (current.connectionStatus == BridgeConnectionStatus.STREAMING) {
                current.connectionStatus
            } else {
                status
            },
            providerConversationId = if (providerChanged) savedConversationId else current.providerConversationId.ifBlank { savedConversationId },
            lastProviderResponseId = if (providerChanged) savedLastResponseId else current.lastProviderResponseId.ifBlank { savedLastResponseId }
        )
    }

    fun startAutomationSession(): String {
        val sessionId = "orion-sess-${UUID.randomUUID().toString().take(8)}"
        _sessionState.value = _sessionState.value.copy(
            activeAutomationSessionId = sessionId,
            lastUpdatedMs = System.currentTimeMillis()
        )
        return sessionId
    }

    suspend fun resetProviderConversation(providerId: String) {
        _sessionState.value = _sessionState.value.copy(
            providerConversationId = "",
            lastProviderResponseId = "",
            activeAutomationSessionId = "",
            turnCount = 0,
            lastStreamingPreview = "",
            lastStructuredActionJson = "",
            lastErrorNotice = null,
            lastScreenInterpretation = "Session terminated. Next bridge observation starts a fresh provider-managed conversation.",
            lastUpdatedMs = System.currentTimeMillis()
        )
        onPersistConversationPointer(providerId, "", "")
    }

    /**
     * Transmits an authorized sanitized screen observation to the EXACT selected AI provider,
     * preserving the same providerConversationId / previous_response_id across turns.
     */
    suspend fun sendObservationToSelectedProvider(
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig
    ): BridgeProviderResponse {
        val current = _sessionState.value
        val adapter = adapters[config.providerType]
            ?: return BridgeProviderResponse(
                ok = false,
                providerId = config.providerType.id,
                modelId = config.modelId,
                screenInterpretation = "No adapter registered for ${config.providerType.displayName}.",
                structuredAction = null,
                errorCode = "ADAPTER_MISSING",
                errorMessage = "Selected provider '${config.providerType.displayName}' is unavailable. ORION will not silently switch providers."
            )

        if (config.ownershipMode == ConversationOwnershipMode.CHATGPT_APP_HANDOFF) {
            return BridgeProviderResponse(
                ok = false,
                providerId = config.providerType.id,
                modelId = config.modelId,
                screenInterpretation = "ChatGPT App Handoff mode is active. Use 'Handoff to ChatGPT App' to send this sanitized screen observation directly into your consumer ChatGPT thread.",
                structuredAction = null,
                errorCode = "HANDOFF_MODE_ACTIVE",
                errorMessage = "Switch to Provider API mode (with OpenAI API key) for automated closed-loop turns, or tap Handoff to ChatGPT App."
            )
        }

        // Security & Privacy Consent Guard: require explicit user opt-in before transmitting screen data to external cloud providers
        val isExternalCloudEndpoint = !config.providerType.isLocalModel &&
            !config.endpointUrl.contains("127.0.0.1") &&
            !config.endpointUrl.contains("localhost")
        if (isExternalCloudEndpoint && !config.allowExternalScreenTransmission) {
            return BridgeProviderResponse(
                ok = false,
                providerId = config.providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Blocked by Privacy Consent Guard: External screen transmission is disabled.",
                structuredAction = null,
                errorCode = "EXTERNAL_CONSENT_REQUIRED",
                errorMessage = "Enable 'Allow External Screen Transmission' in Security Settings before sending Android screen observations to ${config.providerType.displayName}, or switch to local SPIKE/Ollama."
            )
        }

        val boundTurn = turn.copy(
            providerConversationId = turn.providerConversationId?.ifBlank { null }
                ?: current.providerConversationId.ifBlank { null },
            lastProviderResponseId = turn.lastProviderResponseId?.ifBlank { null }
                ?: current.lastProviderResponseId.ifBlank { null },
            turnIndex = current.turnCount + 1
        )

        val streamAccumulator = StringBuilder()
        _sessionState.value = current.copy(
            providerType = config.providerType,
            modelId = config.modelId,
            connectionStatus = BridgeConnectionStatus.STREAMING,
            lastStreamingPreview = "",
            lastErrorNotice = null
        )

        val response = adapter.sendObservationTurn(
            turn = boundTurn,
            config = config,
            onStreamDelta = { delta ->
                streamAccumulator.append(delta)
                _sessionState.value = _sessionState.value.copy(
                    lastStreamingPreview = streamAccumulator.toString().takeLast(600)
                )
            }
        )

        val newConvId = response.returnedConversationId?.ifBlank { null }
            ?: boundTurn.providerConversationId.orEmpty()
        val newRespId = response.returnedResponseId?.ifBlank { null }
            ?: boundTurn.lastProviderResponseId.orEmpty()

        val nextStatus = when {
            response.ok -> BridgeConnectionStatus.READY
            response.errorCode == "RATE_LIMITED" -> BridgeConnectionStatus.RATE_LIMITED
            response.errorCode == "AUTH_REQUIRED" || response.errorCode == "INVALID_API_KEY" ->
                BridgeConnectionStatus.AUTH_ERROR
            else -> BridgeConnectionStatus.READY
        }

        val actionSummary = response.structuredAction?.let { act ->
            """{"action":"${act.action}","target":"${act.target}","reason":"${act.reason}","requires_confirmation":${act.requiresConfirmation}}"""
        }.orEmpty()

        _sessionState.value = _sessionState.value.copy(
            providerType = config.providerType,
            modelId = config.modelId,
            connectionStatus = nextStatus,
            providerConversationId = newConvId,
            lastProviderResponseId = newRespId,
            turnCount = if (response.ok) current.turnCount + 1 else current.turnCount,
            lastScreenInterpretation = response.screenInterpretation,
            lastStructuredActionJson = actionSummary,
            lastErrorNotice = if (response.ok) null else response.errorMessage,
            lastUpdatedMs = System.currentTimeMillis()
        )

        if (response.ok && (newConvId.isNotBlank() || newRespId.isNotBlank())) {
            onPersistConversationPointer(config.providerType.id, newConvId, newRespId)
        }

        return response
    }

    /**
     * Explicit, user-controlled handoff between ORION and the official ChatGPT Android application.
     * Copies sanitized observation context (never passwords/tokens) and opens the ChatGPT app or share sheet.
     */
    fun launchExplicitChatGptAppHandoff(
        context: Context,
        objective: String,
        observed: ObservedScreenState,
        understanding: UiUnderstandingResult
    ): Pair<Boolean, String> {
        val handoffText = buildString {
            appendLine("[ORION → ChatGPT Screen Observation Handoff]")
            if (objective.isNotBlank()) appendLine("Objective: $objective")
            appendLine("Active App: ${observed.activeAppName} (${observed.activePackage})")
            appendLine("Detected State: ${understanding.stateSummary}")
            if (understanding.detectedPythonTraceback != null) {
                appendLine("Python Error: ${understanding.detectedPythonTraceback.take(500)}")
            }
            val controls = understanding.availableControlsSummary.take(14)
            if (controls.isNotEmpty()) {
                appendLine("Visible Controls (passwords redacted): ${controls.joinToString(", ")}")
            }
            if (observed.ocrText.isNotBlank()) {
                appendLine("OCR Excerpt: ${observed.ocrText.take(600)}")
            }
            appendLine("Reply with the next structured ORION action JSON so I can continue in this exact ChatGPT conversation.")
        }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ORION Screen Observation", handoffText))

        val chatGptPkg = "com.openai.chatgpt"
        val launchIntent = context.packageManager.getLaunchIntentForPackage(chatGptPkg)
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true to "Copied sanitized screen observation to clipboard and opened the official ChatGPT Android app."
        } else {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "ORION Android Screen Observation")
                putExtra(Intent.EXTRA_TEXT, handoffText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(shareIntent, "Send ORION Observation to ChatGPT").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
            true to "ChatGPT app not detected; copied sanitized observation and opened Android Share sheet."
        }
    }

    suspend fun checkProviderHealth(config: BridgeProviderConfig): ProviderHealthStatus {
        val adapter = adapters[config.providerType]
            ?: return ProviderHealthStatus(
                providerType = config.providerType,
                healthy = false,
                message = "No adapter registered for ${config.providerType.displayName}."
            )
        return adapter.checkHealth(config)
    }

    fun cancelActiveProviderRequest(providerType: BridgeProviderType) {
        adapters[providerType]?.cancelActiveRequest()
    }

    companion object {
        fun defaultAdapters(): Map<BridgeProviderType, AiProviderAdapter> = mapOf(
            BridgeProviderType.SPIKE to com.example.orion.spike.SpikeAiProviderBridgeAdapter(),
            BridgeProviderType.OPENAI to OpenAiResponsesAdapter(),
            BridgeProviderType.GEMINI to GeminiMultimodalAdapter(),
            BridgeProviderType.ANTHROPIC to AnthropicMultimodalAdapter(),
            BridgeProviderType.OLLAMA to CompatibleMultimodalAdapter(BridgeProviderType.OLLAMA),
            BridgeProviderType.CUSTOM to CompatibleMultimodalAdapter(BridgeProviderType.CUSTOM)
        )
    }
}
