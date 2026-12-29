package com.example.orion.cloud

import java.net.URI

enum class LocalPolicyDecision {
    ALLOW,
    REQUIRE_T2_APPROVAL,
    BLOCK_DENYLISTED_APP,
    BLOCK_SELF_PROTECTION,
    BLOCK_INVALID_URL,
    BLOCK_KILL_SWITCH,
    BLOCK_UNKNOWN_TOOL,
    BLOCK_TOOL_DISABLED,
}

/**
 * Authoritative on-device defense-in-depth policy gate.
 * Enforced independently of the cloud backend so compromised or spoofed commands
 * cannot bypass user consent, denylisted apps, or kill-switch state.
 */
object OrionDeviceSecurityPolicy {

    private val AUTHORITATIVE_TIERS: Map<String, String> = mapOf(
        "device.get_status" to "T0",
        "device.list_apps" to "T0",
        "device.get_clipboard_meta" to "T0",
        "action.get_status" to "T0",
        "android.open_app" to "T1",
        "android.open_url" to "T1",
        "android.set_alarm" to "T1",
        "android.set_timer" to "T1",
        "android.create_draft_message" to "T1",
        "android.media_control" to "T1",
        "android.share_text" to "T1",
        "ui.get_screen_tree" to "T0",
        "ui.tap_node" to "T1",
        "ui.type_text" to "T1",
        "ui.scroll" to "T1",
        "ui.global_action" to "T1",
        "comms.send_confirmation" to "T2",
    )

    val DEFAULT_DENYLISTED_PACKAGES: Set<String> = setOf(
        // Orion self-protection (blocks clickjacking / self-approval)
        "com.nirexion.orion",
        // System credential, biometric, & permission UI
        "com.android.settings.biometrics",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.systemui",
        // Password managers & authenticators
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.bitwarden.mobile",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "com.dashlane",
        // Financial / UPI / banking apps
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
    )

    private val SENSITIVE_LABEL_REGEX = Regex(
        "\\b(send|pay|buy|purchase|transfer|confirm|delete|remove|uninstall|wipe|factory reset|authorize|approve|submit order)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun evaluate(
        tool: String,
        foregroundPackage: String?,
        targetUrl: String?,
        labelHint: String?,
        killSwitchActive: Boolean,
        disabledTools: Set<String> = emptySet(),
    ): LocalPolicyDecision {
        if (killSwitchActive) return LocalPolicyDecision.BLOCK_KILL_SWITCH

        val baseTier = AUTHORITATIVE_TIERS[tool] ?: return LocalPolicyDecision.BLOCK_UNKNOWN_TOOL
        if (tool in disabledTools) return LocalPolicyDecision.BLOCK_TOOL_DISABLED

        if (tool.startsWith("ui.")) {
            val fg = foregroundPackage?.lowercase()?.trim().orEmpty()
            if (fg == "com.nirexion.orion") {
                return LocalPolicyDecision.BLOCK_SELF_PROTECTION
            }
            if (fg.isNotBlank() && isDenylistedPackage(fg)) {
                return LocalPolicyDecision.BLOCK_DENYLISTED_APP
            }
        }

        if (tool == "android.open_url") {
            if (!isAllowedHttpsUrl(targetUrl)) {
                return LocalPolicyDecision.BLOCK_INVALID_URL
            }
        }

        if (baseTier == "T2") {
            return LocalPolicyDecision.REQUIRE_T2_APPROVAL
        }

        if (tool == "ui.tap_node" && !labelHint.isNullOrBlank() && SENSITIVE_LABEL_REGEX.containsMatchIn(labelHint)) {
            return LocalPolicyDecision.REQUIRE_T2_APPROVAL
        }

        return LocalPolicyDecision.ALLOW
    }

    fun isDenylistedPackage(pkg: String): Boolean {
        val lower = pkg.lowercase().trim()
        if (lower in DEFAULT_DENYLISTED_PACKAGES) return true
        return lower.contains("bank") ||
            lower.contains("wallet") ||
            lower.contains("authenticator") ||
            lower.contains("keychain") ||
            lower.contains("password") ||
            lower.contains(".upi")
    }

    fun isAllowedHttpsUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank() || rawUrl.length > 2048) return false
        return runCatching {
            val uri = URI(rawUrl.trim())
            uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun supportedTools(): List<String> = AUTHORITATIVE_TIERS.keys.toList()
}
