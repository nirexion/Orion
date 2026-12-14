package com.example

import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpOAuthEngine
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * End-to-End ChatGPT MCP Specification Test Suite over Live Loopback TCP/HTTP:
 * - RFC 9728 Protected Resource Metadata + RFC 8414 Authorization Server Discovery
 * - RFC 7591 Dynamic Client Registration (strict redirect URI allowlist)
 * - OAuth 2.1 PKCE S256 consent, single-use auth code, token exchange, refresh rotation & Emergency Stop revocation
 * - RFC 9112 Transfer-Encoding: chunked request decoding + JSON-RPC 2.0 batch arrays
 * - Streamable HTTP GET /mcp semantics, MCP 2025-06-18 version negotiation, prompts, resource templates, and live inspector RPC
 */
class OrionChatGptMcpProtocolTest {

    private lateinit var server: OrionMcpHttpServer
    private lateinit var pairingToken: String
    private var port: Int = 0
    private val http = OkHttpClient.Builder().followRedirects(false).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    @Before
    fun setUp() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.clearWireLogs()
        pairingToken = OrionMcpHttpServer.generateSecureBearerToken()

        val handler = object : McpToolHandler {
            override suspend fun executeTool(
                toolName: String,
                arguments: Map<String, Any?>,
                clientName: String
            ): McpToolResult {
                return when (toolName) {
                    "search" -> {
                        val payload = mapOf(
                            "results" to listOf(
                                mapOf("id" to "orion://device/status", "title" to "ORION Device Status", "url" to "orion://device/status")
                            )
                        )
                        McpToolResult(
                            content = listOf(mapOf("type" to "text", "text" to mapAdapter.toJson(payload))),
                            isError = false,
                            structuredContent = payload
                        )
                    }
                    "fetch" -> {
                        val id = (arguments["id"] as? String).orEmpty()
                        val payload = mapOf("id" to id, "title" to "ORION Item", "text" to "Live device state OK", "url" to id)
                        McpToolResult(
                            content = listOf(mapOf("type" to "text", "text" to mapAdapter.toJson(payload))),
                            isError = false,
                            structuredContent = payload
                        )
                    }
                    else -> McpToolResult(
                        content = listOf(mapOf("type" to "text", "text" to "OK:$toolName:$clientName")),
                        isError = false
                    )
                }
            }

            override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
                "application/json" to """{"uri":"$uri","ok":true}"""
        }

