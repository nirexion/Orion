package com.example.orion.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Google Gemini Multimodal Adapter (gemini-adapter).
 * Supports text + base64 JPEG screen observations + structured JSON action responses.
 */
class GeminiMultimodalAdapter(
    private val httpClient: OkHttpClient = defaultClient()
) : AiProviderAdapter {

    override val providerType: BridgeProviderType = BridgeProviderType.GEMINI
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
                screenInterpretation = "Google Gemini API key is not configured.",
                structuredAction = null,
                errorCode = "AUTH_REQUIRED",
                errorMessage = "Add your Google Gemini API key in Settings -> Encrypted Keystore Vault."
            )
        }

        val base = config.endpointUrl.trim().trimEnd('/')
        val url = if (base.contains(":generateContent")) {
            "$base?key=$apiKey"
        } else {
            val model = config.modelId.ifBlank { providerType.defaultModel }
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        }

        val parts = JSONArray().apply {
            put(JSONObject().put("text", OpenAiResponsesAdapter.formatObservationPrompt(turn)))
            if (!turn.screenshotBase64Jpeg.isNullOrBlank()) {
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", turn.screenshotBase64Jpeg)
                    )
                )
            }
        }

        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", OpenAiResponsesAdapter.SYSTEM_BRIDGE_INSTRUCTIONS))
                )
            )
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.1)
                    .put("responseMimeType", "application/json")
            )
        }

        val request = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val codeLabel = when (response.code) {
                        401, 403 -> "INVALID_API_KEY"
                        429 -> "RATE_LIMITED"
                        else -> "HTTP_${response.code}"
                    }
                    return@withContext BridgeProviderResponse(
                        ok = false,
                        providerId = providerType.id,
                        modelId = config.modelId,
                        screenInterpretation = "Gemini request failed ($codeLabel).",
                        structuredAction = null,
                        returnedConversationId = turn.providerConversationId,
                        httpStatusCode = response.code,
                        errorCode = codeLabel,
                        errorMessage = raw.take(320),
                        retryAfterSeconds = response.header("Retry-After")?.toIntOrNull()
                    )
                }

                val root = JSONObject(raw)
                val modelText = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                val (interp, action) = StructuredActionParser.parseInterpretationAndAction(modelText)
                val sessionId = turn.providerConversationId?.ifBlank { null }
                    ?: "gemini-session-${System.currentTimeMillis()}"

                BridgeProviderResponse(
                    ok = true,
                    providerId = providerType.id,
                    modelId = config.modelId,
                    screenInterpretation = interp.ifBlank { modelText.take(400) },
                    structuredAction = action,
                    returnedConversationId = sessionId,
                    returnedResponseId = root.optString("responseId").ifBlank { sessionId },
                    httpStatusCode = 200,
                    supportsServerSideState = false
                )
            }
        } catch (e: Exception) {
            BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Network error communicating with Gemini.",
                structuredAction = null,
                errorCode = "NETWORK_ERROR",
                errorMessage = e.localizedMessage
            )
        }
    }

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(55, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * Anthropic Claude Multimodal Adapter.
 */
class AnthropicMultimodalAdapter(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .build()
) : AiProviderAdapter {

    override val providerType: BridgeProviderType = BridgeProviderType.ANTHROPIC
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
                screenInterpretation = "Anthropic API key is not configured.",
                structuredAction = null,
                errorCode = "AUTH_REQUIRED",
                errorMessage = "Add your Anthropic API key in Settings -> Encrypted Keystore Vault."
            )
        }

        val contentBlocks = JSONArray().apply {
            if (!turn.screenshotBase64Jpeg.isNullOrBlank()) {
                put(
                    JSONObject()
                        .put("type", "image")
                        .put(
                            "source",
                            JSONObject()
                                .put("type", "base64")
                                .put("media_type", "image/jpeg")
                                .put("data", turn.screenshotBase64Jpeg)
                        )
                )
            }
            put(
                JSONObject()
                    .put("type", "text")
                    .put("text", OpenAiResponsesAdapter.formatObservationPrompt(turn))
            )
        }

        val body = JSONObject().apply {
            put("model", config.modelId.ifBlank { providerType.defaultModel })
            put("max_tokens", 1200)
            put("system", OpenAiResponsesAdapter.SYSTEM_BRIDGE_INSTRUCTIONS)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contentBlocks)))
        }

        val url = config.endpointUrl.ifBlank { providerType.defaultEndpoint }
        val request = Request.Builder()
            .url(url)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext BridgeProviderResponse(
                        ok = false,
                        providerId = providerType.id,
                        modelId = config.modelId,
                        screenInterpretation = "Anthropic request failed (HTTP ${response.code}).",
                        structuredAction = null,
                        httpStatusCode = response.code,
                        errorCode = if (response.code == 429) "RATE_LIMITED" else "HTTP_${response.code}",
                        errorMessage = raw.take(320),
                        retryAfterSeconds = response.header("Retry-After")?.toIntOrNull()
                    )
                }
                val root = JSONObject(raw)
                val msgId = root.optString("id").ifBlank { turn.lastProviderResponseId }
                val text = root.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
                val (interp, action) = StructuredActionParser.parseInterpretationAndAction(text)
                BridgeProviderResponse(
                    ok = true,
                    providerId = providerType.id,
                    modelId = config.modelId,
                    screenInterpretation = interp.ifBlank { text.take(400) },
                    structuredAction = action,
                    returnedConversationId = turn.providerConversationId?.ifBlank { null } ?: msgId,
                    returnedResponseId = msgId,
                    httpStatusCode = 200
                )
            }
        } catch (e: Exception) {
            BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Network error communicating with Anthropic.",
                structuredAction = null,
                errorCode = "NETWORK_ERROR",
                errorMessage = e.localizedMessage
            )
        }
    }
}

