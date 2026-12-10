package com.example.model

import com.example.agent.IntentUnderstandingEngine
import com.example.data.local.CustomModelEndpointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class AiProviderType(
    val providerId: String,
    val displayName: String,
    val defaultProtocol: String,
    val defaultEndpointHint: String
) {
    GEMINI("GEMINI", "Google Gemini", "Firebase AI Logic / Backend Gateway", "firebase-ai-logic://gemini"),
    OPENAI("OPENAI", "OpenAI ChatGPT", "OpenAI Chat Completions + Tool Calling", "https://api.openai.com/v1/chat/completions"),
    ANTHROPIC("ANTHROPIC", "Anthropic Claude", "Anthropic Messages + Computer/Mobile Tools", "https://api.anthropic.com/v1/messages"),
    DEEPSEEK("DEEPSEEK", "DeepSeek", "OpenAI-Compatible REST", "https://your-gateway.example.com/v1/deepseek/chat/completions"),
    QWEN("QWEN", "Alibaba Qwen", "OpenAI-Compatible REST", "https://your-gateway.example.com/v1/qwen/chat/completions"),
    LLAMA("LLAMA", "Meta Llama", "OpenAI-Compatible REST", "https://your-gateway.example.com/v1/llama/chat/completions"),
    MISTRAL("MISTRAL", "Mistral AI", "OpenAI-Compatible REST", "https://your-gateway.example.com/v1/mistral/chat/completions"),
    HUGGINGFACE("HUGGINGFACE", "Hugging Face Inference", "HF TGI / OpenAI-Compatible", "https://api-inference.huggingface.co/v1/chat/completions"),
    OLLAMA("OLLAMA", "Ollama (Local / LAN)", "Ollama /api/chat & /v1/chat/completions", "http://127.0.0.1:11434/v1/chat/completions"),
    VLLM("VLLM", "vLLM Serving Engine", "vLLM OpenAI-Compatible Server", "http://127.0.0.1:8000/v1/chat/completions"),
    CUSTOM("CUSTOM", "Custom Trained LLM", "Custom OpenAI/JSON Gateway", "http://192.168.1.100:8080/v1/chat/completions")
}

data class ModelCapabilities(
    val textGeneration: Boolean = true,
    val streaming: Boolean = true,
    val vision: Boolean = false,
    val toolCalling: Boolean = false,
    val structuredOutput: Boolean = false,
    val localInference: Boolean = false
)

data class AiModelDescriptor(
    val modelId: String,
    val displayName: String,
    val provider: AiProviderType,
    val contextWindowTokens: Int,
    val parameterSummary: String,
    val description: String,
    val capabilities: ModelCapabilities,
    val endpointUrl: String,
    val isCustomConfigured: Boolean = false,
    val lastTestStatus: String = "READY",
    val lastLatencyMs: Long = -1L
)

data class ConnectionTestResult(
    val modelId: String,
    val success: Boolean,
    val statusCode: Int,
    val latencyMs: Long,
    val diagnosticMessage: String
)

data class GatewayResponse(
    val text: String,
    val modelId: String,
    val providerId: String,
    val latencyMs: Long,
    val isPlaceholderFallback: Boolean,
    val detectedMobileOsGoal: String? = null
)

class MultiModelGateway {

