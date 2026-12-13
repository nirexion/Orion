package com.example

import com.example.orion.mcp.AndroidMcpToolExecutor
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end TCP/HTTP & Protocol Test Suite for ORION's Zero-API-Key Android MCP Server.
 * Verifies Bearer authentication, strict CORS origin allowlist, full MCP 2025-03-26
 * JSON-RPC handshake (`initialize`, `tools/list`, `tools/call`, `resources/list`),
 * Emergency Stop kill-switch, and Selected-App Work Scope enforcement.
 */
class OrionMcpServerTest {

    private lateinit var server: OrionMcpHttpServer
    private lateinit var token: String
    private var port: Int = 0
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val recordedCalls = mutableListOf<Pair<String, Map<String, Any?>>>()

    @Before
    fun setUp() {
        OrionMcpStateBus.clearEmergencyStop()
        token = OrionMcpHttpServer.generateSecureBearerToken()
        recordedCalls.clear()

        val testHandler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult {
                recordedCalls.add(toolName to arguments)
                return McpToolResult(
                    content = listOf(
                        mapOf("type" to "text", "text" to "Executed $toolName for $clientName")
                    ),
                    isError = false
                )
            }

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "text/plain" to "Resource $uri ok"
        }

        val engine = OrionMcpProtocolEngine(testHandler)
        server = OrionMcpHttpServer(protocolEngine = engine, bearerTokenProvider = { token })
        port = server.start(port = 0).getOrThrow() // Ephemeral OS-assigned loopback port
    }

    @After
    fun tearDown() {
        server.stop()
        OrionMcpStateBus.clearEmergencyStop()
    }

    @Test
    fun healthEndpointIsReachableAndProtectedRoutesRequireBearerAuth() {
        val healthReq = Request.Builder().url("http://127.0.0.1:$port/health").get().build()
        http.newCall(healthReq).execute().use { resp ->
            assertEquals(200, resp.code)
            assertTrue(resp.body?.string().orEmpty().contains("orion-android-mcp"))
        }

        // Unauthenticated POST /mcp MUST be rejected with 401
        val unauthReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .post("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""".toRequestBody(jsonType))
            .build()
        http.newCall(unauthReq).execute().use { resp ->
            assertEquals(401, resp.code)
        }

        // Wrong Bearer token MUST also be rejected with 401
        val wrongReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer wrong_token_value")
            .post("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""".toRequestBody(jsonType))
            .build()
        http.newCall(wrongReq).execute().use { resp ->
            assertEquals(401, resp.code)
        }
    }

    @Test
    fun corsAllowlistAllowsChatGptClaudeGeminiAndBlocksUntrustedOrigins() {
        assertEquals("https://chatgpt.com", OrionMcpHttpServer.resolveAllowedOrigin("https://chatgpt.com"))
        assertEquals("https://claude.ai", OrionMcpHttpServer.resolveAllowedOrigin("https://claude.ai"))
        assertEquals("https://gemini.google.com", OrionMcpHttpServer.resolveAllowedOrigin("https://gemini.google.com"))
        assertNull(OrionMcpHttpServer.resolveAllowedOrigin("https://evil.example.com"))

        // Verify live HTTP response omits Access-Control-Allow-Origin for untrusted origins
        val badOriginReq = Request.Builder()
            .url("http://127.0.0.1:$port/health")
            .addHeader("Origin", "https://evil.example.com")
            .get()
            .build()
        http.newCall(badOriginReq).execute().use { resp ->
            assertNull(resp.header("Access-Control-Allow-Origin"))
        }

        // Verify ChatGPT origin IS explicitly echoed (never wildcard *)
        val goodOriginReq = Request.Builder()
            .url("http://127.0.0.1:$port/health")
            .addHeader("Origin", "https://chatgpt.com")
            .get()
            .build()
        http.newCall(goodOriginReq).execute().use { resp ->
            assertEquals("https://chatgpt.com", resp.header("Access-Control-Allow-Origin"))
        }
    }

    @Test
    fun fullLiveMcpHandshakeListsAllFifteenToolsAndExecutesToolCalls() = runBlocking {
        // 1. Live loopback self-test helper verifies initialize + all 15 required Android MCP tools
        val selfTest = OrionMcpHttpServer.runLocalHandshakeSelfTest(port, token, "orion.open")
        assertTrue(selfTest.isSuccess)
        val selfTestMsg = selfTest.getOrThrow()
        assertTrue(selfTestMsg.contains("15/15 core Android MCP tools verified"))

        // 2. Verify tools/list explicitly exposes every required canonical tool without duplicates
        val listReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .post("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""".toRequestBody(jsonType))
            .build()
        val listJson = http.newCall(listReq).execute().use { resp ->
            assertEquals(200, resp.code)
            resp.body?.string().orEmpty()
        }
        val requiredTools = listOf(
            "observe_screen", "tap_element", "long_press_element", "type_text",
            "swipe", "swipe_or_scroll", "press_back", "open_app", "open_url",
            "get_device_status", "get_installed_apps", "execute_workflow",
            "stop_workflow", "get_workflow_status", "get_accessibility_tree"
        )
        requiredTools.forEach { toolName ->
            val count = Regex("\"name\"\\s*:\\s*\"$toolName\"").findAll(listJson).count()
            assertEquals("Expected exactly 1 canonical definition for tool $toolName", 1, count)
        }

        // 3. Verify display-name resolution for Instagram -> com.instagram.android
        assertEquals(
            "com.instagram.android",
            AndroidMcpToolExecutor.resolveAppPackageName("Instagram", emptyList())
        )

        // 4. Execute live tools/call as ChatGPT Connector (open_app Instagram)
        val callBody = """
            {
              "jsonrpc": "2.0",
              "id": 9,
              "method": "tools/call",
              "params": {
                "name": "open_app",
                "arguments": { "app": "Instagram" }
              }
            }
        """.trimIndent()
        val callReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("User-Agent", "ChatGPT-MCP-Connector/1.0")
            .post(callBody.toRequestBody(jsonType))
            .build()

        http.newCall(callReq).execute().use { resp ->
            assertEquals(200, resp.code)
            val body = resp.body?.string().orEmpty()
            assertTrue(body.contains("Executed open_app for ChatGPT Connector"))
        }
        assertEquals(1, recordedCalls.size)
        assertEquals("open_app", recordedCalls.first().first)
    }

    @Test
    fun emergencyStopImmediatelyRejectsIncomingAiToolCalls() {
        OrionMcpStateBus.triggerEmergencyStop()

        val callBody = """
            {
              "jsonrpc": "2.0",
              "id": 10,
              "method": "tools/call",
              "params": { "name": "observe_screen", "arguments": {} }
            }
        """.trimIndent()
        val req = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .post(callBody.toRequestBody(jsonType))
            .build()

        http.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
            val body = resp.body?.string().orEmpty()
            assertTrue(body.contains("Emergency Stop"))
            assertTrue(body.contains("\"isError\":true"))
        }
        assertEquals(0, recordedCalls.size)
    }

    @Test
    fun workScopeGuardAllowsEntireScreenAndRestrictsPinnedApp() {
        // Entire Screen allows any foreground app
        assertNull(
            AndroidMcpToolExecutor.checkScopeViolation(
                scopeMode = "ENTIRE_SCREEN",
                pinnedPackage = "",
                pinnedLabel = "",
                activePackage = "com.android.chrome"
            )
        )

        // Pinned App allows matching package
        assertNull(
            AndroidMcpToolExecutor.checkScopeViolation(
                scopeMode = "SELECTED_APP",
                pinnedPackage = "com.android.chrome",
                pinnedLabel = "Chrome",
                activePackage = "com.android.chrome"
            )
        )

        // Pinned App blocks a different foreground package cleanly
        val violation = AndroidMcpToolExecutor.checkScopeViolation(
            scopeMode = "SELECTED_APP",
            pinnedPackage = "com.android.chrome",
            pinnedLabel = "Chrome",
            activePackage = "com.android.settings"
        )
        assertNotNull(violation)
        assertTrue(violation!!.contains("SCOPE_BLOCKED"))
        assertFalse(violation.isBlank())
    }

    @Test
    fun customAddressAndHttpsTunnelFormattingWorksSafely() {
        // Bare custom address name like "Orion.open" -> "http://orion.open/mcp"
        assertEquals(
            "http://orion.open/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("Orion.open", "192.168.1.25", 8765)
        )
        // Explicit http://Orion.open/mcp preserved cleanly
        assertEquals(
            "http://orion.open/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("http://Orion.open/mcp", "192.168.1.25", 8765)
        )
        // Public Cloudflare tunnel URL automatically appends /mcp and preserves HTTPS
        assertEquals(
            "https://my-phone.trycloudflare.com/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("https://my-phone.trycloudflare.com", "192.168.1.25", 8765)
        )
        // Bare known tunnel domain upgrades to https://.../mcp
        assertEquals(
            "https://my-phone.trycloudflare.com/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("my-phone.trycloudflare.com", "192.168.1.25", 8765)
        )
        // Empty resets to local LAN IPv4 endpoint
        assertEquals(
            "http://192.168.1.25:8765/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("", "192.168.1.25", 8765)
        )
        // Unsafe scheme is rejected cleanly by validator and falls back to LAN IP
        assertNotNull(McpServerRuntimeState.validateAddressInput("javascript:alert(1)"))
        assertEquals(
            "http://192.168.1.25:8765/mcp",
            McpServerRuntimeState.buildEffectiveConnectorUrl("javascript:alert(1)", "192.168.1.25", 8765)
        )
    }

    @Test
    fun rateLimiterReturnsHttp429WithRetryAfterWhenQuotaExceeded() {
        val limitedHandler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult = McpToolResult(listOf(mapOf("type" to "text", "text" to "ok")), false)

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "text/plain" to "ok"
        }
        val limitedServer = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(limitedHandler),
            bearerTokenProvider = { token },
            maxRequestsPerMinute = 3
        )
        val limitedPort = limitedServer.start(0).getOrThrow()
        try {
            val sessionHeader = "rate-limit-test-session"
            val payload = """{"jsonrpc":"2.0","id":1,"method":"ping","params":{}}"""
            repeat(3) {
                val req = Request.Builder()
                    .url("http://127.0.0.1:$limitedPort/mcp")
                    .addHeader("Authorization", "Bearer $token")
                    .addHeader("Mcp-Session-Id", sessionHeader)
                    .post(payload.toRequestBody(jsonType))
                    .build()
                http.newCall(req).execute().use { resp ->
                    assertEquals(200, resp.code)
                }
            }
            // 4th request within the same 60s window must be rejected with HTTP 429
            val fourthReq = Request.Builder()
                .url("http://127.0.0.1:$limitedPort/mcp")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Mcp-Session-Id", sessionHeader)
                .post(payload.toRequestBody(jsonType))
                .build()
            http.newCall(fourthReq).execute().use { resp ->
                assertEquals(429, resp.code)
                assertNotNull(resp.header("Retry-After"))
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("-32029"))
            }
        } finally {
            limitedServer.stop()
        }
    }

    @Test
    fun sessionLifecycleMalformedJsonAndRestartWorkCleanly() {
        // 1. Initialize creates a tracked session
        val initReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .post("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"clientInfo":{"name":"SPIKE","version":"1.0"}}}""".toRequestBody(jsonType))
            .build()
        val sessionId = http.newCall(initReq).execute().use { resp ->
            assertEquals(200, resp.code)
            resp.header("Mcp-Session-Id").orEmpty()
        }
        assertTrue(sessionId.isNotBlank())
        assertTrue(server.activeSessionCount() >= 1)

        // 2. Malformed JSON returns JSON-RPC -32700 parse error cleanly
        val badJsonReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Mcp-Session-Id", sessionId)
            .post("{not valid json".toRequestBody(jsonType))
            .build()
        http.newCall(badJsonReq).execute().use { resp ->
            assertEquals(400, resp.code)
            assertTrue(resp.body?.string().orEmpty().contains("-32700"))
        }

        // 3. DELETE /mcp terminates the session
        val deleteReq = Request.Builder()
            .url("http://127.0.0.1:$port/mcp")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Mcp-Session-Id", sessionId)
            .delete()
            .build()
        http.newCall(deleteReq).execute().use { resp ->
            assertEquals(204, resp.code)
        }
        assertEquals(0, server.activeSessionCount())

        // 4. Clean stop and restart
        server.stop()
        assertFalse(server.isRunning())
        port = server.start(0).getOrThrow()
        assertTrue(server.isRunning())
        assertTrue(port > 0)
    }

    @Test
    fun externalReachabilityProbeReportsHonestFailureForUnreachableHost() = runBlocking {
        val result = OrionMcpHttpServer.probeExternalEndpointReachability(
            endpointUrl = "http://127.0.0.1:1/mcp",
            bearerToken = token
        )
        assertTrue("Closed port must report unreachable failure honestly", result.isFailure)
    }
}