/**
 * Compatible Multimodal Adapter for Local Ollama / vLLM and Custom OpenAI-Compatible Gateways.
 */
class CompatibleMultimodalAdapter(
    override val providerType: BridgeProviderType,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) : AiProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun sendObservationTurn(
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig,
        onStreamDelta: ((String) -> Unit)?
    ): BridgeProviderResponse = withContext(Dispatchers.IO) {
        val endpoint = config.endpointUrl.trim().ifBlank { providerType.defaultEndpoint }
        if (!providerType.isLocalModel && config.apiKey.isNullOrBlank()) {
            return@withContext BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "${providerType.displayName} API key is not configured.",
                structuredAction = null,
                errorCode = "AUTH_REQUIRED",
                errorMessage = "Configure credentials in Settings or select a local Ollama/vLLM endpoint."
            )
        }

        val payloadJson = OpenAiResponsesAdapter.buildChatCompletionsFallbackPayloadJson(turn, config)
        val builder = Request.Builder()
            .url(endpoint)
            .post(payloadJson.toRequestBody(jsonMediaType))
        if (!config.apiKey.isNullOrBlank()) {
            builder.addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
        }

        try {
            httpClient.newCall(builder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext BridgeProviderResponse(
                        ok = false,
                        providerId = providerType.id,
                        modelId = config.modelId,
                        screenInterpretation = "${providerType.displayName} returned HTTP ${response.code}.",
                        structuredAction = null,
                        httpStatusCode = response.code,
                        errorCode = if (response.code == 429) "RATE_LIMITED" else "HTTP_${response.code}",
                        errorMessage = raw.take(320),
                        retryAfterSeconds = response.header("Retry-After")?.toIntOrNull()
                    )
                }
                OpenAiResponsesAdapter.parseChatCompletionsJson(raw, turn, config)
            }
        } catch (e: Exception) {
            BridgeProviderResponse(
                ok = false,
                providerId = providerType.id,
                modelId = config.modelId,
                screenInterpretation = "Unable to reach ${providerType.displayName} endpoint.",
                structuredAction = null,
                errorCode = "NETWORK_ERROR",
                errorMessage = e.localizedMessage
            )
        }
    }
}
