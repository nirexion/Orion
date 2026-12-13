package com.example.orion.mcp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AuditLogEntity
import com.example.data.local.OrionDao
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.ActionValidationStatus
import com.example.orion.engines.OrionActionEngine
import com.example.orion.engines.OrionActionValidator
import com.example.orion.engines.OrionObservationEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.vision.OrionVisionStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class InstalledLaunchableApp(
    val label: String,
    val packageName: String
)

/**
 * Real Android MCP Tool Executor.
 * Bridges incoming MCP `tools/call` requests from ChatGPT, Claude, or Gemini directly to
 * Android AccessibilityService, MediaProjection Vision, ML Kit OCR, ActionValidator,
 * Scope Guard (Entire Screen vs Selected App), and post-action Screen Verification.
 * Zero AI API keys and zero local chat storage.
 */
class AndroidMcpToolExecutor(
    private val context: Context,
    private val dao: OrionDao?,
    private val auditScope: CoroutineScope? = null,
    private val requireApprovalForSensitive: () -> Boolean = { false },
    private val preserveOriginalWeightsLock: () -> Boolean = { true }
) : McpToolHandler {

    private val observationEngine = OrionObservationEngine(context)
    private val understandingEngine = OrionUiUnderstandingEngine()
    private val validator = OrionActionValidator()
    private val actionEngine = OrionActionEngine(context)
    private val verificationEngine = OrionVerificationEngine()

    override suspend fun executeTool(
        toolName: String,
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        OrionMcpStateBus.update {
            it.copy(
                activeToolName = toolName,
                lastConnectedClient = clientName
            )
        }
        return try {
            when (toolName) {
                "get_screen", "observe_screen" -> handleObserveScreen(arguments, clientName)
                "colab_inspect_state" -> handleColabInspect(clientName)
                "get_device_status" -> handleDeviceStatus(clientName)
                "list_installed_apps" -> handleListInstalledApps(arguments, clientName)
                "tap", "tap_element" -> {
                    val label = listOf("target_text", "text", "label")
                        .firstNotNullOfOrNull { (arguments[it] as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                        .orEmpty()
                    handleValidatedStep(
                        clientName = clientName,
                        toolName = toolName,
                        step = PlannedMissionStep(
                            stepOrder = 1,
                            title = "Tap ${label.ifBlank { "element" }}",
                            rationale = "MCP $toolName from $clientName",
                            actionType = ComputerUseActionType.CLICK_NODE,
                            targetLabel = label,
                            targetResourceId = (arguments["resource_id"] as? String).orEmpty().trim(),
                            fallbackX = (arguments["x"] as? Number)?.toFloat(),
                            fallbackY = (arguments["y"] as? Number)?.toFloat(),
                            expectedPostCondition = (arguments["expected_change"] as? String).orEmpty().trim()
                        )
                    )
                }
                "long_press_element" -> handleValidatedStep(
                    clientName = clientName,
                    toolName = toolName,
                    step = PlannedMissionStep(
                        stepOrder = 1,
                        title = "Long-press ${(arguments["target_text"] as? String).orEmpty().ifBlank { "element" }}",
                        rationale = "MCP long_press_element from $clientName",
                        actionType = ComputerUseActionType.LONG_PRESS,
                        targetLabel = (arguments["target_text"] as? String).orEmpty().trim(),
                        targetResourceId = (arguments["resource_id"] as? String).orEmpty().trim(),
                        fallbackX = (arguments["x"] as? Number)?.toFloat(),
                        fallbackY = (arguments["y"] as? Number)?.toFloat()
                    )
                )
                "type_text" -> {
                    val text = (arguments["text"] as? String).orEmpty()
                    val field = ((arguments["target_field"] as? String)
                        ?: (arguments["field"] as? String)).orEmpty().trim()
                    val usePaste = (arguments["use_clipboard_paste"] as? Boolean) == true || text.contains('\n')
                    if (text.isBlank()) {
                        errorResult(clientName, toolName, "Parameter 'text' cannot be empty.")
                    } else {
                        handleValidatedStep(
                            clientName = clientName,
                            toolName = toolName,
                            step = PlannedMissionStep(
                                stepOrder = 1,
                                title = if (usePaste) "Paste text/code" else "Type text",
                                rationale = "MCP type_text from $clientName",
                                actionType = if (usePaste) {
                                    ComputerUseActionType.COPY_AND_PROMPT_PASTE
                                } else {
                                    ComputerUseActionType.INPUT_TEXT
                                },
                                targetLabel = field,
                                textPayload = text
                            )
                        )
                    }
                }
                "swipe", "swipe_or_scroll" -> {
                    val direction = (arguments["direction"] as? String).orEmpty().lowercase().trim()
                    val actionType = when (direction) {
                        "up" -> ComputerUseActionType.SCROLL_UP
                        "left", "right" -> ComputerUseActionType.SWIPE
                        else -> ComputerUseActionType.SCROLL_DOWN
                    }
                    handleValidatedStep(
                        clientName = clientName,
                        toolName = toolName,
                        step = PlannedMissionStep(
                            stepOrder = 1,
                            title = "Scroll/Swipe ${direction.ifBlank { "down" }}",
                            rationale = "MCP $toolName from $clientName",
                            actionType = actionType,
                            targetLabel = direction.ifBlank { "down" }
                        )
                    )
                }
                "open_url" -> handleOpenUrl(arguments, clientName)
                "open_app" -> handleOpenApp(arguments, clientName)
                "press_back" -> {
                    val service = OrionAccessibilityStateBus.getActiveService()
                    val ok = service?.executeGlobalNavigation(
                        AccessibilityService.GLOBAL_ACTION_BACK,
                        "Back"
                    )?.success == true
                    val resultText = if (ok) {
                        "Triggered Android Back navigation."
                    } else {
                        "Accessibility service not active — enable ORION Accessibility first."
                    }
                    recordAudit(clientName, toolName, if (ok) "VERIFIED" else "ERROR", resultText)
                    McpToolResult(
                        content = listOf(mapOf("type" to "text", "text" to resultText)),
                        isError = !ok
                    )
                }
                "navigate_device" -> {
                    val nav = (arguments["action"] as? String).orEmpty().lowercase().trim()
                    val service = OrionAccessibilityStateBus.getActiveService()
                    val resultText = when (nav) {
                        "home" -> {
                            val ok = service?.executeGlobalNavigation(
                                AccessibilityService.GLOBAL_ACTION_HOME,
                                "Home"
                            )?.success == true
                            if (ok) "Navigated to Android Home screen." else "Accessibility service not active — enable ORION Accessibility first."
                        }
                        "recents" -> {
                            val ok = service?.executeGlobalNavigation(
                                AccessibilityService.GLOBAL_ACTION_RECENTS,
                                "Recents"
                            )?.success == true
                            if (ok) "Opened Android Recent Apps." else "Accessibility service not active — enable ORION Accessibility first."
                        }
                        else -> {
                            val ok = service?.executeGlobalNavigation(
                                AccessibilityService.GLOBAL_ACTION_BACK,
                                "Back"
                            )?.success == true
                            if (ok) "Triggered Android Back navigation." else "Accessibility service not active — enable ORION Accessibility first."
                        }
                    }
                    val ok = !resultText.contains("not active")
                    recordAudit(clientName, toolName, if (ok) "VERIFIED" else "ERROR", resultText)
                    McpToolResult(
                        content = listOf(mapOf("type" to "text", "text" to resultText)),
                        isError = !ok
                    )
                }
                else -> errorResult(clientName, toolName, "Unknown ORION MCP tool: $toolName")
            }
        } finally {
            OrionMcpStateBus.update { it.copy(activeToolName = null) }
        }
    }

    override suspend fun readResource(uri: String, clientName: String): Pair<String, String> {
        return when (uri) {
            "orion://colab/state" -> {
                val res = handleColabInspect(clientName)
                "text/plain" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            "orion://device/status" -> {
                val res = handleDeviceStatus(clientName)
                "application/json" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            else -> {
                val res = handleObserveScreen(mapOf("include_screenshot" to false), clientName)
                "text/plain" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
        }
    }

    private fun handleListInstalledApps(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val filter = (arguments["filter"] as? String).orEmpty().trim().lowercase()
        val apps = queryLaunchableApps(context).let { all ->
            if (filter.isEmpty()) all else all.filter {
                it.label.lowercase().contains(filter) || it.packageName.lowercase().contains(filter)
            }
        }
        val state = OrionMcpStateBus.state.value
        val text = buildString {
            appendLine("Installed Launchable Android Apps (${apps.size}):")
            if (state.isAppScoped) {
                appendLine("NOTE: Device owner pinned work scope to ${state.scopeDisplayLabel} (${state.targetAppPackage}).")
            }
            apps.take(60).forEach { app ->
                appendLine("- ${app.label} (${app.packageName})")
            }
        }
        recordAudit(clientName, "list_installed_apps", "VERIFIED", "Returned ${apps.size} launchable apps")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to text)),
            isError = false
        )
    }

    private suspend fun handleObserveScreen(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val includeScreenshot = (arguments["include_screenshot"] as? Boolean) ?: true
        if (includeScreenshot && OrionVisionStateHolder.state.value.isLiveMediaProjectionActive) {
            OrionVisionStateHolder.requestSingleCaptureFrame()
            delay(380L)
        }
        val observed = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val understood = understandingEngine.understand(observed)
        val mcpState = OrionMcpStateBus.state.value

        val summaryText = buildString {
            appendLine("Active App: ${observed.activeAppName} (${observed.activePackage})")
            appendLine("Work Scope: ${mcpState.scopeDisplayLabel}")
            appendLine("Detected Environment: ${understood.detectedEnvironment}")
            appendLine("Accessibility Active: ${observed.isAccessibilityConnected} | Live Vision Active: ${observed.isMediaProjectionActive}")
            if (observed.sensitiveAuthDetected) {
                appendLine("PRIVACY SHIELD: Sensitive password/MFA/OAuth screen detected — screenshot & input values redacted.")
            }
            understood.detectedGpuInfo?.let { appendLine("Detected GPU/Hardware: $it") }
            val err = understood.detectedCudaError
                ?: understood.detectedVocabOrTensorMismatch
                ?: understood.detectedMissingFileOrModule
                ?: understood.detectedPythonTraceback
            if (!err.isNullOrBlank()) {
                appendLine("DETECTED ERROR ON SCREEN: $err")
            }
            appendLine("Visible Interactive Controls:")
            if (understood.availableControlsSummary.isEmpty()) {
                appendLine("  (None reported — ensure ORION Accessibility Service is enabled)")
            } else {
                understood.availableControlsSummary.take(30).forEach { appendLine("  - $it") }
            }
            if (observed.ocrText.isNotBlank() && !observed.sensitiveAuthDetected) {
                appendLine("OCR Text:")
                appendLine(observed.ocrText.take(1800))
            }
        }

        val contentBlocks = mutableListOf<Map<String, Any>>(
            mapOf("type" to "text", "text" to summaryText)
        )
        if (includeScreenshot && !observed.sensitiveAuthDetected) {
            val jpegBase64 = OrionVisionStateHolder.consumeScreenshotBase64ForAiTransmission()
            if (!jpegBase64.isNullOrBlank()) {
                contentBlocks.add(
                    mapOf(
                        "type" to "image",
                        "data" to jpegBase64,
                        "mimeType" to "image/jpeg"
                    )
                )
            }
        }

        recordAudit(
            clientName = clientName,
            toolName = "observe_screen",
            status = "VERIFIED",
            summary = "Observed ${observed.activeAppName} (${understood.availableControlsSummary.size} controls)"
        )
        return McpToolResult(content = contentBlocks, isError = false)
    }

    private suspend fun handleColabInspect(clientName: String): McpToolResult {
        val observed = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val understood = understandingEngine.understand(observed)
        val text = buildString {
            appendLine("Google Colab Inspection Report")
            appendLine("Foreground App: ${observed.activeAppName} (${observed.activePackage})")
            appendLine("Environment: ${understood.detectedEnvironment}")
            appendLine("GPU / Runtime Info: ${understood.detectedGpuInfo ?: "Not detected on current viewport"}")
            appendLine("CUDA Error: ${understood.detectedCudaError ?: "None"}")
            appendLine("Python Traceback: ${understood.detectedPythonTraceback ?: "None"}")
            appendLine("Missing File/Module: ${understood.detectedMissingFileOrModule ?: "None"}")
            appendLine("Visible Controls (${understood.availableControlsSummary.size}):")
            understood.availableControlsSummary.take(24).forEach { appendLine("  - $it") }
        }
        recordAudit(clientName, "colab_inspect_state", "VERIFIED", understood.detectedEnvironment)
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to text)),
            isError = false
        )
    }

    private fun handleDeviceStatus(clientName: String): McpToolResult {
        val acc = OrionAccessibilityStateBus.snapshot.value
        val vis = OrionVisionStateHolder.state.value
        val mcp = OrionMcpStateBus.state.value
        val foregroundPackage = acc.activePackageName
        val foregroundAppLabel = resolveAppLabel(foregroundPackage)
        val statusJson = """
            {
              "server": "${OrionMcpProtocolEngine.SERVER_NAME}",
              "version": "${OrionMcpProtocolEngine.SERVER_VERSION}",
              "accessibility_connected": ${acc.isConnected},
              "live_vision_active": ${vis.isLiveMediaProjectionActive},
              "privacy_shield_active": ${acc.sensitiveAuthDetected},
              "work_scope": "${mcp.scopeMode}",
              "pinned_app_package": "${mcp.targetAppPackage.replace("\"", "'")}",
              "foreground_app": "${foregroundAppLabel.replace("\"", "'")}",
              "foreground_package": "${foregroundPackage.replace("\"", "'")}",
              "mcp_port": ${mcp.port},
              "total_tool_calls": ${mcp.totalToolCalls},
              "zero_local_chat_history": true,
              "requires_ai_api_key": false
            }
        """.trimIndent()
        recordAudit(clientName, "get_device_status", "VERIFIED", "Scope=${mcp.scopeMode}, Acc=${acc.isConnected}, Vision=${vis.isLiveMediaProjectionActive}")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to statusJson)),
            isError = false
        )
    }

    private suspend fun handleOpenUrl(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val rawUrl = (arguments["url"] as? String).orEmpty().trim()
        val parsed = runCatching { Uri.parse(rawUrl) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase().orEmpty()
        if (parsed == null || (scheme != "https" && scheme != "http")) {
            return errorResult(
                clientName,
                "open_url",
                "Blocked: only http:// or https:// URLs are allowed (received '$rawUrl')."
            )
        }
        val launched = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            return errorResult(clientName, "open_url", "Android could not resolve a browser for $rawUrl.")
        }
        delay(900L)
        val after = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val summary = "Opened $rawUrl -> foreground app is now ${after.activeAppName} (${after.activePackage})."
        recordAudit(clientName, "open_url", "VERIFIED", summary)
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to summary)),
            isError = false
        )
    }

    private suspend fun handleOpenApp(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val rawTarget = listOf("package_name", "app", "app_name", "name")
            .firstNotNullOfOrNull { (arguments[it] as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        if (rawTarget.isBlank()) {
            return errorResult(clientName, "open_app", "Missing 'app' or 'package_name' parameter.")
        }
        val installed = queryLaunchableApps(context)
        val resolvedPackage = resolveAppPackageName(rawTarget, installed)
        val mcpState = OrionMcpStateBus.state.value
        if (mcpState.isAppScoped) {
            val matchesPinned = resolvedPackage.equals(mcpState.targetAppPackage, ignoreCase = true) ||
                rawTarget.equals(mcpState.targetAppPackage, ignoreCase = true) ||
                rawTarget.equals(mcpState.targetAppLabel, ignoreCase = true) ||
                mcpState.targetAppLabel.contains(rawTarget, ignoreCase = true)
            if (!matchesPinned) {
                return errorResult(
                    clientName,
                    "open_app",
                    "SCOPE_BLOCKED: User pinned ORION to '${mcpState.targetAppLabel}' (${mcpState.targetAppPackage}). Switch to Entire Screen in ORION to open '$rawTarget'."
                )
            }
        }
        return handleValidatedStep(
            clientName = clientName,
            toolName = "open_app",
            step = PlannedMissionStep(
                stepOrder = 1,
                title = "Open $rawTarget",
                rationale = "MCP open_app from $clientName",
                actionType = ComputerUseActionType.LAUNCH_APP,
                targetLabel = rawTarget,
                urlOrPackage = resolvedPackage,
                riskLevel = ActionRiskLevel.SAFE_AUTO
            )
        )
    }

    private suspend fun handleValidatedStep(
        clientName: String,
        toolName: String,
        step: PlannedMissionStep
    ): McpToolResult {
        val mcpState = OrionMcpStateBus.state.value
        val before = observationEngine.observeCurrentScreen(requestVisualFrame = false)

        // Enforce Selected-App Work Scope when user pinned a specific app
        if (mcpState.isAppScoped && step.actionType != ComputerUseActionType.LAUNCH_APP) {
            val scopeError = checkScopeViolation(
                scopeMode = mcpState.scopeMode,
                pinnedPackage = mcpState.targetAppPackage,
                pinnedLabel = mcpState.targetAppLabel,
                activePackage = before.activePackage
            )
            if (scopeError != null) {
                recordAudit(clientName, toolName, "BLOCKED", scopeError)
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to scopeError)),
                    isError = true
                )
            }
        }

        val validation = validator.validate(
            step = step,
            observed = before,
            preserveOriginalWeightsLock = preserveOriginalWeightsLock()
        )

        when (validation.status) {
            ActionValidationStatus.UNSUPPORTED -> {
                recordAudit(clientName, toolName, "BLOCKED", validation.reason)
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "UNSUPPORTED/BLOCKED: ${validation.reason}")),
                    isError = true
                )
            }
            ActionValidationStatus.NEEDS_CLARIFICATION -> {
                recordAudit(clientName, toolName, "BLOCKED", validation.reason)
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "CLARIFICATION NEEDED: ${validation.reason} Call observe_screen first to identify an exact control.")),
                    isError = true
                )
            }
            ActionValidationStatus.REQUIRES_CONFIRMATION -> {
                if (requireApprovalForSensitive()) {
                    val approval = OrionMcpStateBus.requestHumanApproval(
                        McpPendingApproval(
                            callId = UUID.randomUUID().toString(),
                            clientName = clientName,
                            toolName = toolName,
                            reason = validation.reason,
                            targetSummary = step.targetLabel.ifBlank { step.textPayload.take(60) }
                        )
                    )
                    val approved = withTimeoutOrNull(45_000L) { approval.await() } == true
                    if (!approved) {
                        OrionMcpStateBus.resolveHumanApproval(false)
                        recordAudit(clientName, toolName, "BLOCKED", "User denied or timed out sensitive action: ${validation.reason}")
                        return McpToolResult(
                            content = listOf(mapOf("type" to "text", "text" to "DENIED BY USER: Sensitive action '${step.title}' was not approved on device.")),
                            isError = true
                        )
                    }
                }
            }
            ActionValidationStatus.VALID_AUTO -> Unit
        }

        val execResult = actionEngine.execute(step)
        delay(650L)
        val after = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val afterUnderstanding = understandingEngine.understand(after)
        val verification = verificationEngine.verify(
            step = step,
            actionResult = execResult,
            before = before,
            after = after,
            afterUnderstanding = afterUnderstanding
        )

        val status = if (verification.verified) "VERIFIED" else "ERROR"
        val report = buildString {
            appendLine("Action Executed: ${execResult.executed} (${execResult.methodUsed})")
            appendLine("Outcome: ${execResult.outcomeSummary}")
            appendLine("Verified: ${verification.verified} | Screen Changed: ${verification.screenChanged}")
            appendLine("Evidence: ${verification.evidenceSummary}")
            appendLine("Current Foreground App: ${after.activeAppName} (${after.activePackage})")
            verification.failureDiagnosis?.let { appendLine("Diagnosis: $it") }
        }
        recordAudit(clientName, toolName, status, "${step.title} -> ${verification.evidenceSummary}")

        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to report)),
            isError = !execResult.executed
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        if (packageName.isBlank()) return "Unknown"
        return runCatching {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(appInfo)?.toString()?.trim().orEmpty()
                .ifBlank { packageName }
        }.getOrDefault(packageName)
    }

    private fun errorResult(clientName: String, toolName: String, message: String): McpToolResult {
        recordAudit(clientName, toolName, "ERROR", message)
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to message)),
            isError = true
        )
    }

    private fun recordAudit(clientName: String, toolName: String, status: String, summary: String) {
        OrionMcpStateBus.recordToolCall(
            McpToolCallRecord(
                clientName = clientName,
                toolName = toolName,
                summary = summary,
                status = status
            )
        )
        val targetDao = dao ?: return
        val scope = auditScope ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                targetDao.insertAuditLog(
                    AuditLogEntity(
                        taskId = 0L,
                        stepOrder = OrionMcpStateBus.state.value.totalToolCalls,
                        componentName = "MCP ($clientName)",
                        eventType = "MCP_$status",
                        summary = "$toolName: $summary",
                        evidencePayload = "Zero AI API key • Zero local chat stored"
                    )
                )
            }
        }
    }

    companion object {
        /**
         * Pure helper for checking Selected-App scope enforcement (unit-tested directly on JVM).
         */
        fun checkScopeViolation(
            scopeMode: String,
            pinnedPackage: String,
            pinnedLabel: String,
            activePackage: String
        ): String? {
            if (scopeMode != "SELECTED_APP" || pinnedPackage.isBlank()) return null
            if (activePackage.equals(pinnedPackage, ignoreCase = true)) return null
            val display = pinnedLabel.ifBlank { pinnedPackage }
            return "SCOPE_BLOCKED: ORION is pinned to '$display' ($pinnedPackage), but foreground app is '$activePackage'. Call open_app('$pinnedPackage') first or switch ORION to Entire Screen."
        }

        private val KNOWN_APP_PACKAGES = mapOf(
            "instagram" to "com.instagram.android",
            "chrome" to "com.android.chrome",
            "google chrome" to "com.android.chrome",
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "gmail" to "com.google.android.gm",
            "drive" to "com.google.android.apps.docs",
            "google drive" to "com.google.android.apps.docs",
            "github" to "com.github.android",
            "settings" to "com.android.settings",
            "termux" to "com.termux",
            "telegram" to "org.telegram.messenger",
            "x" to "com.twitter.android",
            "twitter" to "com.twitter.android",
            "chatgpt" to "com.openai.chatgpt",
            "claude" to "com.anthropic.claude",
            "gemini" to "com.google.android.apps.bard"
        )

        /**
         * Resolves a human app name (e.g., "Instagram") or package name to the exact Android package.
         */
        fun resolveAppPackageName(
            query: String,
            installedApps: List<InstalledLaunchableApp>
        ): String {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return trimmed
            // 1. Exact package match among installed apps
            installedApps.firstOrNull { it.packageName.equals(trimmed, ignoreCase = true) }?.let {
                return it.packageName
            }
            // 2. Exact display-name match among installed apps
            installedApps.firstOrNull { it.label.equals(trimmed, ignoreCase = true) }?.let {
                return it.packageName
            }
            // 3. Partial label or package match among installed apps
            installedApps.firstOrNull {
                it.label.contains(trimmed, ignoreCase = true) ||
                    it.packageName.contains(trimmed, ignoreCase = true)
            }?.let {
                return it.packageName
            }
            // 4. Known popular Android package fallback (e.g., Instagram -> com.instagram.android)
            KNOWN_APP_PACKAGES[trimmed.lowercase()]?.let { return it }
            return trimmed
        }

        fun queryLaunchableApps(context: Context): List<InstalledLaunchableApp> {
            return runCatching {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                pm.queryIntentActivities(intent, 0)
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == context.packageName) return@mapNotNull null
                        val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                        InstalledLaunchableApp(label = label, packageName = pkg)
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        }
    }
}
