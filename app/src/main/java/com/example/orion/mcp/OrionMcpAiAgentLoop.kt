package com.example.orion.mcp

import com.example.orion.bridge.BridgeProviderType
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.core.OrionWorkflowRuntimeSnapshot
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class McpAgentStepTrace(
    val turn: Int,
    val toolName: String,
    val argumentsJson: String,
    val ok: Boolean,
    val outputPreview: String,
    val latencyMs: Long
)

data class McpAgentRunResult(
    val ok: Boolean,
    val providerId: String,
    val modelId: String,
    val workflowId: String,
    val finalMessage: String,
    val turnsUsed: Int,
    val steps: List<McpAgentStepTrace>,
    val errorMessage: String? = null
)

/**
 * Generates provider-native function/tool schemas straight from Orion's single-source-of-truth
 * MCP tool registry (`OrionMcpProtocolEngine.buildToolDefinitions()`) — zero duplicated schemas.
 */
object OrionMcpProviderSchemaAdapter {

    val AUTONOMOUS_AGENT_TOOLS = setOf(
        "get_device_status",
        "get_installed_apps",
        "observe_screen",
        "get_accessibility_tree",
        "open_app",
        "open_url",
        "tap_element",
        "long_press_element",
        "type_text",
        "swipe",
        "swipe_or_scroll",
        "press_back",
        "navigate_device",
        "colab_inspect_state"
    )

    fun activeMcpToolSpecs(): List<Map<String, Any>> =
        OrionMcpProtocolEngine.buildToolDefinitions()
            .filter { (it["name"] as? String) in AUTONOMOUS_AGENT_TOOLS }

    fun toOpenAiTools(specs: List<Map<String, Any>> = activeMcpToolSpecs()): List<Map<String, Any>> =
        specs.map { spec ->
            linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to spec["name"].toString(),
                    "description" to spec["description"].toString(),
                    "parameters" to (spec["inputSchema"] ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>()))
                )
            )
        }

    fun toAnthropicTools(specs: List<Map<String, Any>> = activeMcpToolSpecs()): List<Map<String, Any>> =
        specs.map { spec ->
            linkedMapOf(
                "name" to spec["name"].toString(),
                "description" to spec["description"].toString(),
                "input_schema" to (spec["inputSchema"] ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>()))
            )
        }

    fun toGeminiFunctionDeclarations(specs: List<Map<String, Any>> = activeMcpToolSpecs()): List<Map<String, Any>> =
        specs.map { spec ->
            @Suppress("UNCHECKED_CAST")
            val schema = spec["inputSchema"] as? Map<String, Any?> ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>())
            linkedMapOf(
                "name" to spec["name"].toString(),
                "description" to spec["description"].toString(),
                "parameters" to normalizeSchemaForGemini(schema)
            )
        }

    private fun normalizeSchemaForGemini(node: Map<String, Any?>): Map<String, Any> {
        val out = linkedMapOf<String, Any>()
        val rawType = (node["type"] as? String)?.lowercase().orEmpty()
        if (rawType.isNotEmpty()) {
            out["type"] = when (rawType) {
                "object" -> "OBJECT"
                "string" -> "STRING"
                "integer" -> "INTEGER"
                "number" -> "NUMBER"
                "boolean" -> "BOOLEAN"
                "array" -> "ARRAY"
                else -> "STRING"
            }
        }
        (node["description"] as? String)?.takeIf { it.isNotBlank() }?.let { out["description"] = it }
        @Suppress("UNCHECKED_CAST")
        (node["enum"] as? List<Any>)?.takeIf { it.isNotEmpty() }?.let { out["enum"] = it }
        @Suppress("UNCHECKED_CAST")
        (node["properties"] as? Map<String, Any?>)?.let { props ->
            val converted = linkedMapOf<String, Any>()
            props.forEach { (k, v) ->
                @Suppress("UNCHECKED_CAST")
                val child = v as? Map<String, Any?>
                if (child != null) converted[k] = normalizeSchemaForGemini(child)
            }
            out["properties"] = converted
        }
        @Suppress("UNCHECKED_CAST")
        (node["required"] as? List<String>)?.takeIf { it.isNotEmpty() }?.let { out["required"] = it }
        @Suppress("UNCHECKED_CAST")
        (node["items"] as? Map<String, Any?>)?.let { out["items"] = normalizeSchemaForGemini(it) }
        return out
    }
}

