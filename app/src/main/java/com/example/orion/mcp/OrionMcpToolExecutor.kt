package com.example.orion.mcp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AuditLogEntity
import com.example.data.local.OrionDao
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.OrionSafetyPolicyEvaluator
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.ActionValidationStatus
import com.example.orion.engines.OrionActionEngine
import com.example.orion.engines.OrionActionValidator
import com.example.orion.engines.OrionObservationEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.vision.OrionVisionStateHolder
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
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
 * Bridges incoming MCP `tools/call` requests from SPIKE, ChatGPT, Claude, or Gemini directly to
 * Android AccessibilityService, MediaProjection Vision, ML Kit OCR, ActionValidator,
 * Autonomy Levels (0-4), Scope Guard, Workflow Controller, and post-action Screen Verification.
 */
class AndroidMcpToolExecutor(
    private val context: Context,
    private val dao: OrionDao?,
    private val auditScope: CoroutineScope? = null,
    private val requireApprovalForSensitive: () -> Boolean = { true },
    private val preserveOriginalWeightsLock: () -> Boolean = { true },
    private val autonomyLevelProvider: () -> AutonomyLevel = {
        AutonomyLevel.fromLevel(OrionMcpStateBus.state.value.autonomyLevel)
    },
    private val toolTimeoutMs: Long = DEFAULT_TOOL_TIMEOUT_MS
) : McpToolHandler {

    private val observationEngine = OrionObservationEngine(context)
    private val understandingEngine = OrionUiUnderstandingEngine()
    private val validator = OrionActionValidator()
    private val actionEngine = OrionActionEngine(context)
    private val verificationEngine = OrionVerificationEngine()
    private val peerAiBridge = OrionPeerAiMcpBridge()
    private val deviceOps = OrionDeviceOperationsExecutor(context)
    private val autonomousWorkflowRunner = OrionAutonomousMcpWorkflowRunner { stepTool, stepArgs, caller ->
        dispatchTool(stepTool, stepArgs, caller)
    }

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
            withTimeoutOrNull(toolTimeoutMs) {
                dispatchTool(toolName, arguments, clientName)
            } ?: errorResult(
                clientName,
                toolName,
                "TIMEOUT: Tool '$toolName' exceeded execution budget (${toolTimeoutMs / 1000}s)."
            )
        } finally {
            OrionMcpStateBus.update { it.copy(activeToolName = null) }
        }
    }

    private suspend fun dispatchTool(
        toolName: String,
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val autonomy = autonomyLevelProvider()
        return when (toolName) {
            "search" -> handleSearch(arguments, clientName)
            "fetch" -> handleFetch(arguments, clientName)
            "observe_screen", "get_screen" -> handleObserveScreen(arguments, clientName)
            "get_accessibility_tree" -> handleGetAccessibilityTree(arguments, clientName)
            "colab_inspect_state" -> handleColabInspect(clientName)
            "get_device_status" -> handleDeviceStatus(clientName)
            "get_installed_apps", "list_installed_apps" -> handleListInstalledApps(arguments, clientName)
            "get_workflow_status" -> handleGetWorkflowStatus(arguments, clientName)
            "execute_workflow" -> handleExecuteWorkflow(arguments, clientName, autonomy)
            "execute_autonomous_workflow_plan" -> autonomousWorkflowRunner.runPlan(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                awaitApproval = { reason, summary ->
                    awaitHumanApproval(clientName, "execute_autonomous_workflow_plan", reason, summary)
                },
                recordAudit = { status, summary ->
                    recordAudit(clientName, "execute_autonomous_workflow_plan", status, summary)
                }
            )
            "communicate_with_peer_ai_mcp" -> handleCommunicateWithPeerAiMcp(arguments, clientName)
            "get_peer_ai_mcp_status" -> handleGetPeerAiMcpStatus(clientName)
            "stop_workflow" -> handleStopWorkflow(arguments, clientName)
            "tap_element", "tap" -> {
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
            "swipe" -> {
                val direction = (arguments["direction"] as? String).orEmpty().lowercase().trim()
                if (direction !in setOf("up", "down", "left", "right")) {
                    errorResult(clientName, toolName, "Invalid direction '$direction'. Must be one of: up, down, left, right.")
                } else {
                    handleValidatedStep(
                        clientName = clientName,
                        toolName = toolName,
                        step = PlannedMissionStep(
                            stepOrder = 1,
                            title = "Swipe $direction",
                            rationale = "MCP swipe from $clientName",
                            actionType = ComputerUseActionType.SWIPE,
                            targetLabel = direction
                        )
                    )
                }
            }
            "swipe_or_scroll" -> {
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
            "open_url" -> handleOpenUrl(arguments, clientName, autonomy)
            "open_app" -> handleOpenApp(arguments, clientName)
            "press_back" -> {
                val (allowed, needsConfirm, policyReason) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
                    autonomyLevel = autonomy,
                    isReadOnlyTool = false,
                    isSensitiveAction = false,
                    toolName = "press_back",
                    targetSummary = "Android Back"
                )
                if (!allowed) return errorResult(clientName, toolName, policyReason)
                if (needsConfirm && !awaitHumanApproval(clientName, toolName, policyReason, "Android Back")) {
                    return errorResult(clientName, toolName, "DENIED BY USER: press_back was not approved.")
                }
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
                val (allowed, needsConfirm, policyReason) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
                    autonomyLevel = autonomy,
                    isReadOnlyTool = false,
                    isSensitiveAction = false,
                    toolName = "navigate_device",
                    targetSummary = nav
                )
                if (!allowed) return errorResult(clientName, toolName, policyReason)
                if (needsConfirm && !awaitHumanApproval(clientName, toolName, policyReason, nav)) {
                    return errorResult(clientName, toolName, "DENIED BY USER: navigate_device($nav) was not approved.")
                }
                val service = OrionAccessibilityStateBus.getActiveService()
                val (globalAction, label) = when (nav) {
                    "home" -> AccessibilityService.GLOBAL_ACTION_HOME to "Home"
                    "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS to "Recents"
                    "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS to "Notifications"
                    "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS to "Quick Settings"
                    "lock_screen" -> {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                            AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN to "Lock Screen"
                        } else {
                            return errorResult(clientName, toolName, "lock_screen requires Android 9+ (API 28).")
                        }
                    }
                    "screenshot" -> {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                            AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT to "Screenshot"
                        } else {
                            return errorResult(clientName, toolName, "screenshot requires Android 9+ (API 28).")
                        }
                    }
                    else -> AccessibilityService.GLOBAL_ACTION_BACK to "Back"
                }
                val ok = service?.executeGlobalNavigation(globalAction, label)?.success == true
                val resultText = if (ok) {
                    "Triggered Android global action: $label."
                } else {
                    "Accessibility service not active — enable ORION Accessibility first."
                }
                recordAudit(clientName, toolName, if (ok) "VERIFIED" else "ERROR", resultText)
                McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to resultText)),
                    isError = !ok
                )
            }
            "double_tap_element" -> {
                val label = listOf("target_text", "text", "label")
                    .firstNotNullOfOrNull { (arguments[it] as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    .orEmpty()
                val step = PlannedMissionStep(
                    stepOrder = 1,
                    title = "Double-tap ${label.ifBlank { "element" }}",
                    rationale = "MCP double_tap_element from $clientName",
                    actionType = ComputerUseActionType.CLICK_NODE,
                    targetLabel = label,
                    targetResourceId = (arguments["resource_id"] as? String).orEmpty().trim(),
                    fallbackX = (arguments["x"] as? Number)?.toFloat(),
                    fallbackY = (arguments["y"] as? Number)?.toFloat()
                )
                val first = handleValidatedStep(clientName, toolName, step)
                if (first.isError) first else {
                    delay(120L)
                    handleValidatedStep(clientName, toolName, step)
                }
            }
            "open_system_settings" -> deviceOps.handleOpenSystemSettings(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "get_device_controls" -> {
                val json = deviceOps.getDeviceControlsJson()
                recordAudit(clientName, toolName, "VERIFIED", "Returned battery, screen, ringer & volume telemetry.")
                McpToolResult(content = listOf(mapOf("type" to "text", "text" to json)), isError = false)
            }
            "set_volume" -> deviceOps.handleSetVolume(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "set_ringer_mode" -> deviceOps.handleSetRingerMode(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "get_clipboard" -> deviceOps.handleGetClipboard(
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "set_clipboard" -> deviceOps.handleSetClipboard(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "share_content" -> deviceOps.handleShareContent(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "set_alarm" -> deviceOps.handleSetAlarm(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "set_timer" -> deviceOps.handleSetTimer(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "open_camera" -> deviceOps.handleOpenCamera(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "open_dialer" -> deviceOps.handleOpenDialer(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "compose_sms" -> deviceOps.handleComposeSms(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "compose_email" -> deviceOps.handleComposeEmail(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "create_calendar_event" -> deviceOps.handleCreateCalendarEvent(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            "open_maps" -> deviceOps.handleOpenMaps(
                arguments = arguments,
                clientName = clientName,
                autonomy = autonomy,
                requireApprovalForSensitive = requireApprovalForSensitive(),
                awaitApproval = { reason, summary -> awaitHumanApproval(clientName, toolName, reason, summary) },
                recordAudit = { caller, tool, status, summary -> recordAudit(caller, tool, status, summary) }
            )
            else -> errorResult(clientName, toolName, "Unknown ORION MCP tool: $toolName")
        }
    }

    override suspend fun readResource(uri: String, clientName: String): Pair<String, String> {
        return when {
            uri == "orion://accessibility/tree" -> {
                val res = handleGetAccessibilityTree(emptyMap(), clientName)
                "application/json" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            uri == "orion://workflow/status" || uri.startsWith("orion://workflow/") -> {
                val wfId = uri.removePrefix("orion://workflow/").takeIf { it != "status" }.orEmpty()
                val res = handleGetWorkflowStatus(mapOf("workflow_id" to wfId), clientName)
                "application/json" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            uri == "orion://colab/state" -> {
                val res = handleColabInspect(clientName)
                "text/plain" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            uri == "orion://device/status" -> {
                val res = handleDeviceStatus(clientName)
                "application/json" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
            uri.startsWith("orion://app/") -> {
                val pkg = uri.removePrefix("orion://app/").trim()
                val installed = queryLaunchableApps(context)
                val match = installed.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }
                val json = """{"package_name":"$pkg","installed":${match != null},"label":"${match?.label ?: pkg}"}"""
                "application/json" to json
            }
            else -> {
                val res = handleObserveScreen(mapOf("include_screenshot" to false), clientName)
                "text/plain" to ((res.content.firstOrNull()?.get("text") as? String).orEmpty())
            }
        }
    }

    private suspend fun handleSearch(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val query = (arguments["query"] as? String).orEmpty().trim()
        val lower = query.lowercase()
        val observed = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val installed = queryLaunchableApps(context)
        val wf = OrionWorkflowRuntimeBus.snapshot.value

        val results = mutableListOf<Map<String, Any>>()

        // 1. Built-in live ORION device context resources
        val builtInResources = listOf(
            Triple("orion://screen/live", "Live Android Screen (${observed.activeAppName})", "screen live ocr ui foreground ${observed.activeAppName} ${observed.activePackage}"),
            Triple("orion://accessibility/tree", "Structured Accessibility UI Tree (${observed.nodes.size} nodes)", "accessibility tree ui nodes buttons coordinates elements"),
            Triple("orion://device/status", "ORION Device & Permission Readiness Status", "device status permissions accessibility vision autonomy mcp"),
            Triple("orion://workflow/status", "Active ORION Workflow (${wf.state}: ${wf.goal.ifBlank { "Idle" }})", "workflow status task progress history ${wf.goal} ${wf.workflowId}"),
            Triple("orion://colab/state", "Google Colab Workspace Inspection", "colab notebook gpu python cuda traceback")
        )
        builtInResources.forEach { (id, title, keywords) ->
            if (lower.isBlank() || keywords.contains(lower, ignoreCase = true) || title.contains(lower, ignoreCase = true)) {
                results.add(linkedMapOf("id" to id, "title" to title, "url" to id))
            }
        }

        // 2. Matching visible non-sensitive UI controls
        if (!observed.sensitiveAuthDetected) {
            observed.nodes
                .filter { it.primaryLabel.isNotBlank() && !it.isPassword }
                .filter { lower.isBlank() || it.primaryLabel.contains(lower, ignoreCase = true) || it.viewIdResourceName.contains(lower, ignoreCase = true) }
                .take(8)
                .forEachIndexed { idx, node ->
                    val id = "orion://ui/$idx/${Uri.encode(node.primaryLabel.take(40))}"
                    results.add(
                        linkedMapOf(
                            "id" to id,
                            "title" to "UI Control: ${node.primaryLabel} (${node.className.substringAfterLast('.')})",
                            "url" to id
                        )
                    )
                }
        }

        // 3. Matching installed launchable apps
        installed
            .filter { lower.isBlank() || it.label.contains(lower, ignoreCase = true) || it.packageName.contains(lower, ignoreCase = true) }
            .take(10)
            .forEach { app ->
                val id = "orion://app/${app.packageName}"
                results.add(
                    linkedMapOf(
                        "id" to id,
                        "title" to "App: ${app.label} (${app.packageName})",
                        "url" to id
                    )
                )
            }

        val boundedResults = results.take(20)
        val moshi = Moshi.Builder().build()
        val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val payload = linkedMapOf<String, Any>("results" to boundedResults)
        val jsonText = moshi.adapter<Map<String, Any>>(mapType).toJson(payload)

        recordAudit(clientName, "search", "VERIFIED", "Query='${query.take(40)}' -> ${boundedResults.size} items")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to jsonText)),
            isError = false,
            structuredContent = payload
        )
    }

    private suspend fun handleFetch(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val rawId = (arguments["id"] as? String).orEmpty().trim()
        if (rawId.isBlank()) {
            return errorResult(clientName, "fetch", "Missing required parameter 'id'.")
        }

        val (title, text, metadata) = when {
            rawId == "orion://screen/live" -> {
                val res = handleObserveScreen(mapOf("include_screenshot" to false), clientName)
                Triple("Live Android Screen", (res.content.firstOrNull()?.get("text") as? String).orEmpty(), mapOf("kind" to "screen_observation"))
            }
            rawId == "orion://accessibility/tree" -> {
                val res = handleGetAccessibilityTree(emptyMap(), clientName)
                Triple("Structured Accessibility UI Tree", (res.content.firstOrNull()?.get("text") as? String).orEmpty(), mapOf("kind" to "accessibility_tree"))
            }
            rawId == "orion://device/status" -> {
                val res = handleDeviceStatus(clientName)
                Triple("ORION Device Status", (res.content.firstOrNull()?.get("text") as? String).orEmpty(), mapOf("kind" to "device_status"))
            }
            rawId == "orion://workflow/status" || rawId.startsWith("orion://workflow/") -> {
                val wfId = rawId.removePrefix("orion://workflow/").takeIf { it != "status" }.orEmpty()
                val res = handleGetWorkflowStatus(mapOf("workflow_id" to wfId), clientName)
                Triple("ORION Workflow Status", (res.content.firstOrNull()?.get("text") as? String).orEmpty(), mapOf("kind" to "workflow_status"))
            }
            rawId == "orion://colab/state" -> {
                val res = handleColabInspect(clientName)
                Triple("Google Colab Workspace", (res.content.firstOrNull()?.get("text") as? String).orEmpty(), mapOf("kind" to "colab_state"))
            }
            rawId.startsWith("orion://app/") -> {
                val pkg = rawId.removePrefix("orion://app/").trim()
                val match = queryLaunchableApps(context).firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }
                val body = if (match != null) {
                    "Installed Android App: ${match.label} (${match.packageName}). Call open_app(app=\"${match.packageName}\") to launch."
                } else {
                    "Package '$pkg' is not currently found among launchable apps on this Android device."
                }
                Triple("Android App: ${match?.label ?: pkg}", body, mapOf("kind" to "installed_app", "package_name" to pkg))
            }
            rawId.startsWith("orion://ui/") -> {
                val decodedLabel = Uri.decode(rawId.substringAfterLast('/'))
                val observed = observationEngine.observeCurrentScreen(requestVisualFrame = false)
                val node = observed.nodes.firstOrNull { !it.isPassword && it.primaryLabel.equals(decodedLabel, ignoreCase = true) }
                val body = if (node != null && !observed.sensitiveAuthDetected) {
                    "UI Control '${node.primaryLabel}' (${node.className}) in ${observed.activeAppName} | resourceId=${node.viewIdResourceName} | clickable=${node.isClickable} | editable=${node.isEditable} | bounds=[${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}]"
                } else {
                    "UI control '$decodedLabel' is no longer visible or screen is currently protected."
                }
                Triple("UI Control: $decodedLabel", body, mapOf("kind" to "ui_control", "app" to observed.activeAppName))
            }
            else -> {
                return errorResult(clientName, "fetch", "Unknown ORION item id '$rawId'. Call `search` first to obtain a valid orion:// id.")
            }
        }

        val payload = linkedMapOf<String, Any>(
            "id" to rawId,
            "title" to title,
            "text" to text,
            "url" to rawId,
            "metadata" to metadata
        )
        val moshi = Moshi.Builder().build()
        val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val jsonText = moshi.adapter<Map<String, Any>>(mapType).toJson(payload)

        recordAudit(clientName, "fetch", "VERIFIED", "Fetched $rawId")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to jsonText)),
            isError = false,
            structuredContent = payload
        )
    }

    private suspend fun awaitHumanApproval(
        clientName: String,
        toolName: String,
        reason: String,
        targetSummary: String
    ): Boolean {
        val approval = OrionMcpStateBus.requestHumanApproval(
            McpPendingApproval(
                callId = UUID.randomUUID().toString(),
                clientName = clientName,
                toolName = toolName,
                reason = reason,
                targetSummary = targetSummary
            )
        )
        val approved = withTimeoutOrNull(45_000L) { approval.await() } == true
        if (!approved) OrionMcpStateBus.resolveHumanApproval(false)
        return approved
    }

    private fun handleGetAccessibilityTree(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val interactiveOnly = (arguments["interactive_only"] as? Boolean) == true
        val maxNodes = ((arguments["max_nodes"] as? Number)?.toInt() ?: 60).coerceIn(1, 120)
        val observed = observationEngine.observeCurrentScreen(requestVisualFrame = false)
        val understood = understandingEngine.understand(observed)
        val lowerText = observed.combinedVisibleText.lowercase()
        val loadingDetected = lowerText.contains("loading") || lowerText.contains("please wait") ||
            observed.nodes.any { it.className.contains("ProgressBar", ignoreCase = true) }
        val permissionDialogDetected = observed.activePackage.contains("permissioncontroller", ignoreCase = true) ||
            (lowerText.contains("allow") && (lowerText.contains("while using the app") || lowerText.contains("don't allow")))
        val errorDetected = understood.detectedCudaError != null ||
            understood.detectedPythonTraceback != null ||
            understood.detectedMissingFileOrModule != null ||
            lowerText.contains("isn't responding") ||
            lowerText.contains("something went wrong")

        val filteredNodes = observed.nodes
            .let { list -> if (interactiveOnly) list.filter { it.isClickable || it.isEditable || it.isScrollable } else list }
            .take(maxNodes)

        fun esc(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")

        val nodesJson = filteredNodes.joinToString(",\n") { node ->
            val confidence = when {
                node.viewIdResourceName.isNotBlank() && node.text.isNotBlank() -> 0.98
                node.text.isNotBlank() || node.contentDescription.isNotBlank() -> 0.92
                node.viewIdResourceName.isNotBlank() -> 0.85
                else -> 0.65
            }
            val safeText = if (node.isPassword || observed.sensitiveAuthDetected) "[REDACTED]" else node.text
            """    {"index":${node.index},"class_name":"${esc(node.className)}","label":"${esc(node.primaryLabel)}","text":"${esc(safeText)}","content_description":"${esc(node.contentDescription)}","resource_id":"${esc(node.viewIdResourceName)}","bounds":[${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}],"center_x":${node.centerX},"center_y":${node.centerY},"clickable":${node.isClickable},"editable":${node.isEditable},"scrollable":${node.isScrollable},"enabled":${node.isEnabled},"confidence":$confidence}"""
        }

        val payload = """
            {
              "foreground_app": "${esc(observed.activeAppName)}",
              "foreground_package": "${esc(observed.activePackage)}",
              "accessibility_connected": ${observed.isAccessibilityConnected},
              "sensitive_auth_detected": ${observed.sensitiveAuthDetected},
              "hierarchy_hash": "${esc(observed.hierarchyHash)}",
              "detected_states": {
                "environment": "${esc(understood.detectedEnvironment)}",
                "loading": $loadingDetected,
                "permission_dialog": $permissionDialogDetected,
                "error_detected": $errorDetected
              },
              "total_nodes": ${observed.nodes.size},
              "returned_nodes": ${filteredNodes.size},
              "nodes": [
            $nodesJson
              ]
            }
        """.trimIndent()

        recordAudit(clientName, "get_accessibility_tree", "VERIFIED", "${observed.activeAppName} (${filteredNodes.size}/${observed.nodes.size} nodes)")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to payload)),
            isError = false
        )
    }

    private suspend fun handleExecuteWorkflow(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel
    ): McpToolResult {
        val goal = (arguments["goal"] as? String).orEmpty().trim()
        if (goal.isBlank()) {
            return errorResult(clientName, "execute_workflow", "Missing required parameter 'goal'.")
        }
        if (!autonomy.allowMultiStepWorkflows || autonomy == AutonomyLevel.LEVEL_0_OBSERVE_ONLY) {
            return errorResult(
                clientName,
                "execute_workflow",
                "BLOCKED by ${autonomy.title}: multi-step workflow execution requires Autonomy Level 1 or higher."
            )
        }
        val sensitive = OrionSafetyPolicyEvaluator.detectSensitiveCategory(goal)
        if (autonomy == AutonomyLevel.LEVEL_1_ASSISTED || sensitive != null) {
            val reason = sensitive?.let { "Workflow goal touches sensitive category (${it.label})." }
                ?: "Approval required under ${autonomy.title} to start workflow."
            if (!awaitHumanApproval(clientName, "execute_workflow", reason, goal.take(80))) {
                return errorResult(clientName, "execute_workflow", "DENIED BY USER: Workflow '$goal' was not approved.")
            }
        }
        val requestedSteps = (arguments["max_steps"] as? Number)?.toInt() ?: autonomy.maxActionsPerWorkflow
        val boundedSteps = requestedSteps.coerceIn(1, autonomy.maxActionsPerWorkflow.coerceAtLeast(1))
        val providerOverride = (arguments["provider"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

        val controller = OrionWorkflowRuntimeBus.getController()
        if (controller == null) {
            return errorResult(
                clientName,
                "execute_workflow",
                "ORION Workflow Orchestrator is not attached yet. Open ORION app once to initialize the workflow runtime."
            )
        }
        val snapshot = controller.startWorkflow(goal, boundedSteps, providerOverride)
        recordAudit(clientName, "execute_workflow", "VERIFIED", "Started ${snapshot.workflowId}: ${goal.take(70)}")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to snapshot.toStatusJson())),
            isError = false
        )
    }

    private fun handleStopWorkflow(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val workflowId = (arguments["workflow_id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val reason = (arguments["reason"] as? String)?.trim()?.ifBlank { "Stopped via MCP stop_workflow by $clientName" }
            ?: "Stopped via MCP stop_workflow by $clientName"
        val controller = OrionWorkflowRuntimeBus.getController()
        val snapshot = if (controller != null) {
            controller.stopWorkflow(workflowId, reason)
        } else {
            val current = OrionWorkflowRuntimeBus.snapshot.value.copy(
                state = "STOPPED",
                updatedAtMs = System.currentTimeMillis(),
                finalResult = reason
            )
            OrionWorkflowRuntimeBus.publish(current)
            current
        }
        recordAudit(clientName, "stop_workflow", "VERIFIED", reason)
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to snapshot.toStatusJson())),
            isError = false
        )
    }

    private fun handleGetWorkflowStatus(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val workflowId = (arguments["workflow_id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val snapshot = OrionWorkflowRuntimeBus.getController()?.getWorkflowStatus(workflowId)
            ?: OrionWorkflowRuntimeBus.snapshot.value
        recordAudit(clientName, "get_workflow_status", "VERIFIED", "State=${snapshot.state} (${snapshot.currentStep}/${snapshot.totalSteps})")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to snapshot.toStatusJson())),
            isError = false
        )
    }

    private suspend fun handleCommunicateWithPeerAiMcp(
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult {
        val action = (arguments["action"] as? String).orEmpty().lowercase().trim().ifBlank { "discover" }
        val configuredState = OrionPeerAiMcpStateBus.state.value
        val targetUrl = (arguments["server_url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: configuredState.serverUrl
        if (targetUrl.isBlank()) {
            return errorResult(
                clientName,
                "communicate_with_peer_ai_mcp",
                "No Peer AI MCP Server URL configured. Pass 'server_url' or configure a Peer AI MCP Server in ORION."
            )
        }
        val vaultToken = runCatching {
            com.example.orion.core.OrionSecureCredentialVault(context)
                .getApiKey(OrionPeerAiMcpBridge.VAULT_PEER_AI_MCP_TOKEN_KEY)
                .orEmpty()
        }.getOrDefault("")

        return when (action) {
            "discover" -> {
                val res = peerAiBridge.connectAndDiscover(
                    rawServerUrl = targetUrl,
                    serverLabel = configuredState.serverName,
                    bearerToken = vaultToken
                )
                res.fold(
                    onSuccess = { st ->
                        val toolsText = st.discoveredTools.joinToString("\n") { "- ${it.name}: ${it.description}" }
                            .ifBlank { "(No tools listed)" }
                        val summary = "Connected to ${st.remoteServerInfo} (${st.protocolVersion}) at ${st.serverUrl}\nDiscovered Tools (${st.discoveredTools.size}):\n$toolsText"
                        recordAudit(clientName, "communicate_with_peer_ai_mcp", "VERIFIED", "Discovered ${st.discoveredTools.size} peer tools")
                        McpToolResult(content = listOf(mapOf("type" to "text", "text" to summary)), isError = false)
                    },
                    onFailure = { err ->
                        errorResult(clientName, "communicate_with_peer_ai_mcp", err.localizedMessage ?: "Peer AI MCP discovery failed.")
                    }
                )
            }
            "call_tool" -> {
                val toolName = (arguments["tool_name"] as? String).orEmpty().trim()
                if (toolName.isBlank()) {
                    return errorResult(clientName, "communicate_with_peer_ai_mcp", "Missing required parameter 'tool_name' for action='call_tool'.")
                }
                @Suppress("UNCHECKED_CAST")
                val toolArgs = arguments["arguments"] as? Map<String, Any?> ?: emptyMap()
                val outcome = peerAiBridge.callPeerTool(
                    rawServerUrl = targetUrl,
                    toolName = toolName,
                    arguments = toolArgs,
                    bearerToken = vaultToken
                )
                if (outcome.ok) {
                    recordAudit(clientName, "communicate_with_peer_ai_mcp", "VERIFIED", "Peer tool $toolName (${outcome.latencyMs}ms)")
                    McpToolResult(content = listOf(mapOf("type" to "text", "text" to outcome.responseText)), isError = false)
                } else {
                    errorResult(clientName, "communicate_with_peer_ai_mcp", outcome.error ?: "Peer tool '$toolName' failed (HTTP ${outcome.httpStatus}).")
                }
            }
            else -> errorResult(clientName, "communicate_with_peer_ai_mcp", "Unsupported action '$action'. Use 'discover' or 'call_tool'.")
        }
    }

    private fun handleGetPeerAiMcpStatus(clientName: String): McpToolResult {
        val st = OrionPeerAiMcpStateBus.state.value
        val moshi = Moshi.Builder().build()
        val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val payload = linkedMapOf<String, Any>(
            "server_name" to st.serverName,
            "server_url" to st.serverUrl,
            "status" to st.status.name,
            "protocol_version" to st.protocolVersion,
            "remote_server_info" to st.remoteServerInfo,
            "discovered_tools" to st.discoveredTools.map { mapOf("name" to it.name, "description" to it.description) },
            "last_message" to st.lastMessage,
            "last_exchange_ms" to st.lastExchangeMs
        )
        val json = moshi.adapter<Map<String, Any>>(mapType).toJson(payload)
        recordAudit(clientName, "get_peer_ai_mcp_status", "VERIFIED", "${st.status.name} (${st.discoveredTools.size} tools)")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to json)),
            isError = false,
            structuredContent = payload
        )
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
        recordAudit(clientName, "get_installed_apps", "VERIFIED", "Returned ${apps.size} launchable apps")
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
        val workflow = OrionWorkflowRuntimeBus.snapshot.value
        val autonomy = autonomyLevelProvider()
        val foregroundPackage = acc.activePackageName
        val foregroundAppLabel = resolveAppLabel(foregroundPackage)
        val statusJson = """
            {
              "server": "${OrionMcpProtocolEngine.SERVER_NAME}",
              "version": "${OrionMcpProtocolEngine.SERVER_VERSION}",
              "accessibility_connected": ${acc.isConnected},
              "live_vision_active": ${vis.isLiveMediaProjectionActive},
              "privacy_shield_active": ${acc.sensitiveAuthDetected},
              "autonomy_level": ${autonomy.level},
              "autonomy_title": "${autonomy.title}",
              "work_scope": "${mcp.scopeMode}",
              "pinned_app_package": "${mcp.targetAppPackage.replace("\"", "'")}",
              "foreground_app": "${foregroundAppLabel.replace("\"", "'")}",
              "foreground_package": "${foregroundPackage.replace("\"", "'")}",
              "active_workflow_id": "${workflow.workflowId}",
              "active_workflow_state": "${workflow.state}",
              "mcp_port": ${mcp.port},
              "total_tool_calls": ${mcp.totalToolCalls},
              "zero_local_chat_history": true
            }
        """.trimIndent()
        recordAudit(clientName, "get_device_status", "VERIFIED", "L${autonomy.level}, Scope=${mcp.scopeMode}, Acc=${acc.isConnected}, Vision=${vis.isLiveMediaProjectionActive}")
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to statusJson)),
            isError = false
        )
    }

    private suspend fun handleOpenUrl(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel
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
        val sensitive = OrionSafetyPolicyEvaluator.detectSensitiveCategory(rawUrl) != null
        val (allowed, needsConfirm, policyReason) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
            autonomyLevel = autonomy,
            isReadOnlyTool = false,
            isSensitiveAction = sensitive,
            toolName = "open_url",
            targetSummary = rawUrl.take(80)
        )
        if (!allowed) return errorResult(clientName, "open_url", policyReason)
        if (needsConfirm && !awaitHumanApproval(clientName, "open_url", policyReason, rawUrl.take(80))) {
            return errorResult(clientName, "open_url", "DENIED BY USER: Opening '$rawUrl' was not approved.")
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
        val autonomy = autonomyLevelProvider()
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
            preserveOriginalWeightsLock = preserveOriginalWeightsLock(),
            autonomyLevel = autonomy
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
                    content = listOf(mapOf("type" to "text", "text" to "CLARIFICATION NEEDED: ${validation.reason} Call observe_screen or get_accessibility_tree first to identify an exact control.")),
                    isError = true
                )
            }
            ActionValidationStatus.REQUIRES_CONFIRMATION -> {
                val mustConfirm = autonomy == AutonomyLevel.LEVEL_1_ASSISTED ||
                    requireApprovalForSensitive() ||
                    before.sensitiveAuthDetected ||
                    OrionSafetyPolicyEvaluator.detectSensitiveCategory("${step.title} ${step.targetLabel} ${step.textPayload}") != null
                if (mustConfirm) {
                    val approved = awaitHumanApproval(
                        clientName = clientName,
                        toolName = toolName,
                        reason = validation.reason,
                        targetSummary = step.targetLabel.ifBlank { step.textPayload.take(60) }
                    )
                    if (!approved) {
                        recordAudit(clientName, toolName, "BLOCKED", "User denied or timed out confirmation: ${validation.reason}")
                        return McpToolResult(
                            content = listOf(mapOf("type" to "text", "text" to "DENIED BY USER: Action '${step.title}' was not approved on device.")),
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
        val redactedSummary = redactSensitiveTokens(summary)
        OrionMcpStateBus.recordToolCall(
            McpToolCallRecord(
                clientName = clientName,
                toolName = toolName,
                summary = redactedSummary,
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
                        summary = "$toolName: $redactedSummary",
                        evidencePayload = "Autonomy=L${autonomyLevelProvider().level} • Zero local chat stored"
                    )
                )
            }
        }
    }

    companion object {
        const val DEFAULT_TOOL_TIMEOUT_MS = 25_000L

        private val SECRET_PATTERNS = listOf(
            Regex("Bearer\\s+[A-Za-z0-9._\\-]{8,}", RegexOption.IGNORE_CASE),
            Regex("orion_mcp_[A-Za-z0-9_\\-]{6,}"),
            Regex("sk-[A-Za-z0-9_\\-]{12,}"),
            Regex("AIza[0-9A-Za-z_\\-]{16,}")
        )

        fun redactSensitiveTokens(input: String): String {
            var out = input
            SECRET_PATTERNS.forEach { regex ->
                out = out.replace(regex, "[REDACTED_TOKEN]")
            }
            return out
        }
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
