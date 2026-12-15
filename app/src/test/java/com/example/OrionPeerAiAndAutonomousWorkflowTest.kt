package com.example

import com.example.orion.core.AutonomyLevel
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionAutonomousMcpWorkflowRunner
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import com.example.orion.mcp.OrionPeerAiMcpBridge
import com.example.orion.mcp.PeerAiMcpStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionPeerAiAndAutonomousWorkflowTest {

    @Test
    fun `peer AI MCP bridge connects, discovers tools, and invokes remote MCP server over real HTTP`() = runBlocking {
        val fakeAiHandler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult {
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "AI planned step for ${arguments["query"] ?: toolName}")),
                    isError = false
                )
            }

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "text/plain" to "ok"
        }

        val token = "orion_mcp_peer_test_token_99"
        val peerServer = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(fakeAiHandler),
            bearerTokenProvider = { token }
        )
        val boundPort = peerServer.start(0).getOrThrow()

        try {
            val bridge = OrionPeerAiMcpBridge()
            val discovered = bridge.connectAndDiscover(
                rawServerUrl = "http://127.0.0.1:$boundPort/mcp",
                serverLabel = "Peer AI Orchestrator",
                bearerToken = token
            ).getOrThrow()

            assertEquals(PeerAiMcpStatus.CONNECTED, discovered.status)
            assertEquals("2025-06-18", discovered.protocolVersion)
            assertTrue(discovered.discoveredTools.any { it.name == "execute_autonomous_workflow_plan" })
            assertTrue(discovered.discoveredTools.any { it.name == "communicate_with_peer_ai_mcp" })

            val callOutcome = bridge.callPeerTool(
                rawServerUrl = "http://127.0.0.1:$boundPort/mcp",
                toolName = "search",
                arguments = mapOf("query" to "autonomous_android"),
                bearerToken = token
            )
            assertTrue(callOutcome.ok)
            assertTrue(callOutcome.responseText.contains("autonomous_android"))
        } finally {
            peerServer.stop()
        }
    }

    @Test
    fun `autonomous workflow runner executes multi-step local Android plan and enforces autonomy levels`() = runBlocking {
        OrionMcpStateBus.clearEmergencyStop()
        val executedTools = mutableListOf<String>()
        val runner = OrionAutonomousMcpWorkflowRunner { tool, _, _ ->
            executedTools.add(tool)
            McpToolResult(content = listOf(mapOf("type" to "text", "text" to "Executed $tool")), isError = false)
        }

        // 1. Blocked at Autonomy Level 0 (Observe Only)
        val blocked = runner.runPlan(
            arguments = mapOf(
                "goal" to "Open Chrome and inspect screen",
                "steps" to listOf(mapOf("tool" to "open_app", "arguments" to mapOf("app" to "Chrome")))
            ),
            clientName = "PeerAI",
            autonomy = AutonomyLevel.LEVEL_0_OBSERVE_ONLY,
            awaitApproval = { _, _ -> true },
            recordAudit = { _, _ -> }
        )
        assertTrue(blocked.isError)
        assertTrue(executedTools.isEmpty())

        // 2. Executes multi-step plan cleanly at Autonomy Level 2
        val result = runner.runPlan(
            arguments = mapOf(
                "workflow_name" to "Autonomous Chrome Check",
                "goal" to "Inspect Chrome UI autonomously",
                "steps" to listOf(
                    mapOf("tool" to "open_app", "arguments" to mapOf("app" to "Chrome"), "delay_ms" to 0),
                    mapOf("tool" to "observe_screen", "arguments" to mapOf("include_screenshot" to false), "delay_ms" to 0)
                )
            ),
            clientName = "PeerAI",
            autonomy = AutonomyLevel.fromLevel(2),
            awaitApproval = { _, _ -> true },
            recordAudit = { _, _ -> }
        )

        assertFalse(result.isError)
        assertEquals(listOf("open_app", "observe_screen"), executedTools)
        assertEquals("COMPLETED", OrionWorkflowRuntimeBus.snapshot.value.state)
        assertEquals(2, OrionWorkflowRuntimeBus.snapshot.value.currentStep)
    }
}