/**
 * Genuine multi-turn MCP function-calling loop connecting Google Gemini, OpenAI ChatGPT,
 * and Anthropic Claude directly to Orion's validated Android `McpToolHandler` (`AndroidMcpToolExecutor`).
 *
 * - Uses pure Moshi + OkHttp (works identically on Android and JVM Robolectric tests).
 * - Never embeds API keys in URL query strings (uses headers: `x-goog-api-key`, `Authorization: Bearer`, `x-api-key`).
 * - Respects Autonomy Levels, Scope Guard, Human Approvals, and Emergency Stop on every single tool call.
 */
class OrionMcpAiAgentLoop(
    private val toolHandler: McpToolHandler,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun runAutonomousGoal(
        provider: BridgeProviderType,
        modelId: String,
        endpointUrl: String,
        apiKey: String,
        goal: String,
        maxTurns: Int = 8,
        onProgress: (String) -> Unit = {}
    ): McpAgentRunResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanGoal = goal.trim()
        val cleanModel = modelId.trim().ifBlank { provider.defaultModel }
        val boundedTurns = maxTurns.coerceIn(1, 15)
        val workflowId = OrionWorkflowRuntimeBus.newWorkflowId()
        val callerLabel = "${provider.displayName} Autonomous MCP"

        if (cleanGoal.isEmpty()) {
            return@withContext McpAgentRunResult(false, provider.id, cleanModel, workflowId, "", 0, emptyList(), "Enter a goal for the AI to execute.")
        }
        if (cleanKey.isEmpty() && !provider.isLocalModel) {
            return@withContext McpAgentRunResult(
                false, provider.id, cleanModel, workflowId, "", 0, emptyList(),
                "Add your ${provider.displayName} API key (stored encrypted in Android Keystore) or connect via external MCP OAuth/Bearer URL."
            )
        }

        val startedAt = System.currentTimeMillis()
        val traces = mutableListOf<McpAgentStepTrace>()
        val history = mutableListOf<String>()

        OrionWorkflowRuntimeBus.publish(
            OrionWorkflowRuntimeSnapshot(
                workflowId = workflowId,
                goal = cleanGoal,
                state = "RUNNING",
                providerLabel = callerLabel,
                currentStep = 0,
                totalSteps = boundedTurns,
                maxSteps = boundedTurns,
                startedAtMs = startedAt,
                updatedAtMs = startedAt,
                lastActionSummary = "Connecting to $callerLabel ($cleanModel)…"
            )
        )

        val result = when (provider) {
            BridgeProviderType.GEMINI -> runGeminiLoop(cleanModel, endpointUrl, cleanKey, cleanGoal, boundedTurns, workflowId, callerLabel, traces, history, onProgress)
            BridgeProviderType.ANTHROPIC -> runAnthropicLoop(cleanModel, endpointUrl, cleanKey, cleanGoal, boundedTurns, workflowId, callerLabel, traces, history, onProgress)
            else -> runOpenAiLoop(provider, cleanModel, endpointUrl, cleanKey, cleanGoal, boundedTurns, workflowId, callerLabel, traces, history, onProgress)
        }

        val finalState = when {
            result.ok -> "COMPLETED"
            OrionMcpStateBus.state.value.emergencyStopped -> "STOPPED"
            else -> "FAILED"
        }
        OrionWorkflowRuntimeBus.publish(
            OrionWorkflowRuntimeSnapshot(
                workflowId = workflowId,
                goal = cleanGoal,
                state = finalState,
                providerLabel = callerLabel,
                currentStep = result.turnsUsed,
                totalSteps = boundedTurns,
                maxSteps = boundedTurns,
                startedAtMs = startedAt,
                updatedAtMs = System.currentTimeMillis(),
                lastActionSummary = history.lastOrNull() ?: result.finalMessage.take(140),
                finalResult = result.finalMessage.ifBlank { result.errorMessage.orEmpty() },
                history = history
            )
        )
        result
    }

    private suspend fun executeMcpToolCall(
        turn: Int,
        toolName: String,
        args: Map<String, Any?>,
        callerLabel: String,
        traces: MutableList<McpAgentStepTrace>,
        history: MutableList<String>,
        onProgress: (String) -> Unit
    ): String {
        val state = OrionMcpStateBus.state.value
        if (state.emergencyStopped || state.isPaused) {
            val blocked = "BLOCKED: Device owner paused or emergency-stopped ORION."
            history.add("Turn $turn [$toolName] STOPPED")
            return blocked
        }
        val t0 = System.currentTimeMillis()
        onProgress("Turn $turn: Running $toolName…")
        OrionWorkflowRuntimeBus.update {
            it.copy(
                currentStep = turn,
                updatedAtMs = t0,
                lastActionSummary = "$callerLabel -> $toolName"
            )
        }
        val outcome = toolHandler.executeTool(toolName, args, callerLabel)
        val latency = (System.currentTimeMillis() - t0).coerceAtLeast(0L)
        val outputText = outcome.content
            .mapNotNull { it["text"] as? String }
            .joinToString("\n")
            .ifBlank { if (outcome.isError) "Tool error" else "OK" }
            .take(MAX_TOOL_OUTPUT_CHARS)

        traces.add(
            McpAgentStepTrace(
                turn = turn,
                toolName = toolName,
                argumentsJson = mapAdapter.toJson(args),
                ok = !outcome.isError,
                outputPreview = outputText.take(220),
                latencyMs = latency
            )
        )
        history.add("Turn $turn: $toolName ${if (outcome.isError) "ERR" else "OK"} (${latency}ms)")
        return outputText
    }

    private suspend fun runGeminiLoop(
        modelId: String,
        endpointUrl: String,
        apiKey: String,
        goal: String,
        maxTurns: Int,
        workflowId: String,
        callerLabel: String,
        traces: MutableList<McpAgentStepTrace>,
        history: MutableList<String>,
        onProgress: (String) -> Unit
    ): McpAgentRunResult {
        val cleanBase = endpointUrl.trim().trimEnd('/')
        val url = if (cleanBase.contains(":generateContent")) cleanBase
        else "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"

        val contents = mutableListOf<Map<String, Any>>(
            mapOf("role" to "user", "parts" to listOf(mapOf("text" to goal)))
        )
        val tools = listOf(mapOf("functionDeclarations" to OrionMcpProviderSchemaAdapter.toGeminiFunctionDeclarations()))

        for (turn in 1..maxTurns) {
            if (OrionMcpStateBus.state.value.emergencyStopped) {
                return McpAgentRunResult(false, "GEMINI", modelId, workflowId, "", turn - 1, traces, "Emergency Stop active.")
            }
            val payload = linkedMapOf<String, Any>(
                "system_instruction" to mapOf("parts" to listOf(mapOf("text" to SYSTEM_PROMPT))),
                "contents" to contents,
                "tools" to tools,
                "generationConfig" to mapOf("temperature" to 0.1)
            )
            val req = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            val (code, body) = executeHttp(req)
            if (code !in 200..299) {
                return McpAgentRunResult(false, "GEMINI", modelId, workflowId, "", turn, traces, "Gemini HTTP $code: ${extractError(body)}")
            }
            val root = runCatching { mapAdapter.fromJson(body) }.getOrNull()
                ?: return McpAgentRunResult(false, "GEMINI", modelId, workflowId, "", turn, traces, "Invalid JSON from Gemini.")

            @Suppress("UNCHECKED_CAST")
            val candidates = root["candidates"] as? List<Map<String, Any?>> ?: emptyList()
            @Suppress("UNCHECKED_CAST")
            val modelContent = candidates.firstOrNull()?.get("content") as? Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            val parts = modelContent?.get("parts") as? List<Map<String, Any?>> ?: emptyList()
            if (parts.isEmpty()) {
                return McpAgentRunResult(false, "GEMINI", modelId, workflowId, "", turn, traces, "Gemini returned no response parts.")
            }
            contents.add(mapOf("role" to "model", "parts" to parts))

            val calls = parts.mapNotNull { part ->
                @Suppress("UNCHECKED_CAST")
                part["functionCall"] as? Map<String, Any?>
            }
            if (calls.isEmpty()) {
                val finalText = parts.mapNotNull { it["text"] as? String }.joinToString("\n").trim()
                return McpAgentRunResult(true, "GEMINI", modelId, workflowId, finalText.ifBlank { "Completed." }, turn, traces)
            }

            val responseParts = mutableListOf<Map<String, Any>>()
            for (call in calls) {
                val name = (call["name"] as? String).orEmpty().trim()
                @Suppress("UNCHECKED_CAST")
                val args = call["args"] as? Map<String, Any?> ?: emptyMap()
                val toolOut = executeMcpToolCall(turn, name, args, callerLabel, traces, history, onProgress)
                responseParts.add(
                    mapOf(
                        "functionResponse" to mapOf(
                            "name" to name,
                            "response" to mapOf("result" to toolOut)
                        )
                    )
                )
            }
            contents.add(mapOf("role" to "user", "parts" to responseParts))
        }
        return McpAgentRunResult(true, "GEMINI", modelId, workflowId, "Reached max turns ($maxTurns) after ${traces.size} tool calls.", maxTurns, traces)
    }

    private suspend fun runOpenAiLoop(
        provider: BridgeProviderType,
        modelId: String,
        endpointUrl: String,
        apiKey: String,
        goal: String,
        maxTurns: Int,
        workflowId: String,
        callerLabel: String,
        traces: MutableList<McpAgentStepTrace>,
        history: MutableList<String>,
        onProgress: (String) -> Unit
    ): McpAgentRunResult {
        val rawEndpoint = endpointUrl.trim()
        val url = when {
            rawEndpoint.contains("/chat/completions") -> rawEndpoint
            rawEndpoint.contains("/responses") -> rawEndpoint.substringBefore("/responses") + "/chat/completions"
            rawEndpoint.isNotBlank() && rawEndpoint.startsWith("http") -> rawEndpoint
            else -> "https://api.openai.com/v1/chat/completions"
        }

        val messages = mutableListOf<Map<String, Any?>>(
            mapOf("role" to "system", "content" to SYSTEM_PROMPT),
            mapOf("role" to "user", "content" to goal)
        )
        val tools = OrionMcpProviderSchemaAdapter.toOpenAiTools()

        for (turn in 1..maxTurns) {
            if (OrionMcpStateBus.state.value.emergencyStopped) {
                return McpAgentRunResult(false, provider.id, modelId, workflowId, "", turn - 1, traces, "Emergency Stop active.")
            }
            val payload = linkedMapOf<String, Any>(
                "model" to modelId,
                "messages" to messages,
                "tools" to tools,
                "tool_choice" to "auto",
                "temperature" to 0.1
            )
            val reqBuilder = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            if (apiKey.isNotEmpty()) reqBuilder.addHeader("Authorization", "Bearer $apiKey")

            val (code, body) = executeHttp(reqBuilder.build())
            if (code !in 200..299) {
                return McpAgentRunResult(false, provider.id, modelId, workflowId, "", turn, traces, "${provider.displayName} HTTP $code: ${extractError(body)}")
            }
            val root = runCatching { mapAdapter.fromJson(body) }.getOrNull()
                ?: return McpAgentRunResult(false, provider.id, modelId, workflowId, "", turn, traces, "Invalid JSON from ${provider.displayName}.")

            @Suppress("UNCHECKED_CAST")
            val choices = root["choices"] as? List<Map<String, Any?>> ?: emptyList()
            @Suppress("UNCHECKED_CAST")
            val assistantMsg = choices.firstOrNull()?.get("message") as? Map<String, Any?>
                ?: return McpAgentRunResult(false, provider.id, modelId, workflowId, "", turn, traces, "${provider.displayName} returned no message.")

            messages.add(assistantMsg)
            @Suppress("UNCHECKED_CAST")
            val toolCalls = assistantMsg["tool_calls"] as? List<Map<String, Any?>> ?: emptyList()
            if (toolCalls.isEmpty()) {
                val finalText = (assistantMsg["content"] as? String).orEmpty().trim()
                return McpAgentRunResult(true, provider.id, modelId, workflowId, finalText.ifBlank { "Completed." }, turn, traces)
            }

            for (tc in toolCalls) {
                val callId = (tc["id"] as? String).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val fn = tc["function"] as? Map<String, Any?> ?: emptyMap()
                val name = (fn["name"] as? String).orEmpty().trim()
                val rawArgs = (fn["arguments"] as? String).orEmpty().ifBlank { "{}" }
                val args = runCatching { mapAdapter.fromJson(rawArgs) }.getOrNull().orEmpty()
                val toolOut = executeMcpToolCall(turn, name, args, callerLabel, traces, history, onProgress)
                messages.add(
                    mapOf(
                        "role" to "tool",
                        "tool_call_id" to callId,
                        "content" to toolOut
                    )
                )
            }
        }
        return McpAgentRunResult(true, provider.id, modelId, workflowId, "Reached max turns ($maxTurns) after ${traces.size} tool calls.", maxTurns, traces)
    }

    private suspend fun runAnthropicLoop(
        modelId: String,
        endpointUrl: String,
        apiKey: String,
        goal: String,
        maxTurns: Int,
        workflowId: String,
        callerLabel: String,
        traces: MutableList<McpAgentStepTrace>,
        history: MutableList<String>,
        onProgress: (String) -> Unit
    ): McpAgentRunResult {
        val url = endpointUrl.trim().ifBlank { BridgeProviderType.ANTHROPIC.defaultEndpoint }
        val messages = mutableListOf<Map<String, Any>>(
            mapOf("role" to "user", "content" to goal)
        )
        val tools = OrionMcpProviderSchemaAdapter.toAnthropicTools()

        for (turn in 1..maxTurns) {
            if (OrionMcpStateBus.state.value.emergencyStopped) {
                return McpAgentRunResult(false, "ANTHROPIC", modelId, workflowId, "", turn - 1, traces, "Emergency Stop active.")
            }
            val payload = linkedMapOf<String, Any>(
                "model" to modelId,
                "max_tokens" to 1200,
                "system" to SYSTEM_PROMPT,
                "tools" to tools,
                "messages" to messages
            )
            val req = Request.Builder()
                .url(url)
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", "2023-06-01")
                .addHeader("Content-Type", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            val (code, body) = executeHttp(req)
            if (code !in 200..299) {
                return McpAgentRunResult(false, "ANTHROPIC", modelId, workflowId, "", turn, traces, "Claude HTTP $code: ${extractError(body)}")
            }
            val root = runCatching { mapAdapter.fromJson(body) }.getOrNull()
                ?: return McpAgentRunResult(false, "ANTHROPIC", modelId, workflowId, "", turn, traces, "Invalid JSON from Claude.")

            @Suppress("UNCHECKED_CAST")
            val blocks = root["content"] as? List<Map<String, Any?>> ?: emptyList()
            if (blocks.isEmpty()) {
                return McpAgentRunResult(false, "ANTHROPIC", modelId, workflowId, "", turn, traces, "Claude returned no content blocks.")
            }
            messages.add(mapOf("role" to "assistant", "content" to blocks))

            val toolUses = blocks.filter { it["type"] == "tool_use" }
            if (toolUses.isEmpty()) {
                val finalText = blocks.filter { it["type"] == "text" }
                    .mapNotNull { it["text"] as? String }
                    .joinToString("\n")
                    .trim()
                return McpAgentRunResult(true, "ANTHROPIC", modelId, workflowId, finalText.ifBlank { "Completed." }, turn, traces)
            }

            val resultBlocks = mutableListOf<Map<String, Any>>()
            for (tu in toolUses) {
                val toolUseId = (tu["id"] as? String).orEmpty()
                val name = (tu["name"] as? String).orEmpty().trim()
                @Suppress("UNCHECKED_CAST")
                val input = tu["input"] as? Map<String, Any?> ?: emptyMap()
                val toolOut = executeMcpToolCall(turn, name, input, callerLabel, traces, history, onProgress)
                resultBlocks.add(
                    mapOf(
                        "type" to "tool_result",
                        "tool_use_id" to toolUseId,
                        "content" to toolOut
                    )
                )
            }
            messages.add(mapOf("role" to "user", "content" to resultBlocks))
        }
        return McpAgentRunResult(true, "ANTHROPIC", modelId, workflowId, "Reached max turns ($maxTurns) after ${traces.size} tool calls.", maxTurns, traces)
    }

    private fun executeHttp(req: Request): Pair<Int, String> {
        return try {
            httpClient.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        } catch (err: Exception) {
            0 to (err.localizedMessage ?: "Network error")
        }
    }

    private fun extractError(rawBody: String): String {
        val parsed = runCatching { mapAdapter.fromJson(rawBody) }.getOrNull()
        @Suppress("UNCHECKED_CAST")
        val errObj = parsed?.get("error") as? Map<String, Any?>
        val msg = (errObj?.get("message") as? String)?.trim()
        return (msg?.ifBlank { null } ?: rawBody.trim().ifBlank { "Request failed" }).take(260)
    }

    companion object {
        private const val MAX_TOOL_OUTPUT_CHARS = 3500
        const val SYSTEM_PROMPT =
            "You are operating an Android device autonomously through ORION's verified MCP tools. " +
                "Always inspect the device first (`get_device_status`, `observe_screen`, or `get_accessibility_tree`) before tapping or typing. " +
                "Prefer semantic labels/resource IDs over raw coordinates. After mutating actions, verify the updated screen. " +
                "If a password, 2FA, OAuth, or payment confirmation screen appears, stop and report back to the user immediately. " +
                "When the goal is complete, respond clearly with a short summary of what you verified."

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