    private val intentAnalyzer = IntentUnderstandingEngine()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    val builtInCatalog: List<AiModelDescriptor> = listOf(
        AiModelDescriptor(
            modelId = "gemini-4-hydrogen",
            displayName = "Gemini 4 Hydrogen",
            provider = AiProviderType.GEMINI,
            contextWindowTokens = 1_048_576,
            parameterSummary = "Frontier Mobile Operator Flagship",
            description = "Full Android OS tool-calling, multimodal screen OCR reasoning, and fast Artemis task decomposition.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = true,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = "firebase-ai-logic://gemini-4-hydrogen"
        ),
        AiModelDescriptor(
            modelId = "gemini-3.5-flash-lite",
            displayName = "Gemini 3.5 Flash-Lite",
            provider = AiProviderType.GEMINI,
            contextWindowTokens = 1_048_576,
            parameterSummary = "Ultra-Low-Latency Flash Operator",
            description = "Optimized for sub-second reactive Flash profile mobile actions and instant UI perception checks.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = true,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = "firebase-ai-logic://gemini-3.5-flash-lite"
        ),
        AiModelDescriptor(
            modelId = "gpt-4o",
            displayName = "OpenAI ChatGPT (GPT-4o)",
            provider = AiProviderType.OPENAI,
            contextWindowTokens = 128_000,
            parameterSummary = "Omni Multimodal Mobile Operator",
            description = "Full mobile OS function calling (Dial, SMS, Email, Maps, Torch, Volume, Calendar, App Launch) via OpenAI tool schema.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = true,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.OPENAI.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "claude-3-5-sonnet-latest",
            displayName = "Anthropic Claude 3.5 Sonnet",
            provider = AiProviderType.ANTHROPIC,
            contextWindowTokens = 200_000,
            parameterSummary = "Frontier Agentic Mobile & Computer-Use Model",
            description = "High-precision UI inspection, mobile-use planning, and structured Android OS tool orchestration.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = true,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.ANTHROPIC.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "deepseek-r1",
            displayName = "DeepSeek-R1",
            provider = AiProviderType.DEEPSEEK,
            contextWindowTokens = 64_000,
            parameterSummary = "671B MoE Reasoning Model",
            description = "Chain-of-thought reasoning specialist for multi-step Pro profile verification and recovery planning.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.DEEPSEEK.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "qwen-2.5-72b-instruct",
            displayName = "Qwen 2.5 72B Instruct",
            provider = AiProviderType.QWEN,
            contextWindowTokens = 131_072,
            parameterSummary = "72B Dense Instruction Model",
            description = "Strong structured JSON generation, tool calling, and multilingual Android intent synthesis.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.QWEN.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "llama-3.3-70b-instruct",
            displayName = "Llama 3.3 70B Instruct",
            provider = AiProviderType.LLAMA,
            contextWindowTokens = 128_000,
            parameterSummary = "70B Open-Weights Flagship",
            description = "High-throughput open-weights instruction model compatible with vLLM, Ollama, and cloud gateways.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.LLAMA.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "mistral-large-latest",
            displayName = "Mistral Large 2",
            provider = AiProviderType.MISTRAL,
            contextWindowTokens = 128_000,
            parameterSummary = "123B Enterprise Reasoning Model",
            description = "Native function calling and concise structured output generation.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.MISTRAL.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "hf-meta-llama-3.1-8b-tgi",
            displayName = "Hugging Face TGI Endpoint",
            provider = AiProviderType.HUGGINGFACE,
            contextWindowTokens = 32_768,
            parameterSummary = "Dedicated Inference Endpoint",
            description = "Connects to any Hugging Face Text Generation Inference (TGI) or Inference API route.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = false,
                structuredOutput = true,
                localInference = false
            ),
            endpointUrl = AiProviderType.HUGGINGFACE.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "ollama-llama3.2-vision",
            displayName = "Ollama Local (llama3.2-vision)",
            provider = AiProviderType.OLLAMA,
            contextWindowTokens = 32_768,
            parameterSummary = "11B Local / LAN Multimodal",
            description = "Self-hosted Ollama server over local loopback or Wi-Fi LAN with zero cloud dependency.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = true,
                toolCalling = true,
                structuredOutput = true,
                localInference = true
            ),
            endpointUrl = AiProviderType.OLLAMA.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "vllm-qwen2.5-coder-32b",
            displayName = "vLLM Serving Engine",
            provider = AiProviderType.VLLM,
            contextWindowTokens = 65_536,
            parameterSummary = "PagedAttention Self-Hosted Server",
            description = "High-throughput OpenAI-compatible vLLM endpoint for custom or quantized open models.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = true
            ),
            endpointUrl = AiProviderType.VLLM.defaultEndpointHint
        ),
        AiModelDescriptor(
            modelId = "orion-custom-trained-llm",
            displayName = "User Custom Trained LLM",
            provider = AiProviderType.CUSTOM,
            contextWindowTokens = 32_768,
            parameterSummary = "Independently Trained Custom Checkpoint",
            description = "User-configured custom endpoint supporting OpenAI-compatible `/v1/chat/completions` payloads.",
            capabilities = ModelCapabilities(
                textGeneration = true,
                streaming = true,
                vision = false,
                toolCalling = true,
                structuredOutput = true,
                localInference = true
            ),
            endpointUrl = AiProviderType.CUSTOM.defaultEndpointHint
        )
    )

    fun mergeWithCustomEndpoints(customEndpoints: List<CustomModelEndpointEntity>): List<AiModelDescriptor> {
        val customMap = customEndpoints.associateBy { it.modelId }
        val updatedBuiltIns = builtInCatalog.map { descriptor ->
            val custom = customMap[descriptor.modelId]
            if (custom != null) {
                descriptor.copy(
                    displayName = custom.displayName.ifBlank { descriptor.displayName },
                    endpointUrl = custom.baseUrl.ifBlank { descriptor.endpointUrl },
                    capabilities = ModelCapabilities(
                        textGeneration = true,
                        streaming = custom.supportsStreaming,
                        vision = custom.supportsVision,
                        toolCalling = custom.supportsTools,
                        structuredOutput = custom.supportsStructuredOutput,
                        localInference = custom.isLocalInference
                    ),
                    isCustomConfigured = true,
                    lastTestStatus = custom.lastTestStatus,
                    lastLatencyMs = custom.lastTestedLatencyMs
                )
            } else {
                descriptor
            }
        }

        val additionalCustom = customEndpoints
            .filter { custom -> builtInCatalog.none { it.modelId == custom.modelId } }
            .map { custom ->
                val providerType = AiProviderType.entries.find { it.providerId == custom.providerId }
                    ?: AiProviderType.CUSTOM
                AiModelDescriptor(
                    modelId = custom.modelId,
                    displayName = custom.displayName,
                    provider = providerType,
                    contextWindowTokens = 32_768,
                    parameterSummary = if (custom.isLocalInference) "Local Custom Endpoint" else "Custom Gateway Endpoint",
                    description = "User-registered endpoint at ${custom.baseUrl}",
                    capabilities = ModelCapabilities(
                        textGeneration = true,
                        streaming = custom.supportsStreaming,
                        vision = custom.supportsVision,
                        toolCalling = custom.supportsTools,
                        structuredOutput = custom.supportsStructuredOutput,
                        localInference = custom.isLocalInference
                    ),
                    endpointUrl = custom.baseUrl,
                    isCustomConfigured = true,
                    lastTestStatus = custom.lastTestStatus,
                    lastLatencyMs = custom.lastTestedLatencyMs
                )
            }

        return updatedBuiltIns + additionalCustom
    }

    suspend fun testEndpointConnection(
        descriptor: AiModelDescriptor,
        globalBackendGatewayUrl: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val effectiveUrl = when {
            descriptor.isCustomConfigured && descriptor.endpointUrl.startsWith("http") -> descriptor.endpointUrl
            globalBackendGatewayUrl.startsWith("http") -> globalBackendGatewayUrl
            descriptor.endpointUrl.startsWith("http") -> descriptor.endpointUrl
            else -> ""
        }

        if (descriptor.provider == AiProviderType.GEMINI && effectiveUrl.isEmpty()) {
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(12L)
            return@withContext ConnectionTestResult(
                modelId = descriptor.modelId,
                success = false,
                statusCode = 412,
                latencyMs = elapsed,
                diagnosticMessage = "Firebase AI Logic was declined during setup. Enable Firebase AI Logic or configure a custom backend proxy URL to run live cloud Gemini calls. Orion Mobile OS Operator Mode remains 100% active."
            )
        }

        if (effectiveUrl.isBlank()) {
            return@withContext ConnectionTestResult(
                modelId = descriptor.modelId,
                success = false,
                statusCode = 400,
                latencyMs = 5L,
                diagnosticMessage = "No valid HTTP/HTTPS endpoint configured for ${descriptor.displayName}."
            )
        }

        try {
            val pingPayload = JSONObject().apply {
                put("model", descriptor.modelId)
                put("max_tokens", 16)
                put("messages", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("content", "ping")
                }))
            }.toString()

            val request = Request.Builder()
                .url(effectiveUrl)
                .post(pingPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val code = response.code
                if (response.isSuccessful) {
                    ConnectionTestResult(
                        modelId = descriptor.modelId,
                        success = true,
                        statusCode = code,
                        latencyMs = latency,
                        diagnosticMessage = "Connected to ${descriptor.displayName} ($code OK in ${latency}ms)."
                    )
                } else {
                    ConnectionTestResult(
                        modelId = descriptor.modelId,
                        success = false,
                        statusCode = code,
                        latencyMs = latency,
                        diagnosticMessage = "Endpoint reachable (${latency}ms) but returned HTTP $code. Configure backend gateway credentials or verify local server status."
                    )
                }
            }
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            ConnectionTestResult(
                modelId = descriptor.modelId,
                success = false,
                statusCode = 0,
                latencyMs = latency,
                diagnosticMessage = "Unreachable (${e.javaClass.simpleName}: ${e.localizedMessage ?: "connection refused"}). Orion Mobile OS Synthesis Engine is active."
            )
        }
    }

    fun streamChatResponse(
        descriptor: AiModelDescriptor,
        prompt: String,
        ocrContext: String?,
        executionProfile: String,
        globalBackendGatewayUrl: String
    ): Flow<GatewayResponse> = flow {
        val startMs = System.currentTimeMillis()
        val parsedIntent = intentAnalyzer.analyze(prompt)
        val isDirectMobileOsCommand = parsedIntent.primaryDomain != "RESEARCH_AND_SEARCH" ||
            prompt.lowercase().let {
                it.startsWith("search ") || it.startsWith("open ") || it.startsWith("launch ") ||
                    it.startsWith("call ") || it.startsWith("dial ") || it.startsWith("text ") ||
                    it.startsWith("sms ") || it.startsWith("email ") || it.startsWith("turn on ") ||
                    it.startsWith("turn off ") || it.startsWith("set ") || it.startsWith("schedule ") ||
                    it.startsWith("navigate ") || it.startsWith("check ") || it.startsWith("inspect ")
            }
        val detectedOsGoal = if (isDirectMobileOsCommand) prompt.trim() else null

        val effectiveUrl = when {
            descriptor.isCustomConfigured && descriptor.endpointUrl.startsWith("http") -> descriptor.endpointUrl
            globalBackendGatewayUrl.startsWith("http") -> globalBackendGatewayUrl
            descriptor.endpointUrl.startsWith("http") &&
                (descriptor.provider == AiProviderType.OLLAMA ||
                    descriptor.provider == AiProviderType.VLLM ||
                    descriptor.provider == AiProviderType.CUSTOM) -> descriptor.endpointUrl
            else -> ""
        }

        if (effectiveUrl.isNotBlank()) {
            val liveResult = tryLiveHttpInference(
                url = effectiveUrl,
                provider = descriptor.provider,
                modelId = descriptor.modelId,
                prompt = prompt,
                ocrContext = ocrContext
            )
            if (liveResult != null) {
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(15L)
                emit(
                    GatewayResponse(
                        text = liveResult,
                        modelId = descriptor.modelId,
                        providerId = descriptor.provider.providerId,
                        latencyMs = latency,
                        isPlaceholderFallback = false,
                        detectedMobileOsGoal = detectedOsGoal
                    )
                )
                return@flow
            }
        }

        val sampleReply = buildLabeledMobileOperatorResponse(
            descriptor = descriptor,
            prompt = prompt,
            parsedDomain = parsedIntent.primaryDomain,
            ocrContext = ocrContext,
            executionProfile = executionProfile,
            isDirectOsCommand = isDirectMobileOsCommand
        )
        val words = sampleReply.split(" ")
        val accumulator = StringBuilder()
        for ((index, word) in words.withIndex()) {
            accumulator.append(if (index == 0) word else " $word")
            if (index % 5 == 0 || index == words.lastIndex) {
                delay(24L)
                emit(
                    GatewayResponse(
                        text = accumulator.toString(),
                        modelId = descriptor.modelId,
                        providerId = descriptor.provider.providerId,
                        latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(25L),
                        isPlaceholderFallback = true,
                        detectedMobileOsGoal = detectedOsGoal
                    )
                )
            }
        }
    }

    private suspend fun tryLiveHttpInference(
        url: String,
        provider: AiProviderType,
        modelId: String,
        prompt: String,
        ocrContext: String?
    ): String? = withContext(Dispatchers.IO) {
        try {
            val fullPrompt = if (!ocrContext.isNullOrBlank()) {
                "[Screen OCR Context]:\n$ocrContext\n\n[Mobile Operator Request]:\n$prompt"
            } else {
                prompt
            }
            val systemDirective = "You are ORION Mobile Operator powered by ${provider.displayName}. You have full Android mobile operating capabilities via Orion's 20-tool Artemis runtime (App Launch, Dialer, SMS, Email, Calendar, Alarms, Timers, Maps Navigation, Flashlight Torch, Volume Control, System Panels, Camera, and Screen OCR)."

            val payload = if (provider == AiProviderType.ANTHROPIC && url.contains("/messages")) {
                JSONObject().apply {
                    put("model", modelId)
                    put("max_tokens", 1024)
                    put("system", systemDirective)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put("content", fullPrompt)
                            }
                        )
                    )
                }.toString()
            } else {
                JSONObject().apply {
                    put("model", modelId)
                    put("stream", false)
                    put(
                        "messages",
                        JSONArray()
                            .put(JSONObject().apply {
                                put("role", "system")
                                put("content", systemDirective)
                            })
                            .put(JSONObject().apply {
                                put("role", "user")
                                put("content", fullPrompt)
                            })
                    )
                }.toString()
            }

            val requestBuilder = Request.Builder()
                .url(url)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            if (provider == AiProviderType.ANTHROPIC) {
                requestBuilder.header("anthropic-version", "2023-06-01")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val bodyStr = response.body?.string() ?: return@withContext null
                val json = JSONObject(bodyStr)
                when {
                    json.has("choices") -> {
                        val choices = json.getJSONArray("choices")
                        if (choices.length() > 0) {
                            choices.getJSONObject(0)
                                .optJSONObject("message")
                                ?.optString("content")
                        } else null
                    }
                    json.has("content") && json.optJSONArray("content") != null -> {
                        val contentArr = json.getJSONArray("content")
                        if (contentArr.length() > 0) {
                            contentArr.getJSONObject(0).optString("text")
                        } else null
                    }
                    json.has("message") -> {
                        json.getJSONObject("message").optString("content")
                    }
                    json.has("response") -> {
                        json.optString("response")
                    }
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildLabeledMobileOperatorResponse(
        descriptor: AiModelDescriptor,
        prompt: String,
        parsedDomain: String,
        ocrContext: String?,
        executionProfile: String,
        isDirectOsCommand: Boolean
    ): String {
        val providerBadge = when (descriptor.provider) {
            AiProviderType.GEMINI -> "Google Gemini Mobile Tool-Calling Schema"
            AiProviderType.ANTHROPIC -> "Anthropic Claude Computer/Mobile-Use Schema"
            AiProviderType.OPENAI -> "OpenAI ChatGPT Function-Calling Schema"
            else -> "${descriptor.provider.displayName} Tool-Calling Schema"
        }

        val ocrSection = if (!ocrContext.isNullOrBlank()) {
            "\n• Live Screen OCR Context Attached: \"${ocrContext.take(120).replace("\n", " ")}\""
        } else ""

        return buildString {
            append("[SAMPLE RESPONSE — ${descriptor.displayName} | $providerBadge | $executionProfile Profile]\n\n")
            if (isDirectOsCommand) {
                append("Mobile OS Action Synthesized (`Domain: $parsedDomain`):\n")
                append("• Command: \"${prompt.trim()}\"$ocrSection\n")
                append("• Selected AI Brain: `${descriptor.modelId}` (${descriptor.provider.displayName})\n")
                append("• Execution Pipeline: Ready for Orion's 12-Component Artemis Runtime (Hardware Torch, Audio Volume, System Panels, App Launcher, Phone Dialer, SMS, Email, Calendar, Alarms/Timers, Maps Navigation, Camera, and Screen OCR).\n\n")
                append("Note: When Autonomous Mobile Operator Mode is ON, Orion automatically dispatches this mobile OS operation through the Artemis executor.")
            } else {
                append("Notice: Built-in Gemini cloud AI requires Firebase AI Logic (declined during setup), and no external REST gateway responded at `${descriptor.endpointUrl}`.\n\n")
                append("Mobile Operator Capabilities Ready for `${descriptor.displayName}`:\n")
                append("• Hardware & System: Toggle LED Flashlight, Adjust Volume, Read Battery/RAM/Storage, Open Wi-Fi/Bluetooth/Display Panels.\n")
                append("• Communications: Dial Phone Numbers, Compose SMS, Compose Email, System Share.\n")
                append("• Productivity & Apps: Launch Installed Apps (ChatGPT, Claude, Gemini, YouTube, Chrome, Maps, WhatsApp, Spotify), Schedule Calendar Events, Set Alarms & Timers, Launch Maps Navigation & Camera.$ocrSection")
            }
        }
    }
}
