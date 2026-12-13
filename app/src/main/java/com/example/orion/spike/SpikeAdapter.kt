package com.example.orion.spike

import com.example.orion.bridge.AiProviderAdapter
import com.example.orion.bridge.BridgeObservationTurn
import com.example.orion.bridge.BridgeProviderConfig
import com.example.orion.bridge.BridgeProviderResponse
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ProviderHealthStatus
import com.example.orion.bridge.StructuredAiAction
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Configuration for connecting ORION to the user's independent SPIKE LLM runtime.
 * SPIKE acts as the Reasoning Brain while ORION acts as Android Eyes & Hands via MCP.
 *
 * Strict integrity rule:
 * - Never modifies or overwrites SPIKE model weights or checkpoints.
 * - Never pretends Gemini/OpenAI/Claude is SPIKE when the SPIKE endpoint is unreachable.
 */
data class SpikeConfig(
    val endpointUrl: String = DEFAULT_SPIKE_ENDPOINT,
    val modelId: String = DEFAULT_SPIKE_MODEL,
    val apiKey: String? = null,
    val contextTokenLimit: Int = 4096,
    val timeoutMs: Long = 30_000L,
    val maxRetries: Int = 2,
    val enableStreaming: Boolean = true,
    val preserveOriginalWeightsLock: Boolean = true
) {
    companion object {
        const val DEFAULT_SPIKE_ENDPOINT = "http://127.0.0.1:8000/v1/chat/completions"
        const val DEFAULT_SPIKE_MODEL = "spike-local"
    }
}

data class SpikeHealthResult(
    val reachable: Boolean,
    val endpoint: String,
    val latencyMs: Long,
    val httpStatusCode: Int,
    val detectedModels: List<String> = emptyList(),
    val message: String
)

data class SpikeReasoningPlan(
    val interpretation: String,
    val planSteps: List<String>,
    val nextAction: StructuredAiAction?,
    val rawContent: String,
    val usedStreaming: Boolean
)

/**
 * Clean adapter contract isolating SPIKE LLM inference from Android UI & automation internals.
 */
interface SpikeAdapter {
    suspend fun checkHealth(config: SpikeConfig): SpikeHealthResult

    suspend fun reasonNextStep(
        turn: BridgeObservationTurn,
        config: SpikeConfig,
        onStreamDelta: ((String) -> Unit)? = null
    ): BridgeProviderResponse

    fun cancelActiveRequest()
}

/**
 * Real HTTP SPIKE LLM Adapter supporting local or remote SPIKE inference servers
 * (OpenAI-compatible `/v1/chat/completions` or custom `/infer` JSON endpoints).
 */
class HttpSpikeAdapter(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) : SpikeAdapter {

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val activeCallRef = AtomicReference<Call?>(null)

    override fun cancelActiveRequest() {
        activeCallRef.getAndSet(null)?.cancel()
    }

    override suspend fun checkHealth(config: SpikeConfig): SpikeHealthResult = withContext(Dispatchers.IO) {
        val rawEndpoint = config.endpointUrl.trim()
        if (rawEndpoint.isBlank() || (!rawEndpoint.startsWith("http://") && !rawEndpoint.startsWith("https://"))) {
            return@withContext SpikeHealthResult(
                reachable = false,
                endpoint = rawEndpoint,
                latencyMs = 0L,
                httpStatusCode = 0,
                message = "Invalid SPIKE endpoint URL. Provide an http:// (local/LAN) or https:// inference URL."
            )
        }

        val client = baseClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        val probeUrls = buildHealthProbeUrls(rawEndpoint)
        var lastError = "SPIKE server did not respond."
        var lastCode = 0

        for (probeUrl in probeUrls) {
            val started = System.currentTimeMillis()
            val req = Request.Builder()
                .url(probeUrl)
                .apply {
                    val token = config.apiKey?.trim().orEmpty()
                    if (token.isNotEmpty()) addHeader("Authorization", "Bearer $token")
                }
                .get()
                .build()

            try {
                client.newCall(req).execute().use { resp ->
                    val elapsed = System.currentTimeMillis() - started
                    val body = resp.body?.string().orEmpty()
                    lastCode = resp.code
                    if (resp.isSuccessful) {
                        val models = extractModelsFromHealthPayload(body)
                        return@withContext SpikeHealthResult(
                            reachable = true,
                            endpoint = probeUrl,
                            latencyMs = elapsed,
                            httpStatusCode = resp.code,
                            detectedModels = models,
                            message = buildString {
                                append("SPIKE endpoint healthy (${resp.code} in ${elapsed}ms)")
                                if (models.isNotEmpty()) {
                                    append(" • models: ${models.take(3).joinToString(", ")}")
                                }
                            }
                        )
                    } else if (resp.code == 401 || resp.code == 403) {
                        return@withContext SpikeHealthResult(
                            reachable = false,
                            endpoint = probeUrl,
                            latencyMs = elapsed,
                            httpStatusCode = resp.code,
                            message = "SPIKE endpoint reached (${resp.code}) but rejected authentication token."
                        )
                    } else {
                        lastError = "HTTP ${resp.code} from $probeUrl"
                    }
                }
            } catch (e: IOException) {
                lastError = "${e.javaClass.simpleName}: ${e.localizedMessage ?: "Connection refused"}"
            }
        }

        SpikeHealthResult(
            reachable = false,
            endpoint = rawEndpoint,
            latencyMs = 0L,
            httpStatusCode = lastCode,
            message = "SPIKE unreachable at $rawEndpoint ($lastError). Start your SPIKE inference server or verify endpoint URL."
        )
    }

