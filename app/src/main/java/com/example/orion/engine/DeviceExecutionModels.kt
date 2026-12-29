package com.example.orion.engine

import android.os.Build
import java.util.UUID

/**
 * Execution lifecycle outcome returned by [DeviceCommandManager] and controllers.
 */
enum class ExecutionStatus {
    SUCCESS,
    DENIED_UNAUTHORIZED,
    DENIED_POLICY,
    DENIED_USER,
    PERMISSION_REQUIRED,
    UNSUPPORTED_OS_VERSION,
    CANCELLED,
    EMERGENCY_STOPPED,
    ERROR,
}

enum class ToolRiskTier {
    /** Read-only status or listing operations (no device side effects). */
    T0_READ_ONLY,

    /** Standard non-destructive actions (launch app, open settings, create sandbox file, scroll). */
    T1_STANDARD,

    /** Sensitive actions requiring explicit per-action user confirmation (tap, type, move, drafts). */
    T2_CONFIRM_REQUIRED,
}

/**
 * Authorization proof attached to every backend command before Orion will execute it.
 * Zero commands execute without a verified, non-expired authorization context.
 */
data class CommandAuthorization(
    val sessionId: String,
    val clientName: String,
    val tokenFingerprint: String,
    val allowedScopes: Set<String> = DEFAULT_SCOPES,
    val issuedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 5 * 60_000L,
    val verifiedSignature: Boolean = false,
) {
    fun isValid(nowMs: Long = System.currentTimeMillis(), requiredScope: String): Boolean {
        if (sessionId.isBlank() || clientName.isBlank() || tokenFingerprint.isBlank()) return false
        if (!verifiedSignature) return false
        if (nowMs > expiresAtMs) return false
        return "*" in allowedScopes || requiredScope in allowedScopes
    }

    companion object {
        val DEFAULT_SCOPES: Set<String> = setOf(
            "device:read",
            "app:launch",
            "screen:read",
            "screen:interact",
            "file:scoped",
            "system:settings",
        )
    }
}

/**
 * Canonical authorized command envelope routed into [DeviceCommandManager].
 */
data class DeviceCommand(
    val commandId: String = UUID.randomUUID().toString(),
    val tool: String,
    val arguments: Map<String, String> = emptyMap(),
    val authorization: CommandAuthorization,
    val requestedAtMs: Long = System.currentTimeMillis(),
    val timeoutMs: Long = 30_000L,
    val userConfirmationGranted: Boolean = false,
)

/**
 * Structured, deterministic execution result reported back to the Orion backend and UI.
 */
data class ExecutionResult(
    val commandId: String,
    val tool: String,
    val status: ExecutionStatus,
    val summary: String,
    val data: Map<String, String> = emptyMap(),
    val items: List<Map<String, String>> = emptyList(),
    val errorCode: String? = null,
    val latencyMs: Long = 0L,
    val executedAtMs: Long = System.currentTimeMillis(),
    val clientName: String = "",
    val tier: ToolRiskTier = ToolRiskTier.T0_READ_ONLY,
) {
    val isSuccess: Boolean get() = status == ExecutionStatus.SUCCESS
}

/**
 * Specification for a single tool exposed by the Orion Android Device Execution Engine.
 */
data class DeviceToolSpec(
    val name: String,
    val group: String,
    val requiredScope: String,
    val riskTier: ToolRiskTier,
    val minApiLevel: Int = Build.VERSION_CODES.O,
    val description: String,
    val restrictionNote: String? = null,
)

/**
 * Authoritative documentation of supported tools, unsupported operations, and Android OS version limits.
 */
object AndroidCapabilityMatrix {

