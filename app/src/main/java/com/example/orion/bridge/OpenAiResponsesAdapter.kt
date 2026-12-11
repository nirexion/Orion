package com.example.orion.bridge

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * OpenAI Provider Adapter (openai-adapter) — Primary ORION Integration Target.
 *
 * Uses OpenAI's official Responses API (/v1/responses) with:
 * - Server-side conversation continuity via `previous_response_id` (and optional `conversation` ID)
 *   so conversation history lives on OpenAI's servers, NEVER duplicated in ORION's local database.
 * - Multimodal `input_image` (data:image/jpeg;base64,...) for real authorized Android screenshots.
 * - Official function tool calling (`execute_android_action`) + structured JSON action output.
 * - Real Server-Sent Events (SSE) streaming support (`stream: true`).
 * - Accurate HTTP 401/403/429 rate-limit and Retry-After handling without ever fabricating replies.
 * - Pure Moshi JSON serialization/parsing (zero Android org.json stub issues; identical on JVM & Android).
 */
class OpenAiResponsesAdapter(
    private val httpClient: OkHttpClient = defaultHttpClient()
) : AiProviderAdapter {

    override val providerType: BridgeProviderType = BridgeProviderType.OPENAI

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun sendObservationTurn(
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig,
        onStreamDelta: ((String) -> Unit)?
    ): BridgeProviderResponse = withContext(Dispatchers.IO) {
        val apiKey = config.apiKey?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            return@withContext BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "OpenAI API key is not configured.",
                structuredAction = null,
                errorCode = "AUTH_REQUIRED",
                errorMessage = "Add your OpenAI API key in Settings -> Encrypted Keystore Vault, or use explicit ChatGPT App Handoff mode.",
                supportsServerSideState = true
            )
        }

        val endpoint = config.endpointUrl.trim().ifBlank { providerType.defaultEndpoint }
        val isResponsesApi = endpoint.contains("/responses")
        val useStreaming = isResponsesApi && config.enableStreaming && onStreamDelta != null

        val requestJson = if (isResponsesApi) {
            buildResponsesApiPayloadJson(turn, config, stream = useStreaming)
        } else {
            buildChatCompletionsFallbackPayloadJson(turn, config)
        }

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .apply {
                if (useStreaming) addHeader("Accept", "text/event-stream")
            }
            .post(requestJson.toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val statusCode = response.code
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty().take(500)
                    val retryAfter = response.header("Retry-After")?.toIntOrNull()
                    val codeLabel = when (statusCode) {
                        401 -> "INVALID_API_KEY"
                        403 -> "ACCESS_DENIED"
                        429 -> "RATE_LIMITED"
                        in 500..599 -> "PROVIDER_SERVER_ERROR"
                        else -> "HTTP_$statusCode"
                    }
                    val detail = extractOpenAiErrorMessage(errorBody) ?: "HTTP $statusCode from OpenAI API."
                    return@withContext BridgeProviderResponse(
                        ok = false,
                        providerId = providerType.id,
                        modelId = config.modelId,
                        screenInterpretation = "OpenAI request failed ($codeLabel).",
                        structuredAction = null,
                        returnedConversationId = turn.providerConversationId,
                        returnedResponseId = turn.lastProviderResponseId,
                        httpStatusCode = statusCode,
                        errorCode = codeLabel,
                        errorMessage = detail,
                        retryAfterSeconds = retryAfter,
                        supportsServerSideState = isResponsesApi
                    )
                }

                if (useStreaming) {
                    val stream = response.body?.byteStream()
                        ?: return@withContext BridgeProviderResponse(
                            ok = false,
                            providerId = providerType.id,
                            modelId = config.modelId,
                            screenInterpretation = "Empty OpenAI streaming response.",
                            structuredAction = null,
                            httpStatusCode = statusCode,
                            errorCode = "EMPTY_STREAM",
                            errorMessage = "OpenAI returned an empty SSE stream.",
                            supportsServerSideState = true
                        )
                    parseResponsesSseStream(stream, turn, config, onStreamDelta)
                } else {
                    val bodyString = response.body?.string().orEmpty()
                    if (isResponsesApi) {
                        parseResponsesApiJson(bodyString, turn, config)
                    } else {
                        parseChatCompletionsJson(bodyString, turn, config)
                    }
                }
            }
        } catch (e: Exception) {
            BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Network error communicating with OpenAI.",
                structuredAction = null,
                returnedConversationId = turn.providerConversationId,
                returnedResponseId = turn.lastProviderResponseId,
                errorCode = "NETWORK_ERROR",
                errorMessage = e.localizedMessage ?: "Failed to connect to OpenAI endpoint.",
                supportsServerSideState = isResponsesApi
            )
        }
    }

    private fun parseResponsesSseStream(
        inputStream: java.io.InputStream,
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig,
        onStreamDelta: ((String) -> Unit)?
    ): BridgeProviderResponse {
        val textBuffer = StringBuilder()
        val toolArgsBuffer = StringBuilder()
        var completedResponseMap: Map<String, Any?>? = null
        var responseId: String? = turn.lastProviderResponseId

        BufferedReader(InputStreamReader(inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line?.trim().orEmpty()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]" || data.isEmpty()) continue

                val eventObj = parseJsonObject(data) ?: continue
                when (eventObj.str("type")) {
                    "response.created" -> {
                        val id = eventObj.obj("response")?.str("id").orEmpty()
                        if (id.isNotBlank()) responseId = id
                    }
                    "response.output_text.delta" -> {
                        val delta = eventObj.str("delta")
                        if (delta.isNotEmpty()) {
                            textBuffer.append(delta)
                            onStreamDelta?.invoke(delta)
                        }
                    }
                    "response.function_call_arguments.delta" -> {
                        val delta = eventObj.str("delta")
                        if (delta.isNotEmpty()) {
                            toolArgsBuffer.append(delta)
                            onStreamDelta?.invoke(delta)
                        }
                    }
                    "response.completed" -> {
                        completedResponseMap = eventObj.obj("response")
                    }
                }
            }
        }

        if (completedResponseMap != null) {
            return parseResponsesApiMap(completedResponseMap!!, turn, config).copy(usedStreaming = true)
        }

        val combined = if (toolArgsBuffer.isNotEmpty()) toolArgsBuffer.toString() else textBuffer.toString()
        val parsed = StructuredActionParser.parseInterpretationAndAction(combined)
        val preservedConvId = turn.providerConversationId?.ifBlank { null } ?: responseId
        return BridgeProviderResponse(
            ok = parsed.second != null || parsed.first.isNotBlank(),
            providerId = providerType.id,
            modelId = config.modelId,
            screenInterpretation = parsed.first.ifBlank { "Streamed response from OpenAI." },
            structuredAction = parsed.second,
            returnedConversationId = preservedConvId,
            returnedResponseId = responseId,
            httpStatusCode = 200,
            supportsServerSideState = true,
            usedStreaming = true
        )
    }

    companion object {
        private val moshi: Moshi = Moshi.Builder().build()
        private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()

        internal fun parseJsonObject(raw: String): Map<String, Any?>? =
            runCatching { mapAdapter.fromJson(raw) }.getOrNull()

        internal fun toJsonString(map: Map<String, Any?>): String =
            mapAdapter.toJson(map)

        @Suppress("UNCHECKED_CAST")
        internal fun Map<String, Any?>.obj(key: String): Map<String, Any?>? =
            this[key] as? Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        internal fun Map<String, Any?>.arr(key: String): List<Any?>? =
            this[key] as? List<Any?>

        internal fun Map<String, Any?>.str(key: String): String =
            (this[key] as? String).orEmpty()

        internal fun Map<String, Any?>.bool(key: String, default: Boolean = false): Boolean =
            when (val v = this[key]) {
                is Boolean -> v
                is String -> v.equals("true", ignoreCase = true)
                else -> default
            }

        internal fun Map<String, Any?>.num(key: String): Double? =
            (this[key] as? Number)?.toDouble()

        const val SYSTEM_BRIDGE_INSTRUCTIONS = """You are the AI brain connected to an Android device through the ORION bridge.
ORION is your eyes and hands. You observe sanitized Android UI trees, OCR text, and authorized screenshots (never passwords or OAuth tokens).
Always call the `execute_android_action` tool OR return a single strict JSON object with:
{
  "screen_interpretation": "concise factual description of the active app, Colab state, errors, or progress",
  "action": "tap|long_press|swipe|scroll_down|scroll_up|type_text|select_text|copy_paste|open_app|open_url|back|home|observe|ask_user|complete|unsupported",
  "target": "visible label or control name",
  "target_resource_id": "optional Android viewIdResourceName",
  "text_payload": "optional text or Python code for a Colab cell",
  "url_or_package": "optional https URL or Android package name",
  "reason": "why this action advances the user's goal",
  "requires_confirmation": false,
  "expected_change": "text or UI change ORION should verify on the next screen",
  "unsupported_reason": "populate ONLY if action is 'unsupported'"
}
Safety rules:
- Never guess or tap randomly if the target element is not clearly identifiable; return action="ask_user".
- Set requires_confirmation=true for Google account auth, Drive mount, deleting/overwriting files, committing/publishing code, runtime reset, or financial actions.
- Never overwrite original SPIKE model weights or checkpoints.
- If an operation cannot be performed via visible Android UI automation, return action="unsupported" with an honest unsupported_reason."""

        fun buildResponsesApiPayload(
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig,
            stream: Boolean
        ): Map<String, Any> {
            val contentParts = mutableListOf<Map<String, Any>>(
                mapOf(
                    "type" to "input_text",
                    "text" to formatObservationPrompt(turn)
                )
            )
            if (!turn.screenshotBase64Jpeg.isNullOrBlank()) {
                contentParts.add(
                    mapOf(
                        "type" to "input_image",
                        "image_url" to "data:image/jpeg;base64,${turn.screenshotBase64Jpeg}"
                    )
                )
            }

            val payload = linkedMapOf<String, Any>(
                "model" to config.modelId.ifBlank { BridgeProviderType.OPENAI.defaultModel },
                "instructions" to SYSTEM_BRIDGE_INSTRUCTIONS,
                "input" to listOf(
                    mapOf(
                        "role" to "user",
                        "content" to contentParts
                    )
                ),
                "store" to true,
                "stream" to stream,
                "tools" to listOf(buildExecuteActionToolSchema())
            )
            if (!turn.lastProviderResponseId.isNullOrBlank()) {
                payload["previous_response_id"] = turn.lastProviderResponseId
            }
            return payload
        }

        fun buildResponsesApiPayloadJson(
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig,
            stream: Boolean
        ): String = toJsonString(buildResponsesApiPayload(turn, config, stream))

        fun buildChatCompletionsFallbackPayload(
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig
        ): Map<String, Any> {
            val userContent = mutableListOf<Map<String, Any>>(
                mapOf("type" to "text", "text" to formatObservationPrompt(turn))
            )
            if (!turn.screenshotBase64Jpeg.isNullOrBlank()) {
                userContent.add(
                    mapOf(
                        "type" to "image_url",
                        "image_url" to mapOf("url" to "data:image/jpeg;base64,${turn.screenshotBase64Jpeg}")
                    )
                )
            }
            return linkedMapOf(
                "model" to config.modelId.ifBlank { "gpt-4o" },
                "temperature" to 0.1,
                "messages" to listOf(
                    mapOf("role" to "system", "content" to SYSTEM_BRIDGE_INSTRUCTIONS),
                    mapOf("role" to "user", "content" to userContent)
                )
            )
        }

        fun buildChatCompletionsFallbackPayloadJson(
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig
        ): String = toJsonString(buildChatCompletionsFallbackPayload(turn, config))

        fun parseResponsesApiJson(
            rawBody: String,
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig
        ): BridgeProviderResponse {
            val root = parseJsonObject(rawBody) ?: return BridgeProviderResponse(
                ok = false,
                providerId = BridgeProviderType.OPENAI.id,
                modelId = config.modelId,
                screenInterpretation = "Failed to parse OpenAI Responses payload.",
                structuredAction = null,
                returnedConversationId = turn.providerConversationId,
                returnedResponseId = turn.lastProviderResponseId,
                errorCode = "PARSE_ERROR",
                errorMessage = "Malformed JSON from OpenAI Responses API.",
                supportsServerSideState = true
            )
            return parseResponsesApiMap(root, turn, config)
        }

        @Suppress("UNCHECKED_CAST")
        private fun parseResponsesApiMap(
            root: Map<String, Any?>,
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig
        ): BridgeProviderResponse {
            val responseId = root.str("id").ifBlank { turn.lastProviderResponseId }
            val conversationId = root.obj("conversation")?.str("id")?.ifBlank { null }
                ?: turn.providerConversationId?.ifBlank { null }
                ?: responseId

            val outputArr = root.arr("output").orEmpty()
            var functionCallArgs: String? = null
            val collectedText = StringBuilder()

            for (rawItem in outputArr) {
                val item = rawItem as? Map<String, Any?> ?: continue
                when (item.str("type")) {
                    "function_call" -> {
                        val args = item.str("arguments")
                        if (args.isNotBlank()) functionCallArgs = args
                    }
                    "message" -> {
                        for (rawContent in item.arr("content").orEmpty()) {
                            val c = rawContent as? Map<String, Any?> ?: continue
                            val t = c.str("text")
                            if (t.isNotBlank()) collectedText.appendLine(t)
                        }
                    }
                }
            }
            if (collectedText.isEmpty()) {
                val topText = root.str("output_text")
                if (topText.isNotBlank()) collectedText.append(topText)
            }

            val payloadToParse = functionCallArgs ?: collectedText.toString()
            val (interpretation, action) = StructuredActionParser.parseInterpretationAndAction(payloadToParse)

            return BridgeProviderResponse(
                ok = true,
                providerId = BridgeProviderType.OPENAI.id,
                modelId = root.str("model").ifBlank { config.modelId },
                screenInterpretation = interpretation.ifBlank {
                    collectedText.toString().trim().take(500).ifBlank { "OpenAI Responses turn completed." }
                },
                structuredAction = action,
                returnedConversationId = conversationId,
                returnedResponseId = responseId,
                httpStatusCode = 200,
                supportsServerSideState = true
            )
        }

        @Suppress("UNCHECKED_CAST")
        fun parseChatCompletionsJson(
            rawBody: String,
            turn: BridgeObservationTurn,
            config: BridgeProviderConfig
        ): BridgeProviderResponse {
            val root = parseJsonObject(rawBody) ?: return BridgeProviderResponse(
                ok = false,
                providerId = config.providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Failed to parse provider response JSON.",
                structuredAction = null,
                errorCode = "PARSE_ERROR",
                errorMessage = "Malformed JSON from compatible provider."
            )
            val completionId = root.str("id").ifBlank { turn.lastProviderResponseId }
            val firstChoice = root.arr("choices")?.firstOrNull() as? Map<String, Any?>
            val message = firstChoice?.obj("message")
            val firstToolCall = message?.arr("tool_calls")?.firstOrNull() as? Map<String, Any?>
            val toolArgs = firstToolCall?.obj("function")?.str("arguments")
            val content = toolArgs?.ifBlank { null } ?: message?.str("content").orEmpty()
            val (interpretation, action) = StructuredActionParser.parseInterpretationAndAction(content)

            return BridgeProviderResponse(
                ok = true,
                providerId = config.providerType.id,
                modelId = root.str("model").ifBlank { config.modelId },
                screenInterpretation = interpretation.ifBlank { content.trim().take(500) },
                structuredAction = action,
                returnedConversationId = turn.providerConversationId?.ifBlank { null } ?: completionId,
                returnedResponseId = completionId,
                httpStatusCode = 200,
                supportsServerSideState = false
            )
        }

        private fun buildExecuteActionToolSchema(): Map<String, Any> = mapOf(
            "type" to "function",
            "name" to "execute_android_action",
            "description" to "Return a single verified Android UI action and screen interpretation for ORION to validate and execute.",
            "parameters" to mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "screen_interpretation" to mapOf("type" to "string"),
                    "action" to mapOf(
                        "type" to "string",
                        "enum" to listOf(
                            "tap", "long_press", "swipe", "scroll_down", "scroll_up",
                            "type_text", "select_text", "copy_paste", "open_app",
                            "open_url", "back", "home", "observe", "ask_user",
                            "complete", "unsupported"
                        )
                    ),
                    "target" to mapOf("type" to "string"),
                    "target_resource_id" to mapOf("type" to "string"),
                    "text_payload" to mapOf("type" to "string"),
                    "url_or_package" to mapOf("type" to "string"),
                    "reason" to mapOf("type" to "string"),
                    "requires_confirmation" to mapOf("type" to "boolean"),
                    "expected_change" to mapOf("type" to "string"),
                    "unsupported_reason" to mapOf("type" to "string")
                ),
                "required" to listOf("screen_interpretation", "action", "reason", "requires_confirmation")
            )
        )

        fun formatObservationPrompt(turn: BridgeObservationTurn): String = buildString {
            appendLine("[ORION BRIDGE OBSERVATION • TURN ${turn.turnIndex}]")
            appendLine("Objective: ${turn.objective}")
            appendLine("Active Android App: ${turn.activeAppName} (${turn.activePackage})")
            appendLine("Detected Environment: ${turn.detectedEnvironment}")
            if (turn.completedStepsSummary.isNotEmpty()) {
                appendLine("Completed Verified Steps: ${turn.completedStepsSummary.joinToString(" -> ")}")
            }
            if (turn.previousActionSummary.isNotBlank()) {
                appendLine("Previous Action: ${turn.previousActionSummary}")
            }
            if (turn.previousVerificationEvidence.isNotBlank()) {
                appendLine("Previous Verification Result: ${turn.previousVerificationEvidence}")
            }
            if (!turn.detectedErrorSummary.isNullOrBlank()) {
                appendLine("DETECTED ERROR ON SCREEN: ${turn.detectedErrorSummary}")
            }
            appendLine("Visible Accessible Controls (password fields redacted):")
            if (turn.uiNodesSummary.isEmpty()) {
                appendLine("  (No Accessibility UI nodes reported)")
            } else {
                turn.uiNodesSummary.take(28).forEach { appendLine("  - $it") }
            }
            if (turn.ocrText.isNotBlank()) {
                appendLine("OCR Text Excerpt:")
                appendLine(turn.ocrText.take(1600))
            }
            appendLine("Respond via execute_android_action tool or strict JSON.")
        }

        private fun extractOpenAiErrorMessage(body: String): String? {
            return parseJsonObject(body)?.obj("error")?.str("message")?.ifBlank { null }
        }
    }
}