    override suspend fun reasonNextStep(
        turn: BridgeObservationTurn,
        config: SpikeConfig,
        onStreamDelta: ((String) -> Unit)?
    ): BridgeProviderResponse = withContext(Dispatchers.IO) {
        val endpoint = config.endpointUrl.trim()
        if (endpoint.isBlank() || (!endpoint.startsWith("http://") && !endpoint.startsWith("https://"))) {
            return@withContext BridgeProviderResponse(
                ok = false,
                providerId = BridgeProviderType.SPIKE.id,
                modelId = config.modelId,
                screenInterpretation = "SPIKE endpoint URL is not configured.",
                structuredAction = null,
                errorCode = "SPIKE_ENDPOINT_INVALID",
                errorMessage = "Configure a valid http:// or https:// SPIKE inference endpoint first."
            )
        }

        val timeoutSec = (config.timeoutMs / 1000L).coerceIn(5L, 120L)
        val client = baseClient.newBuilder()
            .connectTimeout(minOf(timeoutSec, 10L), TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        val promptContext = buildBoundedSpikePrompt(turn, config.contextTokenLimit)
        val requestMap = buildSpikeRequestBody(
            endpoint = endpoint,
            modelId = config.modelId.ifBlank { SpikeConfig.DEFAULT_SPIKE_MODEL },
            systemPrompt = SPIKE_SYSTEM_PROMPT,
            userPrompt = promptContext,
            stream = config.enableStreaming && onStreamDelta != null && !endpoint.endsWith("/infer", ignoreCase = true)
        )
        val requestJson = mapAdapter.toJson(requestMap)
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val retries = config.maxRetries.coerceIn(0, 3)

        var lastHttpCode = 0
        var lastErrorMsg = "Unable to reach SPIKE inference endpoint."

        for (attempt in 0..retries) {
            val req = Request.Builder()
                .url(endpoint)
                .apply {
                    val token = config.apiKey?.trim().orEmpty()
                    if (token.isNotEmpty()) addHeader("Authorization", "Bearer $token")
                    addHeader("Accept", "application/json, text/event-stream")
                }
                .post(requestJson.toRequestBody(mediaType))
                .build()

            val call = client.newCall(req)
            activeCallRef.set(call)

            try {
                call.execute().use { resp ->
                    lastHttpCode = resp.code
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty().take(300)
                        lastErrorMsg = "SPIKE returned HTTP ${resp.code}: ${errBody.ifBlank { resp.message }}"
                        if (resp.code == 401 || resp.code == 403) {
                            return@withContext BridgeProviderResponse(
                                ok = false,
                                providerId = BridgeProviderType.SPIKE.id,
                                modelId = config.modelId,
                                screenInterpretation = "SPIKE rejected credentials (HTTP ${resp.code}).",
                                structuredAction = null,
                                httpStatusCode = resp.code,
                                errorCode = "AUTH_REQUIRED",
                                errorMessage = lastErrorMsg
                            )
                        }
                        if (resp.code == 429 || resp.code >= 500) {
                            if (attempt < retries) {
                                delay(600L * (attempt + 1))
                                return@use
                            }
                        } else {
                            return@withContext BridgeProviderResponse(
                                ok = false,
                                providerId = BridgeProviderType.SPIKE.id,
                                modelId = config.modelId,
                                screenInterpretation = lastErrorMsg,
                                structuredAction = null,
                                httpStatusCode = resp.code,
                                errorCode = "SPIKE_HTTP_${resp.code}",
                                errorMessage = lastErrorMsg
                            )
                        }
                    } else {
                        val isSse = contentType.contains("text/event-stream")
                        val rawContent = if (isSse) {
                            readSseStream(resp.body?.byteStream(), onStreamDelta)
                        } else {
                            val bodyStr = resp.body?.string().orEmpty()
                            extractTextFromSpikeResponse(bodyStr).also { text ->
                                if (text.isNotBlank()) onStreamDelta?.invoke(text)
                            }
                        }

                        val parsed = parseSpikeReasoningOutput(rawContent)
                        return@withContext BridgeProviderResponse(
                            ok = true,
                            providerId = BridgeProviderType.SPIKE.id,
                            modelId = config.modelId,
                            screenInterpretation = parsed.interpretation.ifBlank {
                                rawContent.take(360).ifBlank { "SPIKE returned an empty response." }
                            },
                            structuredAction = parsed.nextAction,
                            httpStatusCode = resp.code,
                            usedStreaming = isSse
                        )
                    }
                }
            } catch (e: IOException) {
                lastErrorMsg = "SPIKE network error (${e.javaClass.simpleName}): ${e.localizedMessage ?: "unreachable"}"
                if (call.isCanceled()) {
                    return@withContext BridgeProviderResponse(
                        ok = false,
                        providerId = BridgeProviderType.SPIKE.id,
                        modelId = config.modelId,
                        screenInterpretation = "SPIKE request cancelled.",
                        structuredAction = null,
                        errorCode = "CANCELLED",
                        errorMessage = "SPIKE reasoning request was cancelled."
                    )
                }
                if (attempt < retries) {
                    delay(500L * (attempt + 1))
                }
            } finally {
                activeCallRef.compareAndSet(call, null)
            }
        }

        BridgeProviderResponse(
            ok = false,
            providerId = BridgeProviderType.SPIKE.id,
            modelId = config.modelId,
            screenInterpretation = "SPIKE reasoning engine is currently unreachable.",
            structuredAction = null,
            httpStatusCode = lastHttpCode,
            errorCode = "SPIKE_UNREACHABLE",
            errorMessage = lastErrorMsg
        )
    }

