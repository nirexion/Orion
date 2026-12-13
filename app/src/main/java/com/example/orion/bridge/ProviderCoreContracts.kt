package com.example.orion.bridge

import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.PlannedMissionStep

enum class BridgeProviderType(
    val id: String,
    val displayName: String,
    val defaultModel: String,
    val defaultEndpoint: String,
    val supportsServerSideConversationId: Boolean,
    val supportsStreaming: Boolean,
    val isLocalModel: Boolean = false
) {
    OPENAI(
        id = "OPENAI",
        displayName = "ChatGPT / OpenAI API",
        defaultModel = "gpt-4o",
        defaultEndpoint = "https://api.openai.com/v1/responses",
        supportsServerSideConversationId = true,
        supportsStreaming = true
    ),
    GEMINI(
        id = "GEMINI",
        displayName = "Google Gemini",
        defaultModel = "gemini-2.5-flash",
        defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
        supportsServerSideConversationId = false,
        supportsStreaming = false
    ),
    ANTHROPIC(
        id = "ANTHROPIC",
        displayName = "Anthropic Claude",
        defaultModel = "claude-3-5-sonnet-latest",
        defaultEndpoint = "https://api.anthropic.com/v1/messages",
        supportsServerSideConversationId = false,
        supportsStreaming = false
    ),
    OLLAMA(
        id = "OLLAMA",
        displayName = "Local Ollama / vLLM",
        defaultModel = "qwen2.5vl:7b",
        defaultEndpoint = "http://127.0.0.1:11434/v1/chat/completions",
        supportsServerSideConversationId = false,
        supportsStreaming = false,
        isLocalModel = true
    ),
    SPIKE(
        id = "SPIKE",
        displayName = "SPIKE Personal LLM (Brain)",
        defaultModel = "spike-local",
        defaultEndpoint = "http://127.0.0.1:8000/v1/chat/completions",
        supportsServerSideConversationId = false,
        supportsStreaming = true,
        isLocalModel = true
    ),
    CUSTOM(
        id = "CUSTOM",
        displayName = "Custom OpenAI-Compatible Gateway",
        defaultModel = "gpt-4o-mini",
        defaultEndpoint = "https://openrouter.ai/api/v1/chat/completions",
        supportsServerSideConversationId = false,
        supportsStreaming = false
    );

    val supportsVision: Boolean
        get() = when (this) {
            OPENAI, GEMINI, ANTHROPIC, OLLAMA, CUSTOM -> true
            SPIKE -> false // Text + structured Accessibility tree + OCR reasoning by default
        }

    val supportsStructuredTools: Boolean get() = true

    companion object {
        fun fromId(id: String): BridgeProviderType =
            entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: OPENAI
    }
}

data class ProviderHealthStatus(
    val providerType: BridgeProviderType,
    val healthy: Boolean,
    val latencyMs: Long = 0L,
    val httpStatusCode: Int = 0,
    val message: String
)

/**
 * Explicit distinction between the three conversation/state domains required by ORION:
 * 1) ChatGPT consumer Android app history (private to OpenAI's consumer app — explicit user handoff only)
 * 2) Provider API server-side conversation state (e.g., OpenAI Responses API previous_response_id)
 * 3) ORION temporary operational automation state (never a local chatbot transcript)
 */
enum class ConversationOwnershipMode(val label: String, val transparencyNote: String) {
    PROVIDER_API_MANAGED(
        label = "Provider API Conversation",
        transparencyNote = "Conversation state is owned by the selected AI provider's API (e.g., OpenAI Responses previous_response_id). This is distinct from the consumer ChatGPT Android app's private history, and ORION never duplicates transcripts locally."
    ),
    CHATGPT_APP_HANDOFF(
        label = "ChatGPT App Handoff",
        transparencyNote = "Explicit user-controlled handoff to your installed ChatGPT Android app. ORION prepares sanitized screen observations for you to continue in your existing ChatGPT app thread without accessing private app storage."
    )
}