object StructuredActionParser {
    fun parseInterpretationAndAction(rawText: String): Pair<String, StructuredAiAction?> {
        val start = rawText.indexOf('{')
        val end = rawText.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return rawText.trim().take(500) to null
        }
        val obj = OpenAiResponsesAdapter.parseJsonObject(rawText.substring(start, end + 1))
            ?: return rawText.trim().take(500) to null

        val interpretation = with(OpenAiResponsesAdapter) {
            obj.str("screen_interpretation")
                .ifBlank { obj.str("reasoning") }
                .ifBlank { obj.str("summary") }
        }
        val actionName = with(OpenAiResponsesAdapter) {
            obj.str("action")
                .ifBlank { obj.str("actionType") }
                .trim()
        }
        if (actionName.isBlank()) {
            return interpretation to null
        }
        val action = with(OpenAiResponsesAdapter) {
            StructuredAiAction(
                action = actionName,
                target = obj.str("target").ifBlank { obj.str("targetLabel") },
                targetResourceId = obj.str("target_resource_id"),
                textPayload = obj.str("text_payload").ifBlank { obj.str("textPayload") },
                urlOrPackage = obj.str("url_or_package").ifBlank { obj.str("urlOrPackage") },
                reason = obj.str("reason").ifBlank { obj.str("rationale") },
                requiresConfirmation = obj.bool("requires_confirmation", obj.bool("requiresApproval", false)),
                expectedChange = obj.str("expected_change").ifBlank { obj.str("expectedPostCondition") },
                fallbackX = obj.num("x")?.toFloat(),
                fallbackY = obj.num("y")?.toFloat(),
                unsupportedReason = obj.str("unsupported_reason")
            )
        }
        return interpretation to action
    }
}
