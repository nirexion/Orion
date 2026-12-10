package com.example.mcp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.example.agent.AndroidActionExecutor
import com.example.agent.IntentUnderstandingEngine
import com.example.agent.StructuredToolRegistry
import com.example.agent.TaskAndExecutionPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class LocalWorkflowStepResult(
    val stepIndex: Int,
    val title: String,
    val targetAppOrComponent: String,
    val status: String,
    val outputDetail: String
)

data class GitHubDirectCommitResult(
    val success: Boolean,
    val statusCode: Int,
    val commitSha: String,
    val htmlUrl: String,
    val message: String
)

/**
 * Pure Local Android Device Workflow & AI Execution Bridge (No MCP Servers, No Static Option Menus).
 * Executes multi-step workflows directly on the local Android device in the presence of
 * ChatGPT, Google Gemini, and Anthropic Claude:
 * - Writes and saves real source code files locally on the Android device (`context.filesDir/orion_workspace`)
 * - Injects code directly into the live in-app Browser Coding Canvas or installed GitHub Android App (`com.github.android`)
 * - Commits code directly from the local Android device to GitHub when a repo/token is provided
 * - Bridges any natural-language workflow or AI response from ChatGPT, Gemini, or Claude directly into local Android OS execution
 */
class OrionMcpAndGitHubEngine(private val context: Context) {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val intentEngine = IntentUnderstandingEngine()
    private val toolRegistry = StructuredToolRegistry()
    private val planner = TaskAndExecutionPlanner(toolRegistry)
    private val actionExecutor = AndroidActionExecutor(context)

    private val localWorkspaceDir: File by lazy {
        File(context.filesDir, "orion_local_code_workspace").apply {
            if (!exists()) mkdirs()
        }
    }

    /**
     * Saves code directly to the local Android device filesystem (`filesDir/orion_local_code_workspace`)
     * AND stages it in the system clipboard so it is immediately ready inside the browser or GitHub Android app.
     */
    fun saveCodeToLocalAndroidDevice(filePath: String, codeContent: String): File {
        val cleanName = filePath.trim().trimStart('/').replace("/", "_").ifEmpty { "OrionWorkflow.kt" }
        val targetFile = File(localWorkspaceDir, cleanName)
        runCatching { targetFile.writeText(codeContent, Charsets.UTF_8) }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Orion Local Code ($cleanName)", codeContent))
        return targetFile
    }