enum class ObservationCaptureMode(val code: String, val label: String, val description: String) {
    ON_DEMAND(
        code = "ON_DEMAND",
        label = "On-Demand",
        description = "Capture screen only when you tap Observe or send a snapshot."
    ),
    AFTER_ACTION(
        code = "AFTER_ACTION",
        label = "After Action",
        description = "Capture before and after each important automation action (Recommended)."
    ),
    EVENT_TRIGGERED(
        code = "EVENT_TRIGGERED",
        label = "Event-Triggered",
        description = "Capture automatically when Accessibility detects a window or UI change during a session."
    ),
    PERIODIC_ACTIVE(
        code = "PERIODIC_ACTIVE",
        label = "Periodic (Active Only)",
        description = "Periodic capture every 4s ONLY while an automation session is actively running."
    );

    companion object {
        fun fromCode(code: String): ObservationCaptureMode =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: AFTER_ACTION
    }
}

enum class ScreenshotRetentionPolicy(val code: String, val label: String, val ttlMs: Long) {
    IMMEDIATE_AFTER_TRANSMIT("IMMEDIATE", "Delete Immediately After Send", 0L),
    FIVE_MINUTES("FIVE_MINUTES", "Auto-Purge After 5 Minutes", 5 * 60_000L),
    SESSION_END("SESSION_END", "Delete When Session Ends", -1L);

    companion object {
        fun fromCode(code: String): ScreenshotRetentionPolicy =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: IMMEDIATE_AFTER_TRANSMIT
    }
}

enum class BridgeConnectionStatus(val label: String) {
    DISCONNECTED("Not Configured"),
    READY("Bridge Ready"),
    STREAMING("Streaming AI Turn"),
    RATE_LIMITED("Rate Limited"),
    AUTH_ERROR("Auth Error"),
    HANDOFF_MODE("ChatGPT App Handoff")
}

data class BridgeProviderConfig(
    val providerType: BridgeProviderType,
    val modelId: String,
    val endpointUrl: String,
    val apiKey: String?,
    val ownershipMode: ConversationOwnershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
    val enableStreaming: Boolean = true,
    val contextTokenLimit: Int = 4096,
    val allowExternalScreenTransmission: Boolean = true
)

/**
 * Structured Android action returned by the external AI provider.
 * ORION executes structured validated actions rather than arbitrary executable code.
 */
data class StructuredAiAction(
    val action: String, // tap, long_press, swipe, scroll_down, scroll_up, type_text, select_text, copy_paste, open_app, open_url, back, home, observe, ask_user, complete, unsupported
    val target: String = "",
    val targetResourceId: String = "",
    val textPayload: String = "",
    val urlOrPackage: String = "",
    val reason: String = "",
    val requiresConfirmation: Boolean = false,
    val expectedChange: String = "",
    val fallbackX: Float? = null,
    val fallbackY: Float? = null,
    val unsupportedReason: String = ""
) {
    fun toPlannedMissionStep(stepOrder: Int): PlannedMissionStep {
        val mappedType = when (action.lowercase().trim()) {
            "tap", "click", "click_node" -> ComputerUseActionType.CLICK_NODE
            "long_press", "long_click" -> ComputerUseActionType.LONG_PRESS
            "swipe" -> ComputerUseActionType.SWIPE
            "scroll_down", "scroll" -> ComputerUseActionType.SCROLL_DOWN
            "scroll_up" -> ComputerUseActionType.SCROLL_UP
            "type_text", "input_text", "type" -> ComputerUseActionType.INPUT_TEXT
            "select_text" -> ComputerUseActionType.SELECT_TEXT
            "copy_paste", "copy_and_paste", "paste" -> ComputerUseActionType.COPY_AND_PROMPT_PASTE
            "open_app", "launch_app" -> ComputerUseActionType.LAUNCH_APP
            "open_url", "launch_url", "open_link" -> ComputerUseActionType.LAUNCH_URL
            "back", "navigate_back" -> ComputerUseActionType.NAVIGATE_BACK
            "home", "navigate_home" -> ComputerUseActionType.NAVIGATE_HOME
            "observe", "screenshot", "wait_and_observe" -> ComputerUseActionType.WAIT_AND_OBSERVE
            "ask_user", "request_user_intervention" -> ComputerUseActionType.REQUEST_USER_INTERVENTION
            "unsupported" -> ComputerUseActionType.UNSUPPORTED
            else -> ComputerUseActionType.UNSUPPORTED
        }
        val risk = when {
            mappedType == ComputerUseActionType.REQUEST_USER_INTERVENTION -> ActionRiskLevel.HUMAN_ONLY
            requiresConfirmation -> ActionRiskLevel.APPROVAL_REQUIRED
            else -> ActionRiskLevel.SAFE_AUTO
        }
        return PlannedMissionStep(
            stepOrder = stepOrder,
            title = "${action.uppercase()}: ${target.ifBlank { urlOrPackage.ifBlank { reason.take(40) } }}",
            rationale = reason,
            actionType = mappedType,
            targetLabel = target,
            targetResourceId = targetResourceId,
            textPayload = textPayload,
            urlOrPackage = urlOrPackage,
            fallbackX = fallbackX,
            fallbackY = fallbackY,
            expectedPostCondition = expectedChange,
            riskLevel = risk,
            approvalReason = if (requiresConfirmation) reason else "",
            unsupportedDetail = unsupportedReason
        )
    }
}

