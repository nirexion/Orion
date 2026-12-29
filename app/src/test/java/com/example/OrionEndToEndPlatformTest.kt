package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.orion.mcp.McpToolCallRecord
import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-End Platform Verification Suite (Robolectric JVM + Live Loopback MCP HTTP Server).
 *
 * Covers the full user-facing flow testable without a physical Android device or emulator:
 * 1. Onboarding completion -> Dashboard renders.
 * 2. Live Control screen permission telemetry renders.
 * 3. Live MCP Streamable HTTP handshake (`initialize`, `tools/list`, `tools/call`).
 * 4. Auth failure (`401`), individual tool revocation, master switch off, emergency stop & recovery.
 * 5. Multiple sequential tool calls and server stop/restart reconnection.
 * 6. Executed tool activity recorded into OrionMcpStateBus renders in the Activity screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrionEndToEndPlatformTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var server: OrionMcpHttpServer
    private lateinit var token: String
    private var port: Int = 0
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val executedTools = mutableListOf<String>()

    @Before
    fun setUp() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.setMasterAutomationEnabled(true)
        OrionMcpStateBus.setToolAllowed("open_app", true)
        OrionMcpStateBus.setToolAllowed("get_device_status", true)
        OrionMcpStateBus.clearAllLocalOperationalData()
        executedTools.clear()

        token = OrionMcpHttpServer.generateSecureBearerToken()
        val handler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult {
                executedTools.add(toolName)
                OrionMcpStateBus.recordToolCall(
                    McpToolCallRecord(
                        clientName = clientName,
                        toolName = toolName,
                        summary = "E2E executed $toolName",
                        status = "VERIFIED"
                    )
                )
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "OK:$toolName:$clientName")),
                    isError = false
                )
            }

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "text/plain" to "ok"
        }
        server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(handler),
            bearerTokenProvider = { token }
        )
        port = server.start(port = 0).getOrThrow()
    }

    @After
    fun tearDown() {
        server.stop()
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.setMasterAutomationEnabled(true)
        OrionMcpStateBus.setToolAllowed("open_app", true)
        OrionMcpStateBus.clearAllLocalOperationalData()
    }

    private fun postMcp(body: String, authHeader: String? = "Bearer $token", sessionId: String? = null): Pair<Int, String> {
        val builder = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .post(body.toRequestBody(jsonType))
        if (authHeader != null) builder.addHeader("Authorization", authHeader)
        if (sessionId != null) builder.addHeader("Mcp-Session-Id", sessionId)
        http.newCall(builder.build()).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    @Test
    fun fullPlatformE2E_onboarding_mcpFlow_securityGates_restart_andActivityLog() {
        // 1. Wait for either Onboarding or Dashboard (fresh prefs in Robolectric start on Onboarding)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Device Control for", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("MCP Device Bridge", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithText("Device Control for", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        ) {
            // Complete all 4 onboarding pages
            repeat(3) {
                composeRule.onNodeWithTag("onboarding_next_button").performClick()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithTag("onboarding_finish_button").performClick()
            composeRule.waitForIdle()
        }

        // 2. Dashboard renders cleanly
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("MCP Device Bridge", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // 3. Navigate to Control screen and verify permission surface renders
        composeRule.onNodeWithTag("nav_control").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Permission", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Accessibility", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }

        // 4. Reject unauthenticated / invalid token
        val (unauthCode, _) = postMcp(
            body = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}""",
            authHeader = null
        )
        assertEquals(401, unauthCode)

        val (badCode, _) = postMcp(
            body = """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""",
            authHeader = "Bearer invalid_expired_token"
        )
        assertEquals(401, badCode)

        // 5. Initialize MCP session & discover tools
        val (initCode, initBody) = postMcp(
            """{"jsonrpc":"2.0","id":3,"method":"initialize","params":{"clientInfo":{"name":"E2E-Assistant","version":"1.0"}}}"""
        )
        assertEquals(200, initCode)
        assertTrue(initBody.contains("protocolVersion"))

        val (listCode, listBody) = postMcp("""{"jsonrpc":"2.0","id":4,"method":"tools/list","params":{}}""")
        assertEquals(200, listCode)
        assertTrue(listBody.contains("\"open_app\""))
        assertTrue(listBody.contains("\"get_device_status\""))

        // 6. Execute multiple sequential tool calls (including open_app)
        val (launchCode, launchBody) = postMcp(
            """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"open_app","arguments":{"app":"Settings"}}}"""
        )
        assertEquals(200, launchCode)
        assertTrue(launchBody.contains("OK:open_app"))

        val (statusCode, statusBody) = postMcp(
            """{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"get_device_status","arguments":{}}}"""
        )
        assertEquals(200, statusCode)
        assertTrue(statusBody.contains("OK:get_device_status"))
        assertEquals(listOf("open_app", "get_device_status"), executedTools)

        // 7. Individual tool permission revocation blocks open_app while allowing get_device_status
        OrionMcpStateBus.setToolAllowed("open_app", false)
        val (_, revokedBody) = postMcp(
            """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"open_app","arguments":{"app":"Settings"}}}"""
        )
        assertTrue(revokedBody.contains("PERMISSION_DENIED"))
        val (_, stillAllowedBody) = postMcp(
            """{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"get_device_status","arguments":{}}}"""
        )
        assertTrue(stillAllowedBody.contains("OK:get_device_status"))
        OrionMcpStateBus.setToolAllowed("open_app", true)

        // 8. Master automation switch off blocks tool calls until re-enabled
        OrionMcpStateBus.setMasterAutomationEnabled(false)
        val (_, masterOffBody) = postMcp(
            """{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"get_device_status","arguments":{}}}"""
        )
        assertTrue(masterOffBody.contains("Master automation switch is turned off"))
        OrionMcpStateBus.setMasterAutomationEnabled(true)

        // 9. Emergency stop blocks tool calls until cleared
        OrionMcpStateBus.triggerEmergencyStop()
        val (_, stoppedBody) = postMcp(
            """{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"open_app","arguments":{"app":"Settings"}}}"""
        )
        assertTrue(stoppedBody.contains("Emergency Stop"))
        OrionMcpStateBus.clearEmergencyStop()

        // 10. Server stop & restart allows reconnection and resumes tool calls
        server.stop()
        port = server.start(port = 0).getOrThrow()
        val (restartCode, restartBody) = postMcp(
            """{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"open_app","arguments":{"app":"Settings"}}}"""
        )
        assertEquals(200, restartCode)
        assertTrue(restartBody.contains("OK:open_app"))

        // 11. Navigate to Activity tab and verify the executed tool call displays in Orion's UI
        composeRule.onNodeWithTag("nav_activity").performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("open_app", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("open_app", substring = true)[0].performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("E2E executed open_app", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("E2E executed open_app", substring = true).assertIsDisplayed()
    }
}