    val SUPPORTED_TOOLS: List<DeviceToolSpec> = listOf(
        // 1. Device Information
        DeviceToolSpec(
            name = "device.get_android_version",
            group = "device",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Returns Android release version, SDK API level, security patch level, and build ID."
        ),
        DeviceToolSpec(
            name = "device.get_model",
            group = "device",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Returns device manufacturer, model, brand, hardware, and supported ABIs."
        ),
        DeviceToolSpec(
            name = "device.get_battery_status",
            group = "device",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Returns real battery percentage, charging state, plug type, health, and temperature."
        ),
        DeviceToolSpec(
            name = "device.get_network_status",
            group = "device",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Returns active connectivity, transport (Wi-Fi/Cellular/Ethernet/VPN), metered and validated flags."
        ),
        DeviceToolSpec(
            name = "device.get_status",
            group = "device",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Returns combined Android version, device model, battery, network, RAM, and storage snapshot."
        ),

        // 2. Application Operations
        DeviceToolSpec(
            name = "app.list_launchable",
            group = "app",
            requiredScope = "app:launch",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Lists launchable apps visible via Android <queries> package filtering (no QUERY_ALL_PACKAGES).",
            restrictionNote = "Android 11+ (API 30+) restricts package visibility to declared <queries> intents."
        ),
        DeviceToolSpec(
            name = "app.launch",
            group = "app",
            requiredScope = "app:launch",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Launches an installed application by package name and reports launch status."
        ),
        DeviceToolSpec(
            name = "app.open_intent",
            group = "app",
            requiredScope = "app:launch",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Opens an allowlisted Android intent (https URL, geo map, dial, SMS/email draft, alarm, timer, share text).",
            restrictionNote = "Only explicit safe actions are permitted; CALL/SEND auto-execution and file:// intents are blocked."
        ),

        // 3. Screen Operations
        DeviceToolSpec(
            name = "screen.capture_info",
            group = "screen",
            requiredScope = "screen:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Captures current screen summary using Accessibility tree and, only if user consented, latest MediaProjection OCR/frame.",
            restrictionNote = "Never secretly records the screen. FLAG_SECURE / password / MFA windows are suppressed."
        ),
        DeviceToolSpec(
            name = "screen.read_ui_tree",
            group = "screen",
            requiredScope = "screen:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Reads visible AccessibilityService UI nodes with password fields redacted.",
            restrictionNote = "Requires user-enabled AccessibilityService; blocked on banking, wallet, password, and Orion windows."
        ),
        DeviceToolSpec(
            name = "screen.tap",
            group = "screen",
            requiredScope = "screen:interact",
            riskTier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            description = "Taps a visible UI node by text/resourceId or coordinates via AccessibilityService."
        ),
        DeviceToolSpec(
            name = "screen.scroll",
            group = "screen",
            requiredScope = "screen:interact",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Scrolls the active screen forward/backward or dispatches a directional swipe gesture."
        ),
        DeviceToolSpec(
            name = "screen.enter_text",
            group = "screen",
            requiredScope = "screen:interact",
            riskTier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            description = "Enters text into a non-password editable node via ACTION_SET_TEXT.",
            restrictionNote = "Password inputs are strictly blocked. Custom canvas/WebView fields may reject ACTION_SET_TEXT."
        ),
        DeviceToolSpec(
            name = "screen.press_navigation",
            group = "screen",
            requiredScope = "screen:interact",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Executes supported AccessibilityService global actions (back, home, recents, notifications, quick_settings, screenshot).",
            restrictionNote = "GLOBAL_ACTION_TAKE_SCREENSHOT requires Android 9 (API 28+)."
        ),

        // 4. Scoped File Operations
        DeviceToolSpec(
            name = "file.list",
            group = "file",
            requiredScope = "file:scoped",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Lists files inside Orion's private workspace or a user-granted SAF directory URI."
        ),
        DeviceToolSpec(
            name = "file.read",
            group = "file",
            requiredScope = "file:scoped",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Reads UTF-8 text from an authorized file (max 256 KB per call).",
            restrictionNote = "Path traversal (..) and paths outside authorized roots are blocked."
        ),
        DeviceToolSpec(
            name = "file.create",
            group = "file",
            requiredScope = "file:scoped",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Creates a file inside Orion's authorized workspace or a persisted SAF directory URI."
        ),
        DeviceToolSpec(
            name = "file.copy",
            group = "file",
            requiredScope = "file:scoped",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Copies a permitted file between locations within authorized roots."
        ),
        DeviceToolSpec(
            name = "file.move",
            group = "file",
            requiredScope = "file:scoped",
            riskTier = ToolRiskTier.T2_CONFIRM_REQUIRED,
            description = "Moves/renames a permitted file within authorized roots after user confirmation."
        ),

        // 5. Device / System Operations
        DeviceToolSpec(
            name = "system.open_settings",
            group = "system",
            requiredScope = "system:settings",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Opens an allowlisted Android Settings page transparently (accessibility, overlay, notifications, wifi, bluetooth, display, app_info, battery, storage, sound)."
        ),
        DeviceToolSpec(
            name = "system.open_intent",
            group = "system",
            requiredScope = "system:settings",
            riskTier = ToolRiskTier.T1_STANDARD,
            description = "Opens a supported system intent (alarm, timer, calendar insert, camera capture, share text)."
        ),
        DeviceToolSpec(
            name = "system.get_permissions",
            group = "system",
            requiredScope = "device:read",
            riskTier = ToolRiskTier.T0_READ_ONLY,
            description = "Reports real-time status for all Android permissions and capabilities used by Orion."
        ),
    )

    val UNSUPPORTED_OPERATIONS: List<Pair<String, String>> = listOf(
        "Silent/background screen recording" to "Blocked by Android security model and Orion policy. MediaProjection requires explicit per-session OS consent.",
        "Password/PIN/biometric field reading or typing" to "Strictly blocked for user safety across Accessibility and Screen controllers.",
        "Direct SMS send / phone call placement" to "Only pre-filled drafts (ACTION_SENDTO / ACTION_DIAL) are supported so the user confirms sending.",
        "Broad storage scan (READ_EXTERNAL_STORAGE / MANAGE_EXTERNAL_STORAGE)" to "Disallowed by Google Play policy and Orion privacy design. Only app sandbox and user-selected SAF folders are accessible.",
        "Silent app install/uninstall or system setting mutation" to "Restricted to system/MDM apps on standard Android devices.",
        "Tapping banking, wallet, authenticator, or Orion approval dialogs" to "Hard-blocked by OrionDeviceSecurityPolicy denylist and self-protection guard.",
        "GLOBAL_ACTION_TAKE_SCREENSHOT on API < 28" to "Introduced in Android 9 (API 28); returns UNSUPPORTED_OS_VERSION on Android 8.0/8.1.",
        "POST_NOTIFICATIONS runtime prompt on API < 33" to "Introduced in Android 13 (API 33); earlier OS versions grant notifications at install time.",
    )

    fun specFor(toolName: String): DeviceToolSpec? =
        SUPPORTED_TOOLS.firstOrNull { it.name.equals(toolName.trim(), ignoreCase = true) }
}
