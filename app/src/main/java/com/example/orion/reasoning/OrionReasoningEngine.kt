package com.example.orion.reasoning

import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.PlannedMissionStep
import com.example.orion.core.UiUnderstandingResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiProviderConfig(
    val providerId: String, // "OPENAI", "GEMINI", "ANTHROPIC", "OLLAMA", "CUSTOM"
    val displayName: String,
    val modelId: String,
    val endpointUrl: String,
    val apiKey: String?,
    val isLocalModel: Boolean = false
)

data class ReasoningPlanResponse(
    val reasoningSummary: String,
    val steps: List<PlannedMissionStep>,
    val providerUsed: String,
    val usedLiveLlm: Boolean
)

interface AiReasoningProvider {
    suspend fun planMission(
        objective: String,
        observedScreen: ObservedScreenState,
        understanding: UiUnderstandingResult,
        config: AiProviderConfig,
        colabNotebookUrl: String
    ): ReasoningPlanResponse

    suspend fun decideNextStep(
        objective: String,
        completedStepTitles: List<String>,
        observedScreen: ObservedScreenState,
        understanding: UiUnderstandingResult,
        config: AiProviderConfig
    ): Pair<String, PlannedMissionStep?>
}

/**
 * Modular AI Reasoning Engine supporting configurable remote and local multimodal LLM providers
 * (OpenAI, Gemini REST, Anthropic Claude, local Ollama/vLLM, or any OpenAI-compatible gateway),
 * with a transparent deterministic on-device planner fallback when no API key is configured.
 */
class OrionReasoningEngine : AiReasoningProvider {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun planMission(
        objective: String,
        observedScreen: ObservedScreenState,
        understanding: UiUnderstandingResult,
        config: AiProviderConfig,
        colabNotebookUrl: String
    ): ReasoningPlanResponse {
        // Attempt real configured LLM call if user provided an API key or configured local Ollama/vLLM
        val canCallRemote = !config.apiKey.isNullOrBlank() && config.endpointUrl.startsWith("http")
        val canCallLocal = config.isLocalModel && config.endpointUrl.startsWith("http")

        if (canCallRemote || canCallLocal) {
            val remoteResult = runCatching {
                callConfiguredLlmForPlan(objective, observedScreen, understanding, config, colabNotebookUrl)
            }.getOrNull()
            if (remoteResult != null && remoteResult.steps.isNotEmpty()) {
                return remoteResult
            }
        }

        // Honest deterministic on-device decomposition (never claims cloud LLM if none answered)
        val fallbackSteps = buildDeterministicPlan(objective, colabNotebookUrl)
        val statusNote = when {
            canCallRemote || canCallLocal ->
                "Configured endpoint '${config.displayName}' did not return valid JSON; decomposed mission with On-Device Structured Planner."
            else ->
                "On-Device Planner (${fallbackSteps.size} steps). Add an API key or local Ollama URL in Settings to enable live LLM reasoning."
        }
        return ReasoningPlanResponse(
            reasoningSummary = statusNote,
            steps = fallbackSteps,
            providerUsed = "On-Device Planner",
            usedLiveLlm = false
        )
    }

    override suspend fun decideNextStep(
        objective: String,
        completedStepTitles: List<String>,
        observedScreen: ObservedScreenState,
        understanding: UiUnderstandingResult,
        config: AiProviderConfig
    ): Pair<String, PlannedMissionStep?> {
        val canCallRemote = !config.apiKey.isNullOrBlank() && config.endpointUrl.startsWith("http")
        val canCallLocal = config.isLocalModel && config.endpointUrl.startsWith("http")
        if (!canCallRemote && !canCallLocal) {
            return "Following verified plan via On-Device Execution Controller." to null
        }

        val prompt = buildString {
            appendLine("You are ORION, an Autonomous Android AI Agent.")
            appendLine("Objective: $objective")
            appendLine("Completed steps: ${completedStepTitles.joinToString("; ").ifBlank { "None" }}")
            appendLine("Current app: ${observedScreen.activeAppName} (${observedScreen.activePackage})")
            appendLine("Detected state: ${understanding.stateSummary}")
            appendLine("Visible interactive controls (sanitized, no passwords): ${understanding.availableControlsSummary.take(18).joinToString(", ")}")
            if (understanding.detectedPythonTraceback != null) {
                appendLine("Detected Python traceback: ${understanding.detectedPythonTraceback.take(600)}")
            }
            appendLine("Respond ONLY in JSON: {\"reasoning\":\"...\",\"actionType\":\"CLICK_NODE|INPUT_TEXT|SCROLL_DOWN|LAUNCH_URL|WAIT_AND_OBSERVE|REQUEST_USER_INTERVENTION\",\"targetLabel\":\"...\",\"textPayload\":\"...\",\"expectedPostCondition\":\"...\",\"requiresApproval\":false}")
        }

        val raw = runCatching { executeRawCompletion(prompt, config) }.getOrNull() ?: return (
            "Live reasoning request timed out; continuing deterministic plan." to null
        )

        return parseSingleActionJson(raw)
    }

