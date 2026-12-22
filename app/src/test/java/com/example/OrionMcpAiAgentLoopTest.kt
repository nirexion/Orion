package com.example

import com.example.orion.bridge.BridgeProviderType
import com.example.orion.mcp.InboundHttpRequest
import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionMcpAiAgentLoop
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpProviderSchemaAdapter
import com.example.orion.mcp.OrionMcpStateBus
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OrionMcpAiAgentLoopTest {

    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val recordedToolCalls = mutableListOf<Triple<String, Map<String, Any?>, String>>()
    private lateinit var fakeToolHandler: McpToolHandler

    @Before
    fun setUp() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.update {
            it.copy(
                activeSessionsCount = 0,
                connectedClients = emptyList(),
                lastConnectedClient = "Awaiting ChatGPT, Claude, or Gemini connector"
            )
        }
        recordedToolCalls.clear()
        fakeToolHandler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult {
                recordedToolCalls.add(Triple(toolName, arguments, clientName))
                return McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "Battery 88%, screen ready.")),
                    isError = false
                )
            }

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "text/plain" to "ok"
        }
    }

    @After
    fun tearDown() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.update {
            it.copy(
                activeSessionsCount = 0,
                connectedClients = emptyList(),
                lastConnectedClient = "Awaiting ChatGPT, Claude, or Gemini connector"
            )
        }
    }

    @Test
    fun schemaAdapterConvertsSingleSourceMcpRegistryToOpenAiAnthropicAndGemini() {
        val openAiTools = OrionMcpProviderSchemaAdapter.toOpenAiTools()
        val anthropicTools = OrionMcpProviderSchemaAdapter.toAnthropicTools()
        val geminiDecls = OrionMcpProviderSchemaAdapter.toGeminiFunctionDeclarations()

        val expectedNames = OrionMcpProviderSchemaAdapter.AUTONOMOUS_AGENT_TOOLS
        assertEquals(14, expectedNames.size)

        @Suppress("UNCHECKED_CAST")
        val openAiNames = openAiTools.map { (it["function"] as Map<String, Any?>)["name"] as String }.toSet()
        val anthropicNames = anthropicTools.map { it["name"] as String }.toSet()
        val geminiNames = geminiDecls.map { it["name"] as String }.toSet()

        assertEquals(expectedNames, openAiNames)
        assertEquals(expectedNames, anthropicNames)
        assertEquals(expectedNames, geminiNames)

        // Recursive workflow wrappers must be excluded from atomic agent loops
        assertFalse(openAiNames.contains("execute_workflow"))
        assertFalse(openAiNames.contains("execute_autonomous_workflow_plan"))

        // Gemini schema types must be uppercase JSON-Schema enum values
        geminiDecls.forEach { decl ->
            @Suppress("UNCHECKED_CAST")
            val params = decl["parameters"] as Map<String, Any?>
            assertEquals("OBJECT", params["type"])
            @Suppress("UNCHECKED_CAST")
            val props = params["properties"] as? Map<String, Map<String, Any?>> ?: emptyMap()
            props.values.forEach { prop ->
                val propType = prop["type"] as? String
                if (propType != null) {
                    assertTrue(
                        "Expected uppercase Gemini schema type, got $propType",
                        propType in setOf("OBJECT", "STRING", "INTEGER", "NUMBER", "BOOLEAN", "ARRAY")
                    )
                }
            }
        }
    }

    @Test
    fun geminiLoopExecutesFunctionCallAndSendsKeyOnlyInHeader() = runBlocking {
        val capturedRequests = mutableListOf<Pair<String, String>>()
        val capturedHeaders = mutableListOf<String?>()
        var callCount = 0

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedRequests.add(req.url.toString() to buf.readUtf8())
                capturedHeaders.add(req.header("x-goog-api-key"))
                callCount++
                val body = if (callCount == 1) {
                    """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"get_device_status","args":{}}}]}}]}"""
                } else {
                    """{"candidates":[{"content":{"role":"model","parts":[{"text":"Device is at 88% battery and ready."}]}}]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            })
            .build()

        val loop = OrionMcpAiAgentLoop(fakeToolHandler, client)
        val result = loop.runAutonomousGoal(
            provider = BridgeProviderType.GEMINI,
            modelId = "gemini-2.5-flash",
            endpointUrl = "",
            apiKey = "test-gemini-secret",
            goal = "Check device status"
        )

        assertTrue(result.ok)
        assertEquals("GEMINI", result.providerId)
        assertEquals(2, result.turnsUsed)
        assertEquals(1, result.steps.size)
        assertEquals("get_device_status", result.steps.first().toolName)
        assertTrue(result.finalMessage.contains("88%"))

        assertEquals(1, recordedToolCalls.size)
        assertEquals("get_device_status", recordedToolCalls.first().first)

        // Header-only auth, never embedded in URL query string
        capturedRequests.forEach { (url, _) ->
            assertFalse(url.contains("key="))
            assertFalse(url.contains("test-gemini-secret"))
        }
        assertEquals(listOf("test-gemini-secret", "test-gemini-secret"), capturedHeaders)
        assertTrue(capturedRequests[1].second.contains("functionResponse"))
        assertTrue(capturedRequests[1].second.contains("Battery 88%"))
    }

    @Test
    fun openAiLoopExecutesToolCallAndReturnsToolRoleMessage() = runBlocking {
        val capturedBodies = mutableListOf<String>()
        val capturedAuth = mutableListOf<String?>()
        var callCount = 0

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBodies.add(buf.readUtf8())
                capturedAuth.add(req.header("Authorization"))
                assertFalse(req.url.toString().contains("test-openai-key"))
                callCount++
                val body = if (callCount == 1) {
                    """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_123","type":"function","function":{"name":"open_app","arguments":"{\"app_name\":\"Settings\"}"}}]}}]}"""
                } else {
                    """{"choices":[{"message":{"role":"assistant","content":"Opened Settings successfully."}}]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            })
            .build()

        val loop = OrionMcpAiAgentLoop(fakeToolHandler, client)
        val result = loop.runAutonomousGoal(
            provider = BridgeProviderType.OPENAI,
            modelId = "gpt-4.1-mini",
            endpointUrl = "",
            apiKey = "test-openai-key",
            goal = "Open Settings"
        )

        assertTrue(result.ok)
        assertEquals(2, result.turnsUsed)
        assertEquals(1, recordedToolCalls.size)
        assertEquals("open_app", recordedToolCalls.first().first)
        assertEquals("Settings", recordedToolCalls.first().second["app_name"])
        assertEquals(listOf("Bearer test-openai-key", "Bearer test-openai-key"), capturedAuth)

        val secondReq = mapAdapter.fromJson(capturedBodies[1])!!
        @Suppress("UNCHECKED_CAST")
        val messages = secondReq["messages"] as List<Map<String, Any?>>
        val toolMsg = messages.firstOrNull { it["role"] == "tool" }
        assertNotNull(toolMsg)
        assertEquals("call_123", toolMsg?.get("tool_call_id"))
        assertTrue((toolMsg?.get("content") as String).contains("Battery 88%"))
    }

    @Test
    fun anthropicLoopExecutesToolUseAndSendsRequiredHeaders() = runBlocking {
        val capturedBodies = mutableListOf<String>()
        var callCount = 0

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBodies.add(buf.readUtf8())
                assertEquals("test-claude-key", req.header("x-api-key"))
                assertEquals("2023-06-01", req.header("anthropic-version"))
                assertNull(req.header("Authorization"))
                callCount++
                val body = if (callCount == 1) {
                    """{"content":[{"type":"tool_use","id":"toolu_01","name":"observe_screen","input":{}}]}"""
                } else {
                    """{"content":[{"type":"text","text":"Screen observed and verified."}]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            })
            .build()

        val loop = OrionMcpAiAgentLoop(fakeToolHandler, client)
        val result = loop.runAutonomousGoal(
            provider = BridgeProviderType.ANTHROPIC,
            modelId = "claude-sonnet-4-20250514",
            endpointUrl = "",
            apiKey = "test-claude-key",
            goal = "Observe the screen"
        )

        assertTrue(result.ok)
        assertEquals("ANTHROPIC", result.providerId)
        assertEquals(2, result.turnsUsed)
        assertEquals(1, recordedToolCalls.size)
        assertEquals("observe_screen", recordedToolCalls.first().first)
        assertTrue(capturedBodies[1].contains("tool_result"))
        assertTrue(capturedBodies[1].contains("toolu_01"))
    }

    @Test
    fun emergencyStopImmediatelyHaltsAutonomousLoop() = runBlocking {
        OrionMcpStateBus.triggerEmergencyStop()
        var httpCalled = false

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                httpCalled = true
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody(jsonType))
                    .build()
            })
            .build()

        val loop = OrionMcpAiAgentLoop(fakeToolHandler, client)
        val result = loop.runAutonomousGoal(
            provider = BridgeProviderType.GEMINI,
            modelId = "gemini-2.5-flash",
            endpointUrl = "",
            apiKey = "test-key",
            goal = "Do something"
        )

        assertFalse(result.ok)
        assertFalse(httpCalled)
        assertEquals(0, recordedToolCalls.size)
        assertTrue(result.errorMessage.orEmpty().contains("Emergency Stop", ignoreCase = true))
    }

    @Test
    fun httpServerTracksBearerSessionsAndEmergencyStopClearsThem() = runBlocking {
        val token = OrionMcpHttpServer.generateSecureBearerToken()
        val server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(fakeToolHandler),
            bearerTokenProvider = { token }
        )
        server.start(port = 0).getOrThrow()
        try {
            val initResp = server.dispatchHttpRequest(
                InboundHttpRequest(
                    method = "POST",
                    path = "/mcp",
                    headers = mapOf(
                        "Authorization" to "Bearer $token",
                        "Content-Type" to "application/json"
                    ),
                    body = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"gemini-cli","version":"1.0.0"}}}"""
                )
            )
            assertEquals(200, initResp.statusCode)
            val sessionId = initResp.extraHeaders["Mcp-Session-Id"]
            assertNotNull(sessionId)

            val callResp = server.dispatchHttpRequest(
                InboundHttpRequest(
                    method = "POST",
                    path = "/mcp",
                    headers = mapOf(
                        "Authorization" to "Bearer $token",
                        "Content-Type" to "application/json",
                        "Mcp-Session-Id" to sessionId!!
                    ),
                    body = """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_device_status","arguments":{}}}"""
                )
            )
            assertEquals(200, callResp.statusCode)

            val runtime = OrionMcpStateBus.state.value
            assertEquals(1, runtime.activeSessionsCount)
            assertEquals(1, runtime.connectedClients.size)
            val snap = runtime.connectedClients.first()
            assertEquals(sessionId, snap.sessionId)
            assertEquals("gemini-cli", snap.clientName)
            assertEquals("Bearer", snap.authMode)
            assertTrue(snap.requestCount >= 2)

            // Emergency Stop must revoke and clear live tracked sessions
            OrionMcpStateBus.triggerEmergencyStop()
            val afterStop = OrionMcpStateBus.state.value
            assertEquals(0, afterStop.activeSessionsCount)
            assertTrue(afterStop.connectedClients.isEmpty())
            assertEquals(0, server.activeSessionCount())
        } finally {
            server.stop()
        }
    }
}