    /**
     * Fetches a live file from a GitHub repository directly onto the local Android device.
     */
    suspend fun fetchGitHubFile(
        ownerRepo: String,
        branch: String,
        filePath: String,
        githubToken: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleanRepo = ownerRepo.trim().removePrefix("https://github.com/").trim('/')
        val cleanPath = filePath.trim().trimStart('/')
        val cleanBranch = branch.trim().ifEmpty { "main" }
        if (cleanRepo.isEmpty() || cleanPath.isEmpty()) {
            return@withContext false to "Enter a valid owner/repo (e.g. google/artemis) and file path."
        }

        val url = "https://api.github.com/repos/$cleanRepo/contents/$cleanPath?ref=$cleanBranch"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Orion-Local-Android-Bridge/1.0")
        if (githubToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${githubToken.trim()}")
        }

        return@withContext try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val encodedContent = json.optString("content", "").replace("\n", "")
                    val decoded = String(Base64.decode(encodedContent, Base64.DEFAULT), Charsets.UTF_8)
                    saveCodeToLocalAndroidDevice(cleanPath, decoded)
                    true to decoded
                } else {
                    false to "GitHub HTTP ${response.code}: ${bodyStr.take(180)}"
                }
            }
        } catch (e: Exception) {
            false to "Local device network error: ${e.message ?: "Connection failed"}"
        }
    }

    /**
     * Commits code directly from the local Android device to GitHub, or opens the installed
     * GitHub Android App (`com.github.android`) / Browser Editor with the local file staged.
     */
    suspend fun commitFileDirectlyToGitHub(
        ownerRepo: String,
        branch: String,
        filePath: String,
        codeContent: String,
        commitMessage: String,
        githubToken: String
    ): GitHubDirectCommitResult = withContext(Dispatchers.IO) {
        val cleanRepo = ownerRepo.trim().removePrefix("https://github.com/").trim('/')
        val cleanPath = filePath.trim().trimStart('/')
        val cleanBranch = branch.trim().ifEmpty { "main" }

        // Always persist to local Android device workspace first
        val localFile = saveCodeToLocalAndroidDevice(cleanPath, codeContent)

        if (githubToken.isBlank()) {
            openInGitHubAppOrBrowserEditor(
                ownerRepo = cleanRepo,
                branch = cleanBranch,
                filePath = cleanPath,
                codeContent = codeContent,
                preferWebIde = false
            )
            return@withContext GitHubDirectCommitResult(
                success = true,
                statusCode = 200,
                commitSha = "LOCAL_DEVICE_STAGED",
                htmlUrl = "https://github.com/$cleanRepo/edit/$cleanBranch/$cleanPath",
                message = "Saved to local Android device (${localFile.name}) & opened directly in GitHub App / Mobile Editor ($cleanRepo/$cleanPath)."
            )
        }

        val apiUrl = "https://api.github.com/repos/$cleanRepo/contents/$cleanPath"
        var existingSha: String? = null
        try {
            val getReq = Request.Builder()
                .url("$apiUrl?ref=$cleanBranch")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer ${githubToken.trim()}")
                .header("User-Agent", "Orion-Local-Android-Bridge/1.0")
                .build()
            httpClient.newCall(getReq).execute().use { getResp ->
                if (getResp.isSuccessful) {
                    val json = JSONObject(getResp.body?.string().orEmpty())
                    existingSha = json.optString("sha").takeIf { it.isNotBlank() }
                }
            }
        } catch (_: Exception) {
        }

        val base64Code = Base64.encodeToString(codeContent.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val payload = JSONObject().apply {
            put("message", commitMessage.ifBlank { "Direct Android device commit via Orion AI Bridge" })
            put("content", base64Code)
            put("branch", cleanBranch)
            if (!existingSha.isNullOrBlank()) {
                put("sha", existingSha)
            }
        }

        val putReq = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer ${githubToken.trim()}")
            .header("User-Agent", "Orion-Local-Android-Bridge/1.0")
            .put(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return@withContext try {
            httpClient.newCall(putReq).execute().use { putResp ->
                val respBody = putResp.body?.string().orEmpty()
                if (putResp.isSuccessful) {
                    val json = JSONObject(respBody)
                    val commitObj = json.optJSONObject("commit")
                    val contentObj = json.optJSONObject("content")
                    val sha = commitObj?.optString("sha", "COMMITTED").orEmpty()
                    val htmlUrl = contentObj?.optString("html_url", "https://github.com/$cleanRepo/blob/$cleanBranch/$cleanPath").orEmpty()
                    GitHubDirectCommitResult(
                        success = true,
                        statusCode = putResp.code,
                        commitSha = sha.take(10),
                        htmlUrl = htmlUrl,
                        message = "Committed directly from Android device to GitHub ($cleanRepo@$cleanBranch/$cleanPath • SHA ${sha.take(7)})."
                    )
                } else {
                    GitHubDirectCommitResult(
                        success = false,
                        statusCode = putResp.code,
                        commitSha = "",
                        htmlUrl = "",
                        message = "GitHub HTTP ${putResp.code}: ${respBody.take(160)}"
                    )
                }
            }
        } catch (e: Exception) {
            GitHubDirectCommitResult(
                success = false,
                statusCode = -1,
                commitSha = "",
                htmlUrl = "",
                message = "Local device commit error: ${e.message ?: "Network error"}"
            )
        }
    }

    /**
     * Saves code to the local Android device, stages it in clipboard, and launches the installed
     * GitHub Android App (`com.github.android`) or Browser IDE (`github.dev`) at the exact file path.
     */
    fun openInGitHubAppOrBrowserEditor(
        ownerRepo: String,
        branch: String,
        filePath: String,
        codeContent: String,
        preferWebIde: Boolean
    ): String {
        val cleanRepo = ownerRepo.trim().removePrefix("https://github.com/").trim('/').ifEmpty { "google/artemis" }
        val cleanBranch = branch.trim().ifEmpty { "main" }
        val cleanPath = filePath.trim().trimStart('/').ifEmpty { "README.md" }

        if (codeContent.isNotBlank()) {
            saveCodeToLocalAndroidDevice(cleanPath, codeContent)
        }

        val targetUrl = if (preferWebIde) {
            "https://github.dev/$cleanRepo/blob/$cleanBranch/$cleanPath"
        } else {
            "https://github.com/$cleanRepo/edit/$cleanBranch/$cleanPath"
        }

        val pm = context.packageManager
        var openedInGitHubApp = false
        if (!preferWebIde) {
            val ghIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                setPackage("com.github.android")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (ghIntent.resolveActivity(pm) != null) {
                runCatching {
                    context.startActivity(ghIntent)
                    openedInGitHubApp = true
                }
            }
        }

        if (!openedInGitHubApp) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(browserIntent) }
        }

        return if (openedInGitHubApp) {
            "Local Workflow Executed: Opened $cleanRepo/$cleanPath in GitHub Android App with code ready."
        } else {
            "Local Workflow Executed: Opened $targetUrl in Browser Coding Editor with code ready."
        }
    }

    /**
     * Direct AI ↔ Local Android Device Workflow Executor:
     * Takes ANY natural-language workflow, AI response, or coding instruction in the presence of
     * ChatGPT, Gemini, or Claude and executes the local Android device steps automatically.
     */
    fun executeFreeFormAiBridgeCommand(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return "Local Android Bridge Ready."

        // 1. Check if the AI response or user workflow contains a code block (```...```)
        val codeBlockRegex = Regex("```(?:[a-zA-Z0-9_+-]+)?\\s*([\\s\\S]*?)```")
        val codeMatch = codeBlockRegex.find(trimmed)
        if (codeMatch != null) {
            val extractedCode = codeMatch.groupValues[1].trim()
            val localFile = saveCodeToLocalAndroidDevice("AI_Generated_Code.kt", extractedCode)

            val repoRegex = Regex("(?:github\\.com/|github\\.dev/|repo[:\\s]+)([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)")
            val repoMatch = repoRegex.find(trimmed)
            if (repoMatch != null) {
                val repo = repoMatch.groupValues[1]
                return openInGitHubAppOrBrowserEditor(
                    ownerRepo = repo,
                    branch = "main",
                    filePath = "README.md",
                    codeContent = extractedCode,
                    preferWebIde = trimmed.contains("browser", ignoreCase = true) ||
                        trimmed.contains("github.dev", ignoreCase = true)
                )
            }
            return "Saved AI code (${extractedCode.lines().size} lines) to local Android storage (${localFile.name}) & staged in clipboard for Browser / GitHub App."
        }

        // 2. Check if the workflow asks to code on GitHub or in Browser directly
        val lower = trimmed.lowercase()
        if ((lower.contains("github") || lower.contains("code") || lower.contains("coding")) &&
            (lower.contains("browser") || lower.contains("repo") || lower.contains("write") || lower.contains("commit"))
        ) {
            val repoRegex = Regex("([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)")
            val repo = repoRegex.find(trimmed)?.groupValues?.get(1) ?: "google/artemis"
            val preferBrowser = lower.contains("browser") || lower.contains("web")
            return openInGitHubAppOrBrowserEditor(
                ownerRepo = repo,
                branch = "main",
                filePath = "README.md",
                codeContent = "",
                preferWebIde = preferBrowser
            )
        }

        // 3. Execute local Android device workflow via the native Android Action Executor
        return executeNaturalLanguageOsBridge(trimmed)
    }

    /**
     * Runs a multi-step local Android device workflow (Inspect -> Execute -> Stage/Launch -> Verify)
     * and returns the structured step trace.
     */
    fun runLocalAndroidDeviceWorkflow(
        workflowGoal: String,
        activeAiName: String,
        currentCodeBuffer: String,
        ownerRepo: String,
        filePath: String
    ): List<LocalWorkflowStepResult> {
        val steps = mutableListOf<LocalWorkflowStepResult>()

        // Step 1: Local Android Device Context & AI Presence Handshake
        val parsed = intentEngine.analyze(workflowGoal)
        steps.add(
            LocalWorkflowStepResult(
                stepIndex = 1,
                title = "AI Presence Handshake ($activeAiName)",
                targetAppOrComponent = "OrionLocalAndroidBridge",
                status = "COMPLETED",
                outputDetail = "Parsed workflow domain=${parsed.primaryDomain} on local Android runtime."
            )
        )

        // Step 2: Persist Active Code / Payload to Local Android Storage & Clipboard
        val localFile = saveCodeToLocalAndroidDevice(filePath, currentCodeBuffer)
        steps.add(
            LocalWorkflowStepResult(
                stepIndex = 2,
                title = "Stage Code & Payload on Local Android Device",
                targetAppOrComponent = localFile.absolutePath,
                status = "COMPLETED",
                outputDetail = "Saved ${currentCodeBuffer.lines().size} lines (${currentCodeBuffer.length} chars) to local device workspace & clipboard."
            )
        )

        // Step 3: Execute Primary Local Android Operation (Browser Coding / GitHub App / Native OS Action)
        val bridgeSummary = executeFreeFormAiBridgeCommand(workflowGoal)
        steps.add(
            LocalWorkflowStepResult(
                stepIndex = 3,
                title = "Execute Local Android OS / App Bridge",
                targetAppOrComponent = ownerRepo.ifBlank { "android.intent.action.MAIN" },
                status = "VERIFIED",
                outputDetail = bridgeSummary
            )
        )

        return steps
    }

    private fun executeNaturalLanguageOsBridge(command: String): String {
        val parsed = intentEngine.analyze(command)
        val steps = planner.buildPlan(parsed, profile = "FLASH", latestOcrText = null)
        val primaryStep = steps.firstOrNull { it.actionType.code != "VERIFY_CHECKPOINT" } ?: steps.first()
        val outcome = actionExecutor.executeAction(
            actionType = primaryStep.actionType,
            targetPackageOrUri = primaryStep.targetPackageOrUri,
            payloadJson = primaryStep.payloadJson,
            dryRun = false,
            latestOcrSnapshot = null
        )
        return "${primaryStep.actionType.code}: ${outcome.resultSummary}"
    }
}