    private fun readSseStream(
        stream: java.io.InputStream?,
        onStreamDelta: ((String) -> Unit)?
    ): String {
        if (stream == null) return ""
        val full = StringBuilder()
        BufferedReader(InputStreamReader(stream)).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                val trimmed = line.trim()
                if (trimmed.startsWith("data:")) {
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val chunk = extractStreamDeltaText(data)
                    if (chunk.isNotEmpty()) {
                        full.append(chunk)
                        onStreamDelta?.invoke(chunk)
                    }
                }
                line = reader.readLine()
            }
        }
        return full.toString()
    }

    private fun extractStreamDeltaText(dataJson: String): String {
        val parsed = runCatching { mapAdapter.fromJson(dataJson) }.getOrNull() ?: return ""
        val choices = parsed["choices"] as? List<*>
        val first = choices?.firstOrNull() as? Map<*, *>
        val delta = first?.get("delta") as? Map<*, *>
        val content = delta?.get("content") as? String
        if (!content.isNullOrEmpty()) return content
        return (parsed["token"] as? String)
            ?: (parsed["text"] as? String)
            ?: ""
    }

    private fun extractTextFromSpikeResponse(bodyJson: String): String {
        val parsed = runCatching { mapAdapter.fromJson(bodyJson) }.getOrNull() ?: return bodyJson
        val choices = parsed["choices"] as? List<*>
        val first = choices?.firstOrNull() as? Map<*, *>
        val message = first?.get("message") as? Map<*, *>
        val msgContent = message?.get("content") as? String
        if (!msgContent.isNullOrBlank()) return msgContent
        val textChoice = first?.get("text") as? String
        if (!textChoice.isNullOrBlank()) return textChoice
        return (parsed["output"] as? String)
            ?: (parsed["response"] as? String)
            ?: (parsed["generated_text"] as? String)
            ?: bodyJson
    }

    companion object {
        private const val SPIKE_SYSTEM_PROMPT =
            "You are SPIKE, an independent reasoning LLM controlling Android strictly through ORION MCP tools. " +
                "Observe the current Android UI elements and OCR, form a concise plan, and return ONLY valid JSON: " +
                "{\"interpretation\":\"...\",\"plan_steps\":[\"step 1\",\"step 2\"]," +
                "\"action\":\"tap|long_press|type_text|swipe|scroll_down|scroll_up|back|home|open_app|open_url|observe|ask_user|complete|unsupported\"," +
                "\"target\":\"visible label or direction\",\"target_resource_id\":\"optional view id\"," +
                "\"text_payload\":\"optional text\",\"url_or_package\":\"optional app/url\"," +
                "\"reason\":\"why this step advances the goal\",\"expected_change\":\"what should appear next\"," +
                "\"requires_confirmation\":false}."

        fun buildHealthProbeUrls(endpointUrl: String): List<String> {
            val clean = endpointUrl.trim().trimEnd('/')
            val baseOrigin = runCatching {
                val scheme = clean.substringBefore("://")
                val hostPort = clean.substringAfter("://").substringBefore('/')
                "$scheme://$hostPort"
            }.getOrDefault(clean)
            return listOf(
                "$baseOrigin/health",
                "$baseOrigin/v1/models",
                clean
            ).distinct()
        }

        fun extractModelsFromHealthPayload(body: String): List<String> {
            if (body.isBlank()) return emptyList()
            val matches = Regex("\"id\"\\s*:\\s*\"([^\"]{1,80})\"").findAll(body)
                .map { it.groupValues[1] }
                .distinct()
                .toList()
            if (matches.isNotEmpty()) return matches
            val modelField = Regex("\"model\"\\s*:\\s*\"([^\"]{1,80})\"").find(body)?.groupValues?.get(1)
            return if (modelField != null) listOf(modelField) else emptyList()
        }

        fun buildBoundedSpikePrompt(turn: BridgeObservationTurn, contextTokenLimit: Int): String {
            // Conservative ~3.5 chars/token budget for user prompt portion
            val charBudget = (contextTokenLimit.coerceIn(512, 32768) * 3).coerceIn(1200, 24000)
            val full = buildString {
                appendLine("GOAL: ${turn.objective}")
                appendLine("TURN: ${turn.turnIndex}")
                appendLine("ACTIVE_APP: ${turn.activeAppName} (${turn.activePackage})")
                appendLine("ENVIRONMENT: ${turn.detectedEnvironment}")
                if (turn.previousActionSummary.isNotBlank()) {
                    appendLine("PREVIOUS_ACTION: ${turn.previousActionSummary}")
                }
                if (turn.previousVerificationEvidence.isNotBlank()) {
                    appendLine("VERIFICATION: ${turn.previousVerificationEvidence}")
                }
                if (!turn.detectedErrorSummary.isNullOrBlank()) {
                    appendLine("SCREEN_ERROR: ${turn.detectedErrorSummary}")
                }
                if (turn.completedStepsSummary.isNotEmpty()) {
                    appendLine("COMPLETED_STEPS: ${turn.completedStepsSummary.takeLast(8).joinToString(" -> ")}")
                }
                appendLine("INTERACTIVE_CONTROLS:")
                turn.uiNodesSummary.take(28).forEach { appendLine("- $it") }
                if (turn.ocrText.isNotBlank()) {
                    appendLine("VISIBLE_OCR:")
                    appendLine(turn.ocrText.take(charBudget / 2))
                }
            }
            return if (full.length <= charBudget) full else full.take(charBudget) + "\n[TRUNCATED_TO_CONTEXT_LIMIT]"
        }

        fun buildSpikeRequestBody(
            endpoint: String,
            modelId: String,
            systemPrompt: String,
            userPrompt: String,
            stream: Boolean
        ): Map<String, Any> {
            return if (endpoint.endsWith("/infer", ignoreCase = true)) {
                linkedMapOf(
                    "model" to modelId,
                    "system" to systemPrompt,
                    "prompt" to userPrompt,
                    "temperature" to 0.1,
                    "max_tokens" to 700
                )
            } else {
                linkedMapOf(
                    "model" to modelId,
                    "temperature" to 0.1,
                    "stream" to stream,
                    "messages" to listOf(
                        mapOf("role" to "system", "content" to systemPrompt),
                        mapOf("role" to "user", "content" to userPrompt)
                    )
                )
            }
        }

        fun parseSpikeReasoningOutput(rawText: String): SpikeReasoningPlan {
            val cleaned = rawText.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val startIdx = cleaned.indexOf('{')
            val endIdx = cleaned.lastIndexOf('}')
            val jsonCandidate = if (startIdx >= 0 && endIdx > startIdx) {
                cleaned.substring(startIdx, endIdx + 1)
            } else {
                ""
            }
            if (jsonCandidate.isEmpty()) {
                return SpikeReasoningPlan(
                    interpretation = cleaned.take(400),
                    planSteps = emptyList(),
                    nextAction = null,
                    rawContent = rawText,
                    usedStreaming = false
                )
            }

            val moshi = Moshi.Builder().build()
            val type = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            val parsed = runCatching { moshi.adapter<Map<String, Any?>>(type).fromJson(jsonCandidate) }.getOrNull()
                ?: return SpikeReasoningPlan(
                    interpretation = cleaned.take(400),
                    planSteps = emptyList(),
                    nextAction = null,
                    rawContent = rawText,
                    usedStreaming = false
                )

            val interpretation = (parsed["interpretation"] as? String)
                ?: (parsed["thought"] as? String)
                ?: (parsed["reason"] as? String)
                ?: ""
            val steps = (parsed["plan_steps"] as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val actionName = (parsed["action"] as? String)
                ?: (parsed["tool"] as? String)
                ?: ""

            val action = if (actionName.isNotBlank()) {
                StructuredAiAction(
                    action = actionName.trim(),
                    target = (parsed["target"] as? String).orEmpty().trim(),
                    targetResourceId = (parsed["target_resource_id"] as? String).orEmpty().trim(),
                    textPayload = (parsed["text_payload"] as? String).orEmpty(),
                    urlOrPackage = (parsed["url_or_package"] as? String).orEmpty().trim(),
                    reason = (parsed["reason"] as? String).orEmpty().trim(),
                    requiresConfirmation = (parsed["requires_confirmation"] as? Boolean) == true,
                    expectedChange = (parsed["expected_change"] as? String).orEmpty().trim(),
                    fallbackX = (parsed["x"] as? Number)?.toFloat(),
                    fallbackY = (parsed["y"] as? Number)?.toFloat(),
                    unsupportedReason = (parsed["unsupported_reason"] as? String).orEmpty().trim()
                )
            } else null

            return SpikeReasoningPlan(
                interpretation = interpretation,
                planSteps = steps,
                nextAction = action,
                rawContent = rawText,
                usedStreaming = false
            )
        }
    }
}

