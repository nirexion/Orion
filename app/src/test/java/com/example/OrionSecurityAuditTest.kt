package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.orion.cloud.OrionDeviceSecurityPolicy
import com.example.orion.engine.AppController
import com.example.orion.engine.CommandAuthorization
import com.example.orion.engine.DeviceCommand
import com.example.orion.engine.DeviceCommandManager
import com.example.orion.engine.ExecutionStatus
import com.example.orion.engine.FileOperationController
import com.example.orion.mcp.InboundHttpRequest
import com.example.orion.mcp.McpToolCallRecord
import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.McpWireLogEntry
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpOAuthEngine
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrionSecurityAuditTest {

    private lateinit var context: Context
    private val pairingToken = "orion_pair_audit_secret_token_987654"

    private val stubHandler = object : McpToolHandler {
        override suspend fun executeTool(
            toolName: String,
            arguments: Map<String, Any?>,
            clientName: String
        ): McpToolResult = McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to "executed:$toolName"))
        )

        override suspend fun readResource(uri: String, clientName: String): Pair<String, String> =
            "text/plain" to "ok"
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.setMasterAutomationEnabled(true)
        OrionMcpStateBus.update { it.copy(revokedTools = emptySet()) }
        OrionMcpStateBus.clearAllLocalOperationalData()
    }

    @After
    fun tearDown() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.setMasterAutomationEnabled(true)
        OrionMcpStateBus.update { it.copy(revokedTools = emptySet()) }
        OrionMcpStateBus.clearAllLocalOperationalData()
    }

    private fun pkcePair(): Pair<String, String> {
        val verifier = "audit_pkce_verifier_0123456789abcdef_0123456789"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.UTF_8))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        return verifier to challenge
    }

    private fun extractFormNonce(html: String): String {
        val match = Regex("""name="form_nonce"\s+value="([^"]+)"""").find(html)
        return match?.groupValues?.get(1) ?: error("form_nonce not found in consent HTML")
    }

    private fun extractJsonString(json: String, field: String): String {
        val match = Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)
        return match?.groupValues?.get(1) ?: error("$field not found in JSON: $json")
    }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun issueOAuthToken(oauth: OrionMcpOAuthEngine, origin: String = "https://orion.example"): String {
        val redirect = "https://chatgpt.com/connector_platform_oauth_redirect"
        val regReply = oauth.handleDynamicClientRegistration(
            """{"client_name":"Audit Client","redirect_uris":["$redirect"]}"""
        )
        assertEquals(201, regReply.statusCode)
        val clientId = extractJsonString(regReply.body, "client_id")
        val (verifier, challenge) = pkcePair()

        val authGet = oauth.handleAuthorizeGet(
            queryParams = mapOf(
                "response_type" to "code",
                "client_id" to clientId,
                "redirect_uri" to redirect,
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
                "scope" to "orion:observe orion:automate",
                "state" to "s1",
                "resource" to "$origin/mcp"
            ),
            origin = origin
        )
        assertEquals(200, authGet.statusCode)
        val nonce = extractFormNonce(authGet.body)

        val authPost = oauth.handleAuthorizePost(
            rawBody = "form_nonce=${enc(nonce)}&action=approve&pairing_token=${enc(pairingToken)}",
            contentType = "application/x-www-form-urlencoded"
        )
        assertEquals(302, authPost.statusCode)
        val location = authPost.extraHeaders["Location"].orEmpty()
        val code = Regex("""[?&]code=([^&]+)""").find(location)?.groupValues?.get(1)
            ?: error("Missing auth code in Location: $location")

        val tokenReply = oauth.handleTokenPost(
            rawBody = "grant_type=authorization_code&code=${enc(code)}&client_id=${enc(clientId)}&redirect_uri=${enc(redirect)}&code_verifier=${enc(verifier)}&resource=${enc("$origin/mcp")}",
            contentType = "application/x-www-form-urlencoded",
            canonicalResource = "$origin/mcp"
        )
        assertEquals(200, tokenReply.statusCode)
        return tokenReply.body
    }

    @Test
    fun mcpSessionHijackingAndCrossTokenDeleteAreBlocked() = runBlocking {
        val oauth = OrionMcpOAuthEngine { pairingToken }
        val server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(stubHandler),
            bearerTokenProvider = { pairingToken },
            oauthEngine = oauth
        )
        val oauthJson = issueOAuthToken(oauth, origin = "http://127.0.0.1:8765")
        val oauthAccessToken = extractJsonString(oauthJson, "access_token")

        val initReq = InboundHttpRequest(
            method = "POST",
            path = "/mcp",
            headers = mapOf(
                "Authorization" to "Bearer $pairingToken",
                "Content-Type" to "application/json",
                "Host" to "127.0.0.1:8765"
            ),
            body = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"OwnerClient","version":"1.0"}}}"""
        )
        val initRes = server.dispatchHttpRequest(initReq, remoteAddress = "10.0.0.1")
        assertEquals(200, initRes.statusCode)
        val sessionId = initRes.extraHeaders["Mcp-Session-Id"]
        assertNotNull(sessionId)

        // Second credential (OAuth access token) attempting to hijack sessionId MUST get 403
        val hijackPost = server.dispatchHttpRequest(
            InboundHttpRequest(
                method = "POST",
                path = "/mcp",
                headers = mapOf(
                    "Authorization" to "Bearer $oauthAccessToken",
                    "Content-Type" to "application/json",
                    "Mcp-Session-Id" to sessionId!!,
                    "Host" to "127.0.0.1:8765"
                ),
                body = """{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}"""
            ),
            remoteAddress = "10.0.0.2"
        )
        assertEquals(403, hijackPost.statusCode)

        // Second credential attempting to DELETE the victim's session MUST get 403
        val hijackDelete = server.dispatchHttpRequest(
            InboundHttpRequest(
                method = "DELETE",
                path = "/mcp",
                headers = mapOf(
                    "Authorization" to "Bearer $oauthAccessToken",
                    "Mcp-Session-Id" to sessionId,
                    "Host" to "127.0.0.1:8765"
                )
            ),
            remoteAddress = "10.0.0.2"
        )
        assertEquals(403, hijackDelete.statusCode)
        assertEquals(1, server.activeSessionCount())
    }

    @Test
    fun corsOriginBypassHostPoisoningAndOAuthRateLimitAreEnforced() = runBlocking {
        val server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(stubHandler),
            bearerTokenProvider = { pairingToken }
        )

        // Userinfo spoofing origin MUST be rejected
        assertNull(OrionMcpHttpServer.resolveAllowedOrigin("http://localhost:80@evil.com"))
        assertNull(OrionMcpHttpServer.resolveAllowedOrigin("https://chatgpt.com.evil.com"))
        assertEquals(
            "http://localhost:8765",
            OrionMcpHttpServer.resolveAllowedOrigin("http://localhost:8765")
        )

        // Poisoned Host / X-Forwarded-Host must not break /health JSON output
        val healthRes = server.dispatchHttpRequest(
            InboundHttpRequest(
                method = "GET",
                path = "/health",
                headers = mapOf("X-Forwarded-Host" to "evil.com\"injected\r\nX-Test: 1")
            ),
            remoteAddress = "10.0.0.9"
        )
        assertEquals(200, healthRes.statusCode)
        assertFalse(healthRes.body.contains("evil.com\"injected"))
        assertTrue(healthRes.body.startsWith("{") && healthRes.body.endsWith("}"))

        // /oauth/* endpoints must rate-limit brute-force clients with HTTP 429
        var saw429 = false
        for (i in 1..25) {
            val res = server.dispatchHttpRequest(
                InboundHttpRequest(
                    method = "POST",
                    path = "/oauth/token",
                    headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    body = "grant_type=authorization_code&code=bad&code_verifier=bad"
                ),
                remoteAddress = "203.0.113.42"
            )
            if (res.statusCode == 429) {
                saw429 = true
                break
            }
        }
        assertTrue("Expected HTTP 429 rate limit on /oauth/token brute force", saw429)
    }

    @Test
    fun oauthConsentLockoutAndRefreshTokenReuseRevocationWork() {
        val oauth = OrionMcpOAuthEngine { pairingToken }
        val origin = "https://orion.example"
        val redirect = "https://chatgpt.com/connector_platform_oauth_redirect"
        val regReply = oauth.handleDynamicClientRegistration(
            """{"client_name":"Lockout Test","redirect_uris":["$redirect"]}"""
        )
        val clientId = extractJsonString(regReply.body, "client_id")
        val (_, challenge) = pkcePair()

        val authGet = oauth.handleAuthorizeGet(
            queryParams = mapOf(
                "response_type" to "code",
                "client_id" to clientId,
                "redirect_uri" to redirect,
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
                "scope" to "orion:observe",
                "state" to "st",
                "resource" to "$origin/mcp"
            ),
            origin = origin
        )
        val nonce = extractFormNonce(authGet.body)

        // First 4 wrong attempts return 401; 5th locks and deletes nonce with 429
        for (attempt in 1..4) {
            val bad = oauth.handleAuthorizePost(
                rawBody = "form_nonce=${enc(nonce)}&action=approve&pairing_token=wrong-$attempt",
                contentType = "application/x-www-form-urlencoded"
            )
            assertEquals(401, bad.statusCode)
        }
        val locked = oauth.handleAuthorizePost(
            rawBody = "form_nonce=${enc(nonce)}&action=approve&pairing_token=wrong-5",
            contentType = "application/x-www-form-urlencoded"
        )
        assertEquals(429, locked.statusCode)

        // Refresh token reuse MUST revoke the client's active access tokens immediately
        val initialJson = issueOAuthToken(oauth, origin)
        val refresh1 = extractJsonString(initialJson, "refresh_token")
        val rotateReply = oauth.handleTokenPost(
            rawBody = "grant_type=refresh_token&refresh_token=${enc(refresh1)}",
            contentType = "application/x-www-form-urlencoded",
            canonicalResource = "$origin/mcp"
        )
        assertEquals(200, rotateReply.statusCode)
        val access2 = extractJsonString(rotateReply.body, "access_token")
        assertNotNull(oauth.verifyAccessToken(access2, "$origin/mcp"))

        // Replay old refresh token
        val reuseReply = oauth.handleTokenPost(
            rawBody = "grant_type=refresh_token&refresh_token=${enc(refresh1)}",
            contentType = "application/x-www-form-urlencoded",
            canonicalResource = "$origin/mcp"
        )
        assertEquals(400, reuseReply.statusCode)
        assertNull("Rotated access token must be revoked after refresh reuse", oauth.verifyAccessToken(access2, "$origin/mcp"))
    }

    @Test
    fun mcpProtocolAndDeviceEngineEnforceMasterSwitchToolRevocationAndPolicy() = runBlocking {
        val engine = OrionMcpProtocolEngine(stubHandler)
        val callBody = """{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{"name":"observe_screen","arguments":{}}}"""

        // Master switch off blocks MCP tools/call
        OrionMcpStateBus.setMasterAutomationEnabled(false)
        val masterOffRes = engine.handleJsonRpc(callBody, "AuditClient")
        assertTrue(masterOffRes.responseJson.orEmpty().contains("master automation", ignoreCase = true))
        OrionMcpStateBus.setMasterAutomationEnabled(true)

        // Revoking individual tool blocks MCP tools/call
        OrionMcpStateBus.setToolAllowed("observe_screen", false)
        val toolRevokedRes = engine.handleJsonRpc(callBody, "AuditClient")
        assertTrue(toolRevokedRes.responseJson.orEmpty().contains("revoked", ignoreCase = true))
        OrionMcpStateBus.setToolAllowed("observe_screen", true)

        // DeviceCommandManager enforces authorization, master switch, tool revocation, and emergency stop
        val manager = DeviceCommandManager(context = context)
        val unverifiedAuth = CommandAuthorization(
            sessionId = "s1",
            clientName = "Evil",
            tokenFingerprint = "fp",
            verifiedSignature = false
        )
        val deniedUnverified = manager.execute(
            DeviceCommand(tool = "device.get_status", authorization = unverifiedAuth)
        )
        assertEquals(ExecutionStatus.DENIED_UNAUTHORIZED, deniedUnverified.status)

        val validAuth = unverifiedAuth.copy(verifiedSignature = true)
        OrionMcpStateBus.setMasterAutomationEnabled(false)
        val deniedMaster = manager.execute(
            DeviceCommand(tool = "device.get_status", authorization = validAuth)
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, deniedMaster.status)
        assertEquals("AUTOMATION_DISABLED", deniedMaster.errorCode)
        OrionMcpStateBus.setMasterAutomationEnabled(true)

        OrionMcpStateBus.setToolAllowed("device.get_status", false)
        val deniedTool = manager.execute(
            DeviceCommand(tool = "device.get_status", authorization = validAuth)
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, deniedTool.status)
        assertEquals("TOOL_REVOKED", deniedTool.errorCode)

        // Denylist & self-protection policies
        assertTrue(OrionDeviceSecurityPolicy.isDenylistedPackage("com.nirexion.orion"))
        assertTrue(OrionDeviceSecurityPolicy.isDenylistedPackage("com.android.settings.biometrics"))
        assertTrue(OrionDeviceSecurityPolicy.isDenylistedPackage("com.android.permissioncontroller"))
        assertTrue(OrionDeviceSecurityPolicy.isDenylistedPackage("com.google.android.apps.walletnfcrel"))
    }

    @Test
    fun fileControllerAndAppControllerBlockTraversalControlCharsAndUssd() {
        val sandbox = File(context.cacheDir, "orion_sec_audit_sandbox").apply { mkdirs() }
        val fileController = FileOperationController(context, sandboxRootOverride = sandbox)

        assertEquals(
            ExecutionStatus.DENIED_POLICY,
            fileController.listFiles("../../etc").status
        )
        assertEquals(
            ExecutionStatus.DENIED_POLICY,
            fileController.readFile("note.txt\u0000.jpg").status
        )
        assertEquals(
            ExecutionStatus.ERROR,
            fileController.createFile(fileName = "bad\nname.txt", content = "hi").status
        )
        assertEquals(
            ExecutionStatus.ERROR,
            fileController.createFile(fileName = "../escape.txt", content = "hi").status
        )

        val appController = AppController(context)
        val ussdResult = appController.openAllowedIntent("dial", "*#06#")
        assertEquals(ExecutionStatus.DENIED_POLICY, ussdResult.status)

        sandbox.deleteRecursively()
    }

    @Test
    fun clearAllLocalOperationalDataWipesLogsHistoryAndCounters() {
        OrionMcpStateBus.update {
            it.copy(
                totalToolCalls = 7,
                recentCalls = listOf(
                    McpToolCallRecord(
                        clientName = "Client",
                        toolName = "observe_screen",
                        summary = "ok",
                        status = "VERIFIED"
                    )
                ),
                recentWireLogs = listOf(
                    McpWireLogEntry(
                        httpMethod = "POST",
                        path = "/mcp",
                        clientName = "Client",
                        authMode = "Bearer",
                        statusCode = 200,
                        latencyMs = 12,
                        summary = "tools/list"
                    )
                )
            )
        }

        OrionMcpStateBus.clearAllLocalOperationalData()
        val after = OrionMcpStateBus.state.value
        assertEquals(0, after.totalToolCalls)
        assertTrue(after.recentCalls.isEmpty())
        assertTrue(after.recentWireLogs.isEmpty())
    }
}