        server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(handler),
            bearerTokenProvider = { pairingToken }
        )
        port = server.start(0).getOrThrow()
    }

    @After
    fun tearDown() {
        server.stop()
        OrionMcpStateBus.clearEmergencyStop()
    }

    @Test
    fun fullChatGptOAuth21PkceDiscoveryRegisterAuthorizeTokenAndMcpFlow() {
        val base = "http://127.0.0.1:$port"

        // 1. Unauthenticated /mcp returns 401 with RFC 9728 resource_metadata pointer
        val unauthReq = Request.Builder()
            .url("$base/mcp")
            .post("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""".toRequestBody(jsonType))
            .build()
        http.newCall(unauthReq).execute().use { resp ->
            assertEquals(401, resp.code)
            val wwwAuth = resp.header("WWW-Authenticate").orEmpty()
            assertTrue(wwwAuth.contains("resource_metadata=\"$base/.well-known/oauth-protected-resource\""))
        }

        // 2. RFC 9728 Protected Resource Metadata
        http.newCall(Request.Builder().url("$base/.well-known/oauth-protected-resource").get().build()).execute().use { resp ->
            assertEquals(200, resp.code)
            val body = mapAdapter.fromJson(resp.body?.string().orEmpty()).orEmpty()
            assertEquals("$base/mcp", body["resource"])
            assertEquals(listOf(base), body["authorization_servers"])
        }

        // 3. RFC 8414 Authorization Server Metadata (with forwarded HTTPS host simulation)
        val asReq = Request.Builder()
            .url("$base/.well-known/oauth-authorization-server")
            .addHeader("X-Forwarded-Proto", "https")
            .addHeader("X-Forwarded-Host", "orion.open")
            .get()
            .build()
        http.newCall(asReq).execute().use { resp ->
            assertEquals(200, resp.code)
            val body = mapAdapter.fromJson(resp.body?.string().orEmpty()).orEmpty()
            assertEquals("https://orion.open", body["issuer"])
            assertEquals("https://orion.open/oauth/authorize", body["authorization_endpoint"])
            assertEquals("https://orion.open/oauth/token", body["token_endpoint"])
            assertEquals("https://orion.open/oauth/register", body["registration_endpoint"])
            assertEquals(listOf("S256"), body["code_challenge_methods_supported"])
        }

        // 4. RFC 7591 Dynamic Client Registration: reject untrusted redirect URI
        val badDcrReq = Request.Builder()
            .url("$base/oauth/register")
            .post("""{"client_name":"Untrusted","redirect_uris":["https://evil.example.com/cb"]}""".toRequestBody(jsonType))
            .build()
        http.newCall(badDcrReq).execute().use { resp ->
            assertEquals(400, resp.code)
            assertTrue(resp.body?.string().orEmpty().contains("invalid_redirect_uri"))
        }

        // 5. RFC 7591 Dynamic Client Registration: accept ChatGPT callback
        val redirectUri = "https://chatgpt.com/connector_platform_oauth_redirect"
        val goodDcrReq = Request.Builder()
            .url("$base/oauth/register")
            .post("""{"client_name":"ChatGPT","redirect_uris":["$redirectUri"]}""".toRequestBody(jsonType))
            .build()
        val clientId = http.newCall(goodDcrReq).execute().use { resp ->
            assertEquals(201, resp.code)
            val body = mapAdapter.fromJson(resp.body?.string().orEmpty()).orEmpty()
            (body["client_id"] as String)
        }
        assertTrue(clientId.startsWith("orion_cli_"))

        // 6. GET /oauth/authorize renders HTML-escaped consent page with single-use form_nonce
        val codeVerifier = "orion_pkce_verifier_0123456789abcdefghijklmnopqrstuvwxyz_ABCDEF"
        val codeChallenge = OrionMcpOAuthEngine.computePkceS256Challenge(codeVerifier)
        val authUrl = "$base/oauth/authorize" +
            "?response_type=code" +
            "&client_id=${URLEncoder.encode(clientId, "UTF-8")}" +
            "&redirect_uri=${URLEncoder.encode(redirectUri, "UTF-8")}" +
            "&code_challenge=${URLEncoder.encode(codeChallenge, "UTF-8")}" +
            "&code_challenge_method=S256" +
            "&state=state_xyz" +
            "&scope=${URLEncoder.encode("orion:observe <script>alert(1)</script>", "UTF-8")}" +
            "&resource=${URLEncoder.encode("$base/mcp", "UTF-8")}"

        val consentHtml = http.newCall(Request.Builder().url(authUrl).get().build()).execute().use { resp ->
            assertEquals(200, resp.code)
            resp.body?.string().orEmpty()
        }
        assertFalse("XSS script tag must be HTML-escaped", consentHtml.contains("<script>alert(1)</script>"))
        assertTrue(consentHtml.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        val nonce = Regex("name=\"form_nonce\" value=\"([^\"]+)\"").find(consentHtml)?.groupValues?.get(1)
        assertNotNull(nonce)

        // 7. POST /oauth/authorize rejects invalid pairing token
        val wrongConsentReq = Request.Builder()
            .url("$base/oauth/authorize")
            .post(
                FormBody.Builder()
                    .add("form_nonce", nonce!!)
                    .add("action", "approve")
                    .add("pairing_token", "wrong_token")
                    .build()
            )
            .build()
        http.newCall(wrongConsentReq).execute().use { resp ->
            assertEquals(401, resp.code)
        }

        // 8. POST /oauth/authorize with valid pairing token issues 302 redirect with auth code
        val goodConsentReq = Request.Builder()
            .url("$base/oauth/authorize")
            .post(
                FormBody.Builder()
                    .add("form_nonce", nonce)
                    .add("action", "approve")
                    .add("pairing_token", pairingToken)
                    .build()
            )
            .build()
        val redirectLocation = http.newCall(goodConsentReq).execute().use { resp ->
            assertEquals(302, resp.code)
            resp.header("Location").orEmpty()
        }
        assertTrue(redirectLocation.startsWith("$redirectUri?"))
        assertTrue(redirectLocation.contains("state=state_xyz"))
        val authCode = Regex("code=([^&]+)").find(redirectLocation)?.groupValues?.get(1)
        assertNotNull(authCode)

        // 9. POST /oauth/token with valid PKCE verifier issues OAuth 2.1 access + refresh tokens
        val tokenReq = Request.Builder()
            .url("$base/oauth/token")
            .post(
                FormBody.Builder()
                    .add("grant_type", "authorization_code")
                    .add("code", authCode!!)
                    .add("client_id", clientId)
                    .add("redirect_uri", redirectUri)
                    .add("code_verifier", codeVerifier)
                    .add("resource", "$base/mcp")
                    .build()
            )
            .build()
        val tokenJson = http.newCall(tokenReq).execute().use { resp ->
            assertEquals(200, resp.code)
            mapAdapter.fromJson(resp.body?.string().orEmpty()).orEmpty()
        }
        val accessToken = tokenJson["access_token"] as String
        val refreshToken = tokenJson["refresh_token"] as String
        assertTrue(accessToken.startsWith("orion_oauth_"))
        assertTrue(refreshToken.startsWith("orion_ref_"))

        // 10. Single-use authorization code replay MUST fail
        http.newCall(tokenReq).execute().use { resp ->
            assertEquals(400, resp.code)
            assertTrue(resp.body?.string().orEmpty().contains("invalid_grant"))
        }

        // 11. Authenticated MCP call using OAuth 2.1 access token succeeds with 2025-06-18 header
        val mcpInitReq = Request.Builder()
            .url("$base/mcp")
            .addHeader("Authorization", "Bearer $accessToken")
            .post("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","clientInfo":{"name":"ChatGPT","version":"1.0"}}}""".toRequestBody(jsonType))
            .build()
        http.newCall(mcpInitReq).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("2025-06-18", resp.header("MCP-Protocol-Version"))
            assertTrue(resp.body?.string().orEmpty().contains("orion-android-mcp"))
        }

        // 12. Refresh token rotation succeeds
        val refreshReq = Request.Builder()
            .url("$base/oauth/token")
            .post(
                FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refreshToken)
                    .add("client_id", clientId)
                    .build()
            )
            .build()
        http.newCall(refreshReq).execute().use { resp ->
            assertEquals(200, resp.code)
            val refreshed = mapAdapter.fromJson(resp.body?.string().orEmpty()).orEmpty()
            assertTrue((refreshed["access_token"] as String).startsWith("orion_oauth_"))
        }

        // 13. Emergency Stop immediately revokes OAuth 2.1 access tokens
        OrionMcpStateBus.triggerEmergencyStop()
        http.newCall(mcpInitReq).execute().use { resp ->
            assertEquals(401, resp.code)
        }
    }

    @Test
    fun chunkedTransferEncodingAndJsonRpcBatchArrayWorkOverRawTcpSocket() {
        val batchBody = """[{"jsonrpc":"2.0","id":10,"method":"ping","params":{}},{"jsonrpc":"2.0","id":11,"method":"prompts/list","params":{}}]"""
        val part1 = batchBody.substring(0, 42)
        val part2 = batchBody.substring(42)

        val rawHttpRequest = buildString {
            append("POST /mcp HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            append("Authorization: Bearer $pairingToken\r\n")
            append("Content-Type: application/json\r\n")
            append("Transfer-Encoding: chunked\r\n")
            append("Connection: close\r\n")
            append("\r\n")
            append("${part1.toByteArray(StandardCharsets.UTF_8).size.toString(16)}\r\n")
            append("$part1\r\n")
            append("${part2.toByteArray(StandardCharsets.UTF_8).size.toString(16)}\r\n")
            append("$part2\r\n")
            append("0\r\n\r\n")
        }

        val responseText = Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            socket.getOutputStream().write(rawHttpRequest.toByteArray(StandardCharsets.UTF_8))
            socket.getOutputStream().flush()
            BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readText()
        }

        assertTrue("Expected HTTP 200 OK from chunked batch POST /mcp", responseText.startsWith("HTTP/1.1 200 OK"))
        val body = responseText.substringAfter("\r\n\r\n").trim()
        assertTrue("Batch response should be JSON array", body.startsWith("[") && body.endsWith("]"))
        assertTrue(body.contains("\"id\":10"))
        assertTrue(body.contains("\"id\":11"))
        assertTrue(body.contains("android_observe_and_act"))
    }

    @Test
    fun streamableHttpGetPromptsTemplatesAndConformanceSuitePass() = runBlocking {
        val base = "http://127.0.0.1:$port"

        // 1. GET /mcp without Accept: text/event-stream returns 405 Method Not Allowed
        val nonSseGet = Request.Builder()
            .url("$base/mcp")
            .addHeader("Authorization", "Bearer $pairingToken")
            .addHeader("Accept", "application/json")
            .get()
            .build()
        http.newCall(nonSseGet).execute().use { resp ->
            assertEquals(405, resp.code)
        }

        // 2. prompts/get renders open_app_and_search
        val promptRes = OrionMcpHttpServer.executeLiveInspectorRpc(
            port = port,
            bearerToken = pairingToken,
            rpcMethod = "prompts/get",
            paramsJson = """{"name":"open_app_and_search","arguments":{"app":"Chrome","query":"MCP spec"}}"""
        )
        assertTrue(promptRes.ok)
        assertTrue(promptRes.responseJson.contains("open_app"))
        assertTrue(promptRes.responseJson.contains("MCP spec"))

        // 3. resources/templates/list exposes orion://app/{package_name}
        val templatesRes = OrionMcpHttpServer.executeLiveInspectorRpc(
            port = port,
            bearerToken = pairingToken,
            rpcMethod = "resources/templates/list",
            paramsJson = "{}"
        )
        assertTrue(templatesRes.ok)
        assertTrue(templatesRes.responseJson.contains("orion://app/{package_name}"))

        // 4. Live Inspector executes ChatGPT search & fetch tools with structuredContent
        val searchRes = OrionMcpHttpServer.executeLiveInspectorRpc(
            port = port,
            bearerToken = pairingToken,
            rpcMethod = "tools/call",
            paramsJson = """{"name":"search","arguments":{"query":"device"}}"""
        )
        assertTrue(searchRes.ok)
        assertTrue(searchRes.responseJson.contains("structuredContent"))
        assertTrue(searchRes.responseJson.contains("orion://device/status"))

        // 5. Full 6-check Website + ChatGPT Conformance Suite passes 6/6
        val checks = OrionMcpHttpServer.runChatGptConformanceSuite(port, pairingToken)
        assertEquals(6, checks.size)
        checks.forEach { check ->
            assertTrue("Check ${check.label} failed: ${check.detail}", check.passed)
        }

        // 6. Wire logs recorded live exchanges with tokens redacted
        assertTrue(OrionMcpStateBus.state.value.recentWireLogs.isNotEmpty())
        OrionMcpStateBus.state.value.recentWireLogs.forEach { log ->
            assertFalse(log.summary.contains(pairingToken))
        }
    }
}