/**
 * Bridges `SpikeAdapter` directly into ORION's unified `AiProviderAdapter` multi-model architecture.
 */
class SpikeAiProviderBridgeAdapter(
    private val spikeAdapter: SpikeAdapter = HttpSpikeAdapter()
) : AiProviderAdapter {
    override val providerType: BridgeProviderType = BridgeProviderType.SPIKE

    override suspend fun sendObservationTurn(
        turn: BridgeObservationTurn,
        config: BridgeProviderConfig,
        onStreamDelta: ((String) -> Unit)?
    ): BridgeProviderResponse {
        val spikeConfig = SpikeConfig(
            endpointUrl = config.endpointUrl.ifBlank { SpikeConfig.DEFAULT_SPIKE_ENDPOINT },
            modelId = config.modelId.ifBlank { SpikeConfig.DEFAULT_SPIKE_MODEL },
            apiKey = config.apiKey,
            contextTokenLimit = config.contextTokenLimit,
            enableStreaming = config.enableStreaming
        )
        return spikeAdapter.reasonNextStep(turn, spikeConfig, onStreamDelta)
    }

    override suspend fun checkHealth(config: BridgeProviderConfig): ProviderHealthStatus {
        val spikeConfig = SpikeConfig(
            endpointUrl = config.endpointUrl.ifBlank { SpikeConfig.DEFAULT_SPIKE_ENDPOINT },
            modelId = config.modelId.ifBlank { SpikeConfig.DEFAULT_SPIKE_MODEL },
            apiKey = config.apiKey,
            contextTokenLimit = config.contextTokenLimit,
            enableStreaming = config.enableStreaming
        )
        val res = spikeAdapter.checkHealth(spikeConfig)
        return ProviderHealthStatus(
            providerType = BridgeProviderType.SPIKE,
            healthy = res.reachable,
            latencyMs = res.latencyMs,
            httpStatusCode = res.httpStatusCode,
            message = res.message
        )
    }

    override fun cancelActiveRequest() {
        spikeAdapter.cancelActiveRequest()
    }
}
