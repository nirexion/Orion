package com.example.orion.engine

import android.content.Context
import android.os.Build
import com.example.orion.cloud.OrionDeviceSecurityPolicy
import com.example.orion.mcp.OrionMcpStateBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

/**
 * Central orchestrator for the Orion Android Device Execution Engine.
 *
 * Enforces defense-in-depth before dispatching any command to a controller:
 * 1. Global emergency stop check (local flag + [OrionMcpStateBus] kill switch).
 * 2. Tool allowlist resolution via [AndroidCapabilityMatrix].
 * 3. Android SDK API level compatibility check.
 * 4. Strict [CommandAuthorization] verification (non-blank IDs, verified signature, expiry, scope).
 * 5. Local policy guardrails ([OrionDeviceSecurityPolicy]: denylisted packages, HTTPS-only URLs, self-protection).
 * 6. Explicit user confirmation gate for [ToolRiskTier.T2_CONFIRM_REQUIRED] operations.
 * 7. Per-command timeout + cancellable coroutine job registration + bounded local audit trail.
 */
class DeviceCommandManager(
    context: Context,
    val permissionManager: PermissionManager = PermissionManager(context.applicationContext),
    val deviceStatusController: DeviceStatusController = DeviceStatusController(context.applicationContext),
    val appController: AppController = AppController(context.applicationContext),
    val accessibilityController: AccessibilityController = AccessibilityController(context.applicationContext),
    val screenController: ScreenInteractionController = ScreenInteractionController(
        context.applicationContext,
        accessibilityController
    ),
    val fileController: FileOperationController = FileOperationController(context.applicationContext),
    val resultManager: ExecutionResultManager = ExecutionResultManager(),
    private val confirmationHandler: suspend (DeviceCommand, DeviceToolSpec) -> Boolean = { _, _ -> false },
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
) {
    private val _emergencyStopped = MutableStateFlow(false)
    val emergencyStopped: StateFlow<Boolean> = _emergencyStopped.asStateFlow()

    val resultsHistory: StateFlow<List<ExecutionResult>> = resultManager.resultsHistory
    val activeCommandIds: StateFlow<Set<String>> = resultManager.activeCommandIds

    /**
     * Validates and executes an authorized [DeviceCommand]. Never throws on policy,
     * permission, timeout, or cancellation failures—always returns a structured [ExecutionResult].
     */
    suspend fun execute(command: DeviceCommand): ExecutionResult {
        val startedAt = nowProvider()

        // 1. Emergency stop gate (always highest priority)
        if (_emergencyStopped.value || isGlobalKillSwitchActive()) {
            return record(
                command = command,
                status = ExecutionStatus.EMERGENCY_STOPPED,
                summary = "Execution blocked: Orion emergency stop is active.",
                errorCode = "EMERGENCY_STOP",
                startedAtMs = startedAt,
            )
        }

        // 1.5. Master automation switch & individual tool permission revocation
        if (!isMasterAutomationEnabled()) {
            return record(
                command = command,
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Execution blocked: master automation switch is turned off.",
                errorCode = "AUTOMATION_DISABLED",
                startedAtMs = startedAt,
            )
        }
        if (isToolRevoked(command.tool)) {
            return record(
                command = command,
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Execution blocked: permission for tool '${command.tool}' was revoked by the user.",
                errorCode = "TOOL_REVOKED",
                startedAtMs = startedAt,
            )
        }

        // 2. Allowlisted tool check
        val spec = AndroidCapabilityMatrix.specFor(command.tool) ?: return record(
            command = command,
            status = ExecutionStatus.DENIED_POLICY,
            summary = "Unknown or unsupported device tool: '${command.tool}'.",
            errorCode = "UNKNOWN_TOOL",
            startedAtMs = startedAt,
        )

        // 3. Android OS version restriction check
        if (Build.VERSION.SDK_INT < spec.minApiLevel) {
            return record(
                command = command,
                status = ExecutionStatus.UNSUPPORTED_OS_VERSION,
                summary = "Tool '${spec.name}' requires Android API ${spec.minApiLevel}+ (device is API ${Build.VERSION.SDK_INT}).",
                errorCode = "UNSUPPORTED_OS_VERSION",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        }

        // 4. Authorization proof verification (zero unauthenticated execution)
        if (!command.authorization.isValid(nowMs = nowProvider(), requiredScope = spec.requiredScope)) {
            return record(
                command = command,
                status = ExecutionStatus.DENIED_UNAUTHORIZED,
                summary = "Command '${spec.name}' rejected: missing, unverified, expired, or insufficient authorization scope ('${spec.requiredScope}').",
                errorCode = "UNAUTHORIZED_COMMAND",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        }

        // 5. Additional local policy checks before confirmation/execution
        checkCommandPolicy(command, spec)?.let { violation ->
            return record(
                command = command,
                status = ExecutionStatus.DENIED_POLICY,
                summary = violation.second,
                errorCode = violation.first,
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        }

        // 6. Sensitive (T2) operation confirmation gate
        if (spec.riskTier == ToolRiskTier.T2_CONFIRM_REQUIRED && !command.userConfirmationGranted) {
            val approved = runCatching { confirmationHandler(command, spec) }.getOrDefault(false)
            if (!approved) {
                return record(
                    command = command,
                    status = ExecutionStatus.DENIED_USER,
                    summary = "User confirmation required before executing sensitive tool '${spec.name}'.",
                    errorCode = "USER_CONFIRMATION_REQUIRED",
                    startedAtMs = startedAt,
                    tier = spec.riskTier,
                )
            }
        }

        // Re-check emergency stop after awaiting confirmation
        if (_emergencyStopped.value || isGlobalKillSwitchActive()) {
            return record(
                command = command,
                status = ExecutionStatus.EMERGENCY_STOPPED,
                summary = "Execution aborted: emergency stop engaged while awaiting confirmation.",
                errorCode = "EMERGENCY_STOP",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        }

        // 7. Execute inside bounded timeout with cancellable job tracking
        val clampedTimeout = command.timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        return try {
            coroutineScope {
                val job = coroutineContext[Job]
                if (job != null) {
                    resultManager.registerActiveJob(command.commandId, job)
                }
                val raw = withTimeout(clampedTimeout) {
                    dispatch(command, spec)
                }
                val finalResult = raw.copy(
                    commandId = command.commandId,
                    tool = spec.name,
                    latencyMs = (nowProvider() - startedAt).coerceAtLeast(0L),
                    executedAtMs = nowProvider(),
                    clientName = command.authorization.clientName,
                    tier = spec.riskTier,
                )
                resultManager.recordResult(finalResult)
            }
        } catch (_: TimeoutCancellationException) {
            record(
                command = command,
                status = ExecutionStatus.CANCELLED,
                summary = "Command '${spec.name}' timed out after ${clampedTimeout}ms.",
                errorCode = "TIMEOUT",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        } catch (_: CancellationException) {
            val stoppedByEmergency = _emergencyStopped.value || isGlobalKillSwitchActive()
            record(
                command = command,
                status = if (stoppedByEmergency) ExecutionStatus.EMERGENCY_STOPPED else ExecutionStatus.CANCELLED,
                summary = if (stoppedByEmergency) {
                    "Command '${spec.name}' aborted by emergency stop."
                } else {
                    "Command '${spec.name}' was cancelled."
                },
                errorCode = if (stoppedByEmergency) "EMERGENCY_STOP" else "CANCELLED",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        } catch (err: Throwable) {
            record(
                command = command,
                status = ExecutionStatus.ERROR,
                summary = "Execution error in '${spec.name}': ${err.localizedMessage ?: err::class.simpleName.orEmpty()}",
                errorCode = "EXECUTION_EXCEPTION",
                startedAtMs = startedAt,
                tier = spec.riskTier,
            )
        }
    }

    fun cancelCommand(commandId: String): Boolean = resultManager.cancelCommand(commandId)

    /**
     * Engages global emergency stop immediately, cancelling all active jobs
     * and notifying [OrionMcpStateBus].
     */
    fun emergencyStop(reason: String = "Emergency stop engaged by user"): Int {
        _emergencyStopped.value = true
        runCatching { OrionMcpStateBus.triggerEmergencyStop() }
        return resultManager.cancelAll(reason)
    }

    fun clearEmergencyStop() {
        _emergencyStopped.value = false
        runCatching { OrionMcpStateBus.clearEmergencyStop() }
    }

    /**
     * Returns structured metadata describing supported tools, unsupported operations,
     * and Android OS version restrictions for transparency and capability negotiation.
     */
    fun getCapabilityReport(): Map<String, Any> = mapOf(
        "engine_version" to ENGINE_VERSION,
        "api_level" to Build.VERSION.SDK_INT,
        "emergency_stopped" to (_emergencyStopped.value || isGlobalKillSwitchActive()),
        "supported_tools_count" to AndroidCapabilityMatrix.SUPPORTED_TOOLS.size,
        "supported_tools" to AndroidCapabilityMatrix.SUPPORTED_TOOLS.map { it.name },
        "unsupported_operations" to AndroidCapabilityMatrix.UNSUPPORTED_OPERATIONS.map {
            mapOf("operation" to it.first, "reason" to it.second)
        },
        "permissions" to permissionManager.getStatusReport().toMap(),
    )

    private fun checkCommandPolicy(
        command: DeviceCommand,
        spec: DeviceToolSpec,
    ): Pair<String, String>? {
        val args = command.arguments
        return when (spec.name) {
            "app.launch" -> {
                val pkg = args["package"].orEmpty().ifBlank { args["packageName"].orEmpty() }
                if (pkg.isNotBlank() && OrionDeviceSecurityPolicy.isDenylistedPackage(pkg)) {
                    "DENYLISTED_APP" to "Blocked launching restricted package '$pkg' by Orion security policy."
                } else null
            }
            "app.open_intent" -> {
                val action = args["action"].orEmpty().lowercase().trim()
                val target = args["target"].orEmpty().ifBlank { args["url"].orEmpty() }
                if ((action == "view_url" || action == "open_url") &&
                    !OrionDeviceSecurityPolicy.isAllowedHttpsUrl(target)
                ) {
                    "INVALID_URL" to "Only valid https:// URLs are permitted for '$action'."
                } else null
            }
            else -> null
        }
    }

    private suspend fun dispatch(
        command: DeviceCommand,
        spec: DeviceToolSpec,
    ): ExecutionResult {
        val args = command.arguments
        return when (spec.name) {
            // 1. Device Information
            "device.get_android_version" -> ok(
                spec = spec,
                summary = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}).",
                data = deviceStatusController.getAndroidVersion(),
            )
            "device.get_model" -> ok(
                spec = spec,
                summary = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                data = deviceStatusController.getDeviceModel(),
            )
            "device.get_battery_status" -> {
                val data = deviceStatusController.getBatteryStatus()
                ok(
                    spec = spec,
                    summary = "Battery ${data["battery_percent"]}% (charging=${data["is_charging"]}).",
                    data = data,
                )
            }
            "device.get_network_status" -> {
                val data = deviceStatusController.getNetworkStatus()
                ok(
                    spec = spec,
                    summary = "Network connected=${data["connected"]} (${data["transport"]}).",
                    data = data,
                )
            }
            "device.get_status" -> {
                val data = deviceStatusController.getCombinedStatus()
                ok(
                    spec = spec,
                    summary = "Collected combined device status snapshot.",
                    data = data,
                )
            }

            // 2. Application Operations
            "app.list_launchable" -> {
                val query = args["query"].orEmpty()
                val apps = appController.listLaunchableApps(query)
                ExecutionResult(
                    commandId = command.commandId,
                    tool = spec.name,
                    status = ExecutionStatus.SUCCESS,
                    summary = "Found ${apps.size} launchable app(s) visible under <queries> policy.",
                    data = mapOf("count" to apps.size.toString(), "query" to query),
                    items = apps,
                    tier = spec.riskTier,
                )
            }
            "app.launch" -> {
                val pkg = args["package"].orEmpty().ifBlank { args["packageName"].orEmpty() }
                appController.launchApp(pkg)
            }
            "app.open_intent" -> {
                val action = args["action"].orEmpty()
                val target = args["target"].orEmpty().ifBlank { args["url"].orEmpty() }
                val extras = args.filterKeys { it != "action" && it != "target" && it != "url" }
                appController.openAllowedIntent(action, target, extras)
            }

            // 3. Screen Operations
            "screen.capture_info" -> screenController.captureScreenInfo()
            "screen.read_ui_tree" -> {
                val maxNodes = args["max_nodes"]?.toIntOrNull() ?: 50
                accessibilityController.readVisibleUiTree(maxNodes)
            }
            "screen.tap" -> {
                val queryText = args["text"]?.ifBlank { null } ?: args["query"]?.ifBlank { null }
                val resourceId = args["resource_id"]?.ifBlank { null }
                val x = args["x"]?.toFloatOrNull()
                val y = args["y"]?.toFloatOrNull()
                accessibilityController.tap(queryText = queryText, resourceIdHint = resourceId, x = x, y = y)
            }
            "screen.scroll" -> {
                val direction = args["direction"].orEmpty().ifBlank { "down" }
                accessibilityController.scroll(direction)
            }
            "screen.enter_text" -> {
                val targetHint = args["target"]?.ifBlank { null } ?: args["hint"]?.ifBlank { null }
                val text = args["text"].orEmpty()
                accessibilityController.enterText(targetHint = targetHint, text = text)
            }
            "screen.press_navigation" -> {
                val action = args["action"].orEmpty()
                accessibilityController.pressNavigationAction(action)
            }

            // 4. Scoped File Operations
            "file.list" -> {
                val path = args["path"].orEmpty().ifBlank { args["uri"].orEmpty() }
                if (path.equals("roots", ignoreCase = true)) {
                    val roots = fileController.listAuthorizedRoots()
                    ExecutionResult(
                        commandId = command.commandId,
                        tool = spec.name,
                        status = ExecutionStatus.SUCCESS,
                        summary = "Listed ${roots.size} authorized storage root(s).",
                        data = mapOf("count" to roots.size.toString()),
                        items = roots,
                        tier = spec.riskTier,
                    )
                } else {
                    fileController.listFiles(path)
                }
            }
            "file.read" -> {
                val path = args["path"].orEmpty().ifBlank { args["uri"].orEmpty() }
                val maxBytes = args["max_bytes"]?.toIntOrNull() ?: FileOperationController.MAX_READ_BYTES
                fileController.readFile(path, maxBytes)
            }
            "file.create" -> {
                val directory = args["directory"].orEmpty().ifBlank { args["dir"].orEmpty() }
                val fileName = args["file_name"].orEmpty().ifBlank { args["name"].orEmpty() }
                val content = args["content"].orEmpty()
                val mimeType = args["mime_type"].orEmpty().ifBlank { "text/plain" }
                fileController.createFile(directory, fileName, content, mimeType)
            }
            "file.copy" -> {
                val source = args["source"].orEmpty()
                val destination = args["destination"].orEmpty()
                fileController.copyFile(source, destination)
            }
            "file.move" -> {
                val source = args["source"].orEmpty()
                val destination = args["destination"].orEmpty()
                fileController.moveFile(source, destination)
            }

            // 5. Device / System Operations
            "system.open_settings" -> {
                val page = args["page"].orEmpty()
                permissionManager.openSettingsPage(page)
            }
            "system.open_intent" -> {
                val action = args["action"].orEmpty().lowercase().trim()
                if (action !in ALLOWED_SYSTEM_INTENTS) {
                    ExecutionResult(
                        commandId = command.commandId,
                        tool = spec.name,
                        status = ExecutionStatus.DENIED_POLICY,
                        summary = "Unsupported system intent '$action'. Allowed: ${ALLOWED_SYSTEM_INTENTS.joinToString(", ")}.",
                        errorCode = "INTENT_POLICY_BLOCKED",
                        tier = spec.riskTier,
                    )
                } else {
                    val target = args["target"].orEmpty()
                    val extras = args.filterKeys { it != "action" && it != "target" }
                    appController.openAllowedIntent(action, target, extras)
                        .copy(tool = spec.name)
                }
            }
            "system.get_permissions" -> {
                val report = permissionManager.getStatusReport()
                ok(
                    spec = spec,
                    summary = "Reported live status for all Orion permissions (${report.restrictions.size} active restriction(s)).",
                    data = report.toMap(),
                    items = report.restrictions.map { mapOf("restriction" to it) },
                )
            }

            else -> ExecutionResult(
                commandId = command.commandId,
                tool = spec.name,
                status = ExecutionStatus.DENIED_POLICY,
                summary = "No dispatcher registered for tool '${spec.name}'.",
                errorCode = "UNHANDLED_TOOL",
                tier = spec.riskTier,
            )
        }
    }

    private fun ok(
        spec: DeviceToolSpec,
        summary: String,
        data: Map<String, String> = emptyMap(),
        items: List<Map<String, String>> = emptyList(),
    ) = ExecutionResult(
        commandId = "",
        tool = spec.name,
        status = ExecutionStatus.SUCCESS,
        summary = summary,
        data = data,
        items = items,
        tier = spec.riskTier,
    )

    private fun record(
        command: DeviceCommand,
        status: ExecutionStatus,
        summary: String,
        errorCode: String? = null,
        startedAtMs: Long,
        tier: ToolRiskTier = ToolRiskTier.T0_READ_ONLY,
    ): ExecutionResult = resultManager.recordResult(
        ExecutionResult(
            commandId = command.commandId,
            tool = command.tool,
            status = status,
            summary = summary,
            errorCode = errorCode,
            latencyMs = (nowProvider() - startedAtMs).coerceAtLeast(0L),
            executedAtMs = nowProvider(),
            clientName = command.authorization.clientName,
            tier = tier,
        )
    )

    private fun isGlobalKillSwitchActive(): Boolean =
        runCatching { OrionMcpStateBus.state.value.emergencyStopped }.getOrDefault(false)

    private fun isMasterAutomationEnabled(): Boolean =
        runCatching { OrionMcpStateBus.state.value.masterAutomationEnabled }.getOrDefault(true)

    private fun isToolRevoked(toolName: String): Boolean =
        runCatching { toolName in OrionMcpStateBus.state.value.revokedTools }.getOrDefault(false)

    companion object {
        const val ENGINE_VERSION = "1.0.0"
        private const val MIN_TIMEOUT_MS = 1_000L
        private const val MAX_TIMEOUT_MS = 120_000L
        private val ALLOWED_SYSTEM_INTENTS = setOf(
            "set_alarm",
            "set_timer",
            "calendar_insert",
            "camera",
            "share_text",
        )
    }
}