/**
 * Operational payload transmitted from ORION to the selected AI provider on a single bridge turn.
 * Contains zero password fields or OAuth tokens.
 */
data class BridgeObservationTurn(
    val objective: String,
    val activePackage: String,
    val activeAppName: String,
    val detectedEnvironment: String,
    val uiNodesSummary: List<String>,
    val ocrText: String,
    val screenshotBase64Jpeg: String? = null,
    val previousActionSummary: String = "",
    val previousVerificationEvidence: String = "",
    val detectedErrorSummary: String? = null,
    val completedStepsSummary: List<String> = emptyList(),
    val providerConversationId: String? = null,
    val lastProviderResponseId: String? = null,
    val turnIndex: Int = 1
)

data class BridgeProviderResponse(
    val ok: Boolean,
    val providerId: String,
    val modelId: String,
    val screenInterpretation: String,
    val structuredAction: StructuredAiAction?,
    val returnedConversationId: String? = null,
    val returnedResponseId: String? = null,
    val httpStatusCode: Int = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val retryAfterSeconds: Int? = null,
    val supportsServerSideState: Boolean = false,
    val usedStreaming: Boolean = false
)

/**
 * Replaceable provider adapter interface (provider-core).
 * New multimodal AI providers implement this without changing Android automation engines.
 */
interface AiProviderAdapter {
    val providerType: BridgeProviderType

    suspend fun sendObservationTurn(
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig,
        onStreamDelta: ((String) -> Unit)? = null
    ): BridgeProviderResponse

    suspend fun checkHealth(config: BridgeProviderConfig): ProviderHealthStatus {
        val requiresKey = !providerType.isLocalModel
        if (requiresKey && config.apiKey.isNullOrBlank()) {
            return ProviderHealthStatus(
                providerType = providerType,
                healthy = false,
                message = "API key missing for ${providerType.displayName}. Store a key in encrypted Keystore vault."
            )
        }
        val endpoint = config.endpointUrl.trim()
        if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
            return ProviderHealthStatus(
                providerType = providerType,
                healthy = false,
                message = "Invalid endpoint URL for ${providerType.displayName}."
            )
        }
        return ProviderHealthStatus(
            providerType = providerType,
            healthy = true,
            message = "${providerType.displayName} configured (${config.modelId})."
        )
    }

    fun cancelActiveRequest() {}
}

/**
 * Operational-only Bridge Session State.
 * NEVER stores a local chatbot transcript — retains only provider IDs, active operational status,
 * and the latest transient interpretation for live telemetry display.
 */
data class ProviderBridgeSessionState(
    val providerType: BridgeProviderType = BridgeProviderType.OPENAI,
    val modelId: String = BridgeProviderType.OPENAI.defaultModel,
    val ownershipMode: ConversationOwnershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
    val connectionStatus: BridgeConnectionStatus = BridgeConnectionStatus.DISCONNECTED,
    val providerConversationId: String = "",
    val lastProviderResponseId: String = "",
    val activeAutomationSessionId: String = "",
    val turnCount: Int = 0,
    val lastScreenInterpretation: String = "Configure an AI provider key in Settings or switch to ChatGPT App Handoff to observe and control your Android screen.",
    val lastStreamingPreview: String = "",
    val lastStructuredActionJson: String = "",
    val lastErrorNotice: String? = null,
    val lastUpdatedMs: Long = 0L
)
