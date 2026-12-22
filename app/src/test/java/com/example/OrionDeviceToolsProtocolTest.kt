package com.example

import com.example.orion.core.AutonomyLevel
import com.example.orion.core.OrionSafetyPolicyEvaluator
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpProtocolEngine.Companion.McpToolRiskTier
import com.example.overlay.OverlayBridgeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the expanded autonomous Android device operations MCP tool definitions,
 * single-source-of-truth tool catalog parity, sensitive-read policy regression fixes,
 * and zero-chat bridge copy defaults.
 */
class OrionDeviceToolsProtocolTest {

    @Test
    fun buildToolDefinitions_includesAllAutonomousDeviceAndIntentToolsExactlyOnce() {
        val defs = OrionMcpProtocolEngine.buildToolDefinitions()
        val names = defs.map { it["name"] as String }

        // Ensure no duplicate tool names
        assertEquals("Duplicate MCP tool names found", names.size, names.toSet().size)

        val requiredDeviceTools = listOf(
            "double_tap_element",
            "open_system_settings",
            "get_device_controls",
            "set_volume",
            "set_ringer_mode",
            "get_clipboard",
            "set_clipboard",
            "share_content",
            "set_alarm",
            "set_timer",
            "open_camera",
            "open_dialer",
            "compose_sms",
            "compose_email",
            "create_calendar_event",
            "open_maps"
        )
        requiredDeviceTools.forEach { toolName ->
            assertTrue("Missing MCP tool: $toolName", names.contains(toolName))
        }
    }

    @Test
    fun getToolCatalog_matchesBuildToolDefinitionsOneToOne() {
        val defs = OrionMcpProtocolEngine.buildToolDefinitions()
        val catalog = OrionMcpProtocolEngine.getToolCatalog()

        assertEquals(defs.size, catalog.size)
        assertEquals(defs.map { it["name"] as String }, catalog.map { it.name })

        val sensitiveTools = catalog.filter { it.riskTier == McpToolRiskTier.SENSITIVE }.map { it.name }.toSet()
        assertTrue(sensitiveTools.contains("get_clipboard"))
        assertTrue(sensitiveTools.contains("open_dialer"))
        assertTrue(sensitiveTools.contains("compose_sms"))
        assertTrue(sensitiveTools.contains("compose_email"))
    }

    @Test
    fun evaluateMcpToolAction_sensitiveReadOnlyIsBlockedAtObserveOnlyLevel() {
        val (allowed, requiresConfirm, _) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
            autonomyLevel = AutonomyLevel.LEVEL_0_OBSERVE_ONLY,
            isReadOnlyTool = true,
            isSensitiveAction = true,
            toolName = "get_clipboard",
            targetSummary = "Read clipboard text",
            requireApprovalForSensitive = true
        )
        assertFalse("Sensitive read-only tool must be blocked at L0 Observe Only", allowed)
        assertFalse(requiresConfirm)
    }

    @Test
    fun evaluateMcpToolAction_sensitiveReadOnlyRespectsApprovalToggleAtL2() {
        val (allowedGated, requiresConfirmGated, _) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
            autonomyLevel = AutonomyLevel.LEVEL_2_CONTROLLED,
            isReadOnlyTool = true,
            isSensitiveAction = true,
            toolName = "get_clipboard",
            targetSummary = "Read clipboard text",
            requireApprovalForSensitive = true
        )
        assertTrue(allowedGated)
        assertTrue("Sensitive read-only tool must require approval when toggle is ON", requiresConfirmGated)

        val (allowedOptOut, requiresConfirmOptOut, _) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
            autonomyLevel = AutonomyLevel.LEVEL_2_CONTROLLED,
            isReadOnlyTool = true,
            isSensitiveAction = true,
            toolName = "get_clipboard",
            targetSummary = "Read clipboard text",
            requireApprovalForSensitive = false
        )
        assertTrue(allowedOptOut)
        assertFalse("Sensitive read-only tool must respect opt-out toggle at L2", requiresConfirmOptOut)
    }

    @Test
    fun navigateDeviceTool_exposesAllSevenSystemGlobalActions() {
        val navTool = OrionMcpProtocolEngine.buildToolDefinitions()
            .first { it["name"] == "navigate_device" }

        @Suppress("UNCHECKED_CAST")
        val inputSchema = navTool["inputSchema"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val props = inputSchema["properties"] as Map<String, Map<String, Any>>
        @Suppress("UNCHECKED_CAST")
        val actionEnum = props.getValue("action")["enum"] as List<String>

        val expected = listOf(
            "back",
            "home",
            "recents",
            "notifications",
            "quick_settings",
            "lock_screen",
            "screenshot"
        )
        assertEquals(expected, actionEnum)
    }

    @Test
    fun setVolumeTool_requiresStreamAndPercent() {
        val volumeTool = OrionMcpProtocolEngine.buildToolDefinitions()
            .first { it["name"] == "set_volume" }

        @Suppress("UNCHECKED_CAST")
        val inputSchema = volumeTool["inputSchema"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val required = inputSchema["required"] as List<String>

        assertTrue(required.containsAll(listOf("stream", "percent")))
    }

    @Test
    fun overlayBridgeState_defaultsToZeroChatBridgePolicyAndZeroLocalDb() {
        val state = OverlayBridgeState()
        assertTrue(state.chatHistoryPolicyLabel.contains("Zero In-App Chat", ignoreCase = true))
        assertTrue(state.chatHistoryPolicyLabel.contains("Zero Local DB", ignoreCase = true))
        assertTrue(state.chatHistoryPolicyLabel.contains("Bridge", ignoreCase = true))
    }
}
