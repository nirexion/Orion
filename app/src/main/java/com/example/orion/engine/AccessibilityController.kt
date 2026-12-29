package com.example.orion.engine

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import com.example.orion.accessibility.OrionAccessibilityService
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.cloud.OrionDeviceSecurityPolicy

/**
 * Safe wrapper around the real [OrionAccessibilityService].
 * Enforces foreground app denylist, self-protection, password-field blocking,
 * and clear OS-version checks before executing any accessibility operation.
 */
class AccessibilityController(private val context: Context) {

    fun isEnabledInSettings(): Boolean =
        runCatching { OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context) }.getOrDefault(false)

    fun isConnected(): Boolean = OrionAccessibilityStateBus.getActiveService() != null

    fun readVisibleUiTree(maxNodes: Int = 50): ExecutionResult {
        val service = OrionAccessibilityStateBus.getActiveService()
            ?: return accessibilityUnavailable("screen.read_ui_tree", ToolRiskTier.T0_READ_ONLY)

        val snap = service.refreshHierarchySnapshot(force = true)
        val fg = snap.activePackageName
        if (fg.equals("com.nirexion.orion", ignoreCase = true)) {
            // Allow reading metadata without exposing interactive automation
            return ExecutionResult(
                commandId = "ui_tree",
                tool = "screen.read_ui_tree",
                status = ExecutionStatus.SUCCESS,
                summary = "Orion is in foreground — interaction blocked by self-protection.",
                data = mapOf(
                    "active_package" to fg,
                    "self_protected" to "true",
                    "sensitive_auth_detected" to snap.sensitiveAuthDetected.toString(),
                    "node_count" to "0",
                ),
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
        if (fg.isNotBlank() && OrionDeviceSecurityPolicy.isDenylistedPackage(fg)) {
            return ExecutionResult(
                commandId = "ui_tree",
                tool = "screen.read_ui_tree",
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Blocked reading UI tree of restricted app '$fg'.",
                errorCode = "DENYLISTED_APP",
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }
        val items = snap.nodes.take(maxNodes.coerceIn(1, 100)).map { node ->
            mapOf(
                "index" to node.index.toString(),
                "label" to if (node.isPassword) "[REDACTED_PASSWORD_FIELD]" else node.primaryLabel,
                "class" to node.className.substringAfterLast('.'),
                "resource_id" to node.viewIdResourceName,
                "clickable" to node.isClickable.toString(),
                "editable" to node.isEditable.toString(),
                "scrollable" to node.isScrollable.toString(),
                "password" to node.isPassword.toString(),
                "bounds" to "${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}",
            )
        }
        return ExecutionResult(
            commandId = "ui_tree",
            tool = "screen.read_ui_tree",
            status = ExecutionStatus.SUCCESS,
            summary = "Read ${items.size} visible UI nodes from '$fg'.",
            data = mapOf(
                "active_package" to fg,
                "window_class" to snap.activeWindowClass,
                "total_nodes" to snap.nodes.size.toString(),
                "sensitive_auth_detected" to snap.sensitiveAuthDetected.toString(),
                "hierarchy_hash" to snap.hierarchyHash,
            ),
            items = items,
            tier = ToolRiskTier.T0_READ_ONLY,
        )
    }

    suspend fun tap(
        queryText: String? = null,
        resourceIdHint: String? = null,
        x: Float? = null,
        y: Float? = null,
    ): ExecutionResult {
        val service = OrionAccessibilityStateBus.getActiveService()
            ?: return accessibilityUnavailable("screen.tap", ToolRiskTier.T2_CONFIRM_REQUIRED)

        checkForegroundSecurity(service, "screen.tap", ToolRiskTier.T2_CONFIRM_REQUIRED)?.let { return it }

        val outcome = when {
            !queryText.isNullOrBlank() || !resourceIdHint.isNullOrBlank() ->
                service.clickNodeByTextOrId(queryText.orEmpty(), resourceIdHint)
            x != null && y != null ->
                service.dispatchTapGesture(x, y)
            else -> return ExecutionResult(
                commandId = "tap",
                tool = "screen.tap",
                status = ExecutionStatus.ERROR,
                summary = "Provide either queryText/resourceIdHint or (x, y) coordinates.",
                errorCode = "INVALID_ARGUMENTS",
                tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            )
        }
        return ExecutionResult(
            commandId = "tap",
            tool = "screen.tap",
            status = if (outcome.success) ExecutionStatus.SUCCESS else ExecutionStatus.ERROR,
            summary = outcome.summary,
            data = mapOf("method" to outcome.methodUsed),
            errorCode = if (outcome.success) null else "TAP_FAILED",
            tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
        )
    }

    fun scroll(direction: String = "down"): ExecutionResult {
        val service = OrionAccessibilityStateBus.getActiveService()
            ?: return accessibilityUnavailable("screen.scroll", ToolRiskTier.T1_STANDARD)

        checkForegroundSecurity(service, "screen.scroll", ToolRiskTier.T1_STANDARD)?.let { return it }

        val dir = direction.lowercase().trim()
        val outcome = when (dir) {
            "left", "right" -> service.dispatchDirectionalSwipe(dir)
            "up", "backward", "back" -> service.scrollActiveScreen(forward = false)
            else -> service.scrollActiveScreen(forward = true)
        }
        return ExecutionResult(
            commandId = "scroll",
            tool = "screen.scroll",
            status = if (outcome.success) ExecutionStatus.SUCCESS else ExecutionStatus.ERROR,
            summary = outcome.summary,
            data = mapOf("direction" to dir, "method" to outcome.methodUsed),
            errorCode = if (outcome.success) null else "SCROLL_FAILED",
            tier = ToolRiskTier.T1_STANDARD,
        )
    }

    fun enterText(targetHint: String?, text: String): ExecutionResult {
        val service = OrionAccessibilityStateBus.getActiveService()
            ?: return accessibilityUnavailable("screen.enter_text", ToolRiskTier.T2_CONFIRM_REQUIRED)

        checkForegroundSecurity(service, "screen.enter_text", ToolRiskTier.T2_CONFIRM_REQUIRED)?.let { return it }

        val outcome = service.inputTextInEditableNode(targetHint, text)
        val status = when {
            outcome.methodUsed == "SECURITY_BLOCK" -> ExecutionStatus.DENIED_POLICY
            outcome.success -> ExecutionStatus.SUCCESS
            else -> ExecutionStatus.ERROR
        }
        return ExecutionResult(
            commandId = "enter_text",
            tool = "screen.enter_text",
            status = status,
            summary = outcome.summary,
            data = mapOf("method" to outcome.methodUsed, "length" to text.length.toString()),
            errorCode = if (outcome.success) null else outcome.methodUsed,
            tier = ToolRiskTier.T2_CONFIRM_REQUIRED,
        )
    }

    fun pressNavigationAction(action: String): ExecutionResult {
        val service = OrionAccessibilityStateBus.getActiveService()
            ?: return accessibilityUnavailable("screen.press_navigation", ToolRiskTier.T1_STANDARD)

        val normalized = action.lowercase().trim()
        val (globalAction, label) = when (normalized) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK to "Back"
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME to "Home"
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS to "Recents"
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS to "Notifications"
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS to "Quick Settings"
            "power_dialog" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG to "Power Dialog"
            "screenshot" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    return ExecutionResult(
                        commandId = "nav",
                        tool = "screen.press_navigation",
                        status = ExecutionStatus.UNSUPPORTED_OS_VERSION,
                        summary = "GLOBAL_ACTION_TAKE_SCREENSHOT requires Android 9 (API 28+).",
                        errorCode = "UNSUPPORTED_OS_VERSION",
                        tier = ToolRiskTier.T1_STANDARD,
                    )
                }
                AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT to "Take Screenshot"
            }
            else -> return ExecutionResult(
                commandId = "nav",
                tool = "screen.press_navigation",
                status = ExecutionStatus.ERROR,
                summary = "Unsupported navigation action '$action'. Allowed: back, home, recents, notifications, quick_settings, screenshot.",
                errorCode = "INVALID_ACTION",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }

        val outcome = service.executeGlobalNavigation(globalAction, label)
        return ExecutionResult(
            commandId = "nav",
            tool = "screen.press_navigation",
            status = if (outcome.success) ExecutionStatus.SUCCESS else ExecutionStatus.ERROR,
            summary = outcome.summary,
            data = mapOf("action" to normalized),
            errorCode = if (outcome.success) null else "GLOBAL_ACTION_FAILED",
            tier = ToolRiskTier.T1_STANDARD,
        )
    }

    private fun checkForegroundSecurity(
        service: OrionAccessibilityService,
        tool: String,
        tier: ToolRiskTier,
    ): ExecutionResult? {
        val fg = service.refreshHierarchySnapshot(force = false).activePackageName
        if (fg.equals("com.nirexion.orion", ignoreCase = true)) {
            return ExecutionResult(
                commandId = "sec_block",
                tool = tool,
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Self-protection blocked automated action on Orion's own UI.",
                errorCode = "SELF_PROTECTION_BLOCK",
                tier = tier,
            )
        }
        if (fg.isNotBlank() && OrionDeviceSecurityPolicy.isDenylistedPackage(fg)) {
            return ExecutionResult(
                commandId = "sec_block",
                tool = tool,
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Blocked automated action inside restricted app '$fg'.",
                errorCode = "DENYLISTED_APP",
                tier = tier,
            )
        }
        return null
    }

    private fun accessibilityUnavailable(tool: String, tier: ToolRiskTier): ExecutionResult =
        ExecutionResult(
            commandId = "acc_missing",
            tool = tool,
            status = ExecutionStatus.PERMISSION_REQUIRED,
            summary = if (isEnabledInSettings()) {
                "Orion AccessibilityService is enabled in Settings but not currently bound. Wait a moment or toggle it off/on."
            } else {
                "AccessibilityService is disabled. Enable Orion in Android Accessibility Settings to use this operation."
            },
            errorCode = "ACCESSIBILITY_REQUIRED",
            tier = tier,
        )
}