    private suspend fun callConfiguredLlmForPlan(
        objective: String,
        observedScreen: ObservedScreenState,
        understanding: UiUnderstandingResult,
        config: AiProviderConfig,
        colabNotebookUrl: String
    ): ReasoningPlanResponse? {
        val prompt = buildString {
            appendLine("You are ORION, an Autonomous Android Computer-Use AI Agent.")
            appendLine("Decompose this user objective into a concrete, verifiable Android execution plan.")
            appendLine("Objective: $objective")
            appendLine("Configured Colab URL: ${colabNotebookUrl.ifBlank { "https://colab.research.google.com/" }}")
            appendLine("Current Screen App: ${observedScreen.activeAppName}")
            appendLine("Available Controls: ${understanding.availableControlsSummary.take(15).joinToString(", ")}")
            appendLine("Rules:")
            appendLine("- Never overwrite original weights or silently delete files.")
            appendLine("- Mark authentication, Drive mount, destructive file edits, or runtime resets with riskLevel='APPROVAL_REQUIRED'.")
            appendLine("- Return STRICT JSON only:")
            appendLine("""{"reasoning":"brief summary","steps":[{"title":"...","rationale":"...","actionType":"LAUNCH_URL|LAUNCH_APP|CLICK_NODE|INPUT_TEXT|SCROLL_DOWN|WAIT_AND_OBSERVE|REQUEST_USER_INTERVENTION","targetLabel":"...","textPayload":"...","urlOrPackage":"...","expectedPostCondition":"...","riskLevel":"SAFE_AUTO|APPROVAL_REQUIRED|HUMAN_ONLY","approvalReason":"..."}]}""")
        }

        val rawResponse = executeRawCompletion(prompt, config) ?: return null
        val jsonText = extractJsonObject(rawResponse) ?: return null
        val root = JSONObject(jsonText)
        val reasoning = root.optString("reasoning", "Plan generated by ${config.displayName}.")
        val arr = root.optJSONArray("steps") ?: return null
        val parsedSteps = mutableListOf<PlannedMissionStep>()

        for (i in 0 until arr.length().coerceAtMost(14)) {
            val item = arr.optJSONObject(i) ?: continue
            val actionCode = item.optString("actionType", "WAIT_AND_OBSERVE")
            val actionType = ComputerUseActionType.entries.find { it.code == actionCode }
                ?: ComputerUseActionType.WAIT_AND_OBSERVE
            val riskCode = item.optString("riskLevel", "SAFE_AUTO")
            val riskLevel = when (riskCode.uppercase()) {
                "APPROVAL_REQUIRED" -> ActionRiskLevel.APPROVAL_REQUIRED
                "HUMAN_ONLY" -> ActionRiskLevel.HUMAN_ONLY
                else -> ActionRiskLevel.SAFE_AUTO
            }
            parsedSteps.add(
                PlannedMissionStep(
                    stepOrder = i + 1,
                    title = item.optString("title", "Step ${i + 1}"),
                    rationale = item.optString("rationale", ""),
                    actionType = actionType,
                    targetLabel = item.optString("targetLabel", ""),
                    textPayload = item.optString("textPayload", ""),
                    urlOrPackage = item.optString("urlOrPackage", ""),
                    expectedPostCondition = item.optString("expectedPostCondition", ""),
                    riskLevel = riskLevel,
                    approvalReason = item.optString("approvalReason", "")
                )
            )
        }

        if (parsedSteps.isEmpty()) return null
        return ReasoningPlanResponse(
            reasoningSummary = reasoning,
            steps = parsedSteps,
            providerUsed = "${config.displayName} (${config.modelId})",
            usedLiveLlm = true
        )
    }

    private suspend fun executeRawCompletion(
        prompt: String,
        config: AiProviderConfig
    ): String? = withContext(Dispatchers.IO) {
        val provider = config.providerId.uppercase()
        val request = when (provider) {
            "GEMINI" -> {
                val base = config.endpointUrl.trimEnd('/')
                val url = if (base.contains(":generateContent")) {
                    base
                } else {
                    "https://generativelanguage.googleapis.com/v1beta/models/${config.modelId}:generateContent"
                }
                val body = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", prompt))
                            )
                        )
                    )
                }.toString().toRequestBody(jsonMediaType)
                Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", config.apiKey.orEmpty())
                    .post(body)
                    .build()
            }

            "ANTHROPIC" -> {
                val url = config.endpointUrl.ifBlank { "https://api.anthropic.com/v1/messages" }
                val body = JSONObject().apply {
                    put("model", config.modelId.ifBlank { "claude-3-5-sonnet-latest" })
                    put("max_tokens", 1200)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().put("role", "user").put("content", prompt)
                        )
                    )
                }.toString().toRequestBody(jsonMediaType)
                Request.Builder()
                    .url(url)
                    .addHeader("x-api-key", config.apiKey.orEmpty())
                    .addHeader("anthropic-version", "2023-06-01")
                    .post(body)
                    .build()
            }

            else -> {
                // OpenAI, Ollama (/v1/chat/completions), vLLM, OpenRouter, Custom OpenAI-compatible
                val url = config.endpointUrl.ifBlank { "https://api.openai.com/v1/chat/completions" }
                val body = JSONObject().apply {
                    put("model", config.modelId.ifBlank { "gpt-4o-mini" })
                    put("temperature", 0.1)
                    put(
                        "messages",
                        JSONArray()
                            .put(JSONObject().put("role", "system").put("content", "Return strict JSON only."))
                            .put(JSONObject().put("role", "user").put("content", prompt))
                    )
                }.toString().toRequestBody(jsonMediaType)
                val builder = Request.Builder().url(url).post(body)
                if (!config.apiKey.isNullOrBlank()) {
                    builder.addHeader("Authorization", "Bearer ${config.apiKey}")
                }
                builder.build()
            }
        }

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val raw = response.body?.string().orEmpty()
            extractModelTextFromEnvelope(provider, raw)
        }
    }

    private fun extractModelTextFromEnvelope(provider: String, rawBody: String): String? {
        return try {
            val json = JSONObject(rawBody)
            when (provider) {
                "GEMINI" -> json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")

                "ANTHROPIC" -> json.optJSONArray("content")
                    ?.optJSONObject(0)
                    ?.optString("text")

                else -> json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSingleActionJson(raw: String): Pair<String, PlannedMissionStep?> {
        val jsonText = extractJsonObject(raw) ?: return ("Unstructured LLM reply received." to null)
        return try {
            val obj = JSONObject(jsonText)
            val reasoning = obj.optString("reasoning", "Next action selected by reasoning provider.")
            val actionCode = obj.optString("actionType", "WAIT_AND_OBSERVE")
            val actionType = ComputerUseActionType.entries.find { it.code == actionCode }
                ?: ComputerUseActionType.WAIT_AND_OBSERVE
            val step = PlannedMissionStep(
                stepOrder = 0,
                title = "Adaptive Step: ${actionType.code}",
                rationale = reasoning,
                actionType = actionType,
                targetLabel = obj.optString("targetLabel", ""),
                textPayload = obj.optString("textPayload", ""),
                expectedPostCondition = obj.optString("expectedPostCondition", ""),
                riskLevel = if (obj.optBoolean("requiresApproval", false)) {
                    ActionRiskLevel.APPROVAL_REQUIRED
                } else {
                    ActionRiskLevel.SAFE_AUTO
                }
            )
            reasoning to step
        } catch (_: Exception) {
            "Failed to parse reasoning JSON; retaining verified plan." to null
        }
    }

    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }

    private fun buildDeterministicPlan(
        objective: String,
        colabNotebookUrl: String
    ): List<PlannedMissionStep> {
        val lower = objective.lowercase()
        val steps = mutableListOf<PlannedMissionStep>()

        val urlMatch = Regex("https?://\\S+").find(objective)?.value
        if (lower.contains("colab") || lower.contains("notebook")) {
            val targetUrl = urlMatch ?: colabNotebookUrl.ifBlank { "https://colab.research.google.com/" }
            steps.add(
                PlannedMissionStep(
                    stepOrder = steps.size + 1,
                    title = "Open Google Colab Notebook",
                    rationale = "Launch configured Google Colab workspace in browser.",
                    actionType = ComputerUseActionType.LAUNCH_URL,
                    urlOrPackage = targetUrl,
                    expectedPostCondition = "Colab"
                )
            )
            steps.add(
                PlannedMissionStep(
                    stepOrder = steps.size + 1,
                    title = "Connect Colab Runtime",
                    rationale = "Locate and tap Connect / Reconnect control in Colab toolbar.",
                    actionType = ComputerUseActionType.CLICK_NODE,
                    targetLabel = "Connect",
                    expectedPostCondition = "RAM"
                )
            )
            if (lower.contains("drive") || lower.contains("mount")) {
                steps.add(
                    PlannedMissionStep(
                        stepOrder = steps.size + 1,
                        title = "Authorize Google Drive Mount",
                        rationale = "Drive authorization accesses personal cloud storage and requires explicit user consent.",
                        actionType = ComputerUseActionType.CLICK_NODE,
                        targetLabel = "Connect to Google Drive",
                        expectedPostCondition = "Mounted at /content/drive",
                        riskLevel = ActionRiskLevel.APPROVAL_REQUIRED,
                        approvalReason = "Mounting Google Drive grants notebook access to your Google Drive files."
                    )
                )
            }
            steps.add(
                PlannedMissionStep(
                    stepOrder = steps.size + 1,
                    title = "Observe Output & Verify Hardware",
                    rationale = "Inspect Colab output cells and check for GPU, errors, or tracebacks.",
                    actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
                    expectedPostCondition = "Colab"
                )
            )
            return steps
        }

        if (lower.contains("drive")) {
            steps.add(
                PlannedMissionStep(
                    stepOrder = 1,
                    title = "Open Google Drive",
                    rationale = "Launch Google Drive app or web workspace.",
                    actionType = ComputerUseActionType.LAUNCH_APP,
                    urlOrPackage = "com.google.android.apps.docs",
                    targetLabel = "Drive",
                    expectedPostCondition = "Drive"
                )
            )
            steps.add(
                PlannedMissionStep(
                    stepOrder = 2,
                    title = "Observe Drive Workspace Hierarchy",
                    rationale = "Inspect visible directories and files via Accessibility UI tree.",
                    actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
                    expectedPostCondition = ""
                )
            )
            return steps
        }

        if (urlMatch != null) {
            steps.add(
                PlannedMissionStep(
                    stepOrder = 1,
                    title = "Open Target URL",
                    rationale = "Navigate directly to the requested web destination.",
                    actionType = ComputerUseActionType.LAUNCH_URL,
                    urlOrPackage = urlMatch,
                    expectedPostCondition = ""
                )
            )
            steps.add(
                PlannedMissionStep(
                    stepOrder = 2,
                    title = "Observe & Verify Page Controls",
                    rationale = "Inspect rendered UI hierarchy and check for interactive controls or auth prompts.",
                    actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
                    expectedPostCondition = ""
                )
            )
            return steps
        }

        // General Android computer-use observation & interaction sequence
        steps.add(
            PlannedMissionStep(
                stepOrder = 1,
                title = "Observe Active Screen & UI Hierarchy",
                rationale = "Capture current application state, visible buttons, inputs, and text.",
                actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
                expectedPostCondition = ""
            )
        )
        steps.add(
            PlannedMissionStep(
                stepOrder = 2,
                title = "Inspect Target Controls (Scroll Check)",
                rationale = "Scroll current view if needed to uncover controls matching the objective.",
                actionType = ComputerUseActionType.SCROLL_DOWN,
                expectedPostCondition = ""
            )
        )
        steps.add(
            PlannedMissionStep(
                stepOrder = 3,
                title = "Verify Final Screen State",
                rationale = "Confirm UI transition and report observed elements back to Command Center.",
                actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
                expectedPostCondition = ""
            )
        )
        return steps
    }
}
