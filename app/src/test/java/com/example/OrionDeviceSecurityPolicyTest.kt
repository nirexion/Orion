package com.example

import com.example.orion.cloud.LocalPolicyDecision
import com.example.orion.cloud.OrionDeviceSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionDeviceSecurityPolicyTest {

    @Test
    fun killSwitchBlocksAllTools() {
        val result = OrionDeviceSecurityPolicy.evaluate(
            tool = "device.get_status",
            foregroundPackage = "com.android.launcher3",
            targetUrl = null,
            labelHint = null,
            killSwitchActive = true,
        )
        assertEquals(LocalPolicyDecision.BLOCK_KILL_SWITCH, result)
    }

    @Test
    fun blocksSelfApprovalAndDenylistedBankingApps() {
        val selfResult = OrionDeviceSecurityPolicy.evaluate(
            tool = "ui.tap_node",
            foregroundPackage = "com.nirexion.orion",
            targetUrl = null,
            labelHint = "Approve Once",
            killSwitchActive = false,
        )
        assertEquals(LocalPolicyDecision.BLOCK_SELF_PROTECTION, selfResult)

        val bankResult = OrionDeviceSecurityPolicy.evaluate(
            tool = "ui.get_screen_tree",
            foregroundPackage = "com.example.mybank.app",
            targetUrl = null,
            labelHint = null,
            killSwitchActive = false,
        )
        assertEquals(LocalPolicyDecision.BLOCK_DENYLISTED_APP, bankResult)
    }

    @Test
    fun allowsHttpsUrlsAndBlocksUnsafeSchemes() {
        assertTrue(OrionDeviceSecurityPolicy.isAllowedHttpsUrl("https://orion.nirexion.dev/docs"))
        assertFalse(OrionDeviceSecurityPolicy.isAllowedHttpsUrl("http://example.com"))
        assertFalse(OrionDeviceSecurityPolicy.isAllowedHttpsUrl("javascript:alert(1)"))
        assertFalse(OrionDeviceSecurityPolicy.isAllowedHttpsUrl("file:///etc/passwd"))
        assertFalse(OrionDeviceSecurityPolicy.isAllowedHttpsUrl("intent://scan"))

        val result = OrionDeviceSecurityPolicy.evaluate(
            tool = "android.open_url",
            foregroundPackage = null,
            targetUrl = "javascript:alert(1)",
            labelHint = null,
            killSwitchActive = false,
        )
        assertEquals(LocalPolicyDecision.BLOCK_INVALID_URL, result)
    }

    @Test
    fun escalatesSensitiveTapLabelsToT2Approval() {
        val sendTap = OrionDeviceSecurityPolicy.evaluate(
            tool = "ui.tap_node",
            foregroundPackage = "com.google.android.apps.messaging",
            targetUrl = null,
            labelHint = "Send message",
            killSwitchActive = false,
        )
        assertEquals(LocalPolicyDecision.REQUIRE_T2_APPROVAL, sendTap)

        val benignTap = OrionDeviceSecurityPolicy.evaluate(
            tool = "ui.tap_node",
            foregroundPackage = "com.google.android.apps.messaging",
            targetUrl = null,
            labelHint = "Open thread",
            killSwitchActive = false,
        )
        assertEquals(LocalPolicyDecision.ALLOW, benignTap)
    }

    @Test
    fun rejectsUnknownToolAndDisabledTool() {
        assertEquals(
            LocalPolicyDecision.BLOCK_UNKNOWN_TOOL,
            OrionDeviceSecurityPolicy.evaluate("shell.exec", null, null, null, false),
        )
        assertEquals(
            LocalPolicyDecision.BLOCK_TOOL_DISABLED,
            OrionDeviceSecurityPolicy.evaluate(
                tool = "android.set_alarm",
                foregroundPackage = null,
                targetUrl = null,
                labelHint = null,
                killSwitchActive = false,
                disabledTools = setOf("android.set_alarm"),
            ),
        )
    }
}
