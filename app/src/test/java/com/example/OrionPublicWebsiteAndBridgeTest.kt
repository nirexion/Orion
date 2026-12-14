package com.example

import com.example.orion.mcp.McpToolHandler
import com.example.orion.mcp.McpToolResult
import com.example.orion.mcp.OrionMcpHttpServer
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpStateBus
import com.example.orion.mcp.OrionPublicRelayBridge
import com.example.orion.mcp.PublicBridgeStatus
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * End-to-end verification of ORION's non-local Public Website Portal + Outbound WebSocket Cloud Bridge.
 *
 * Verifies:
 * 1. Live Website HTML portal served at GET / with forwarded public HTTPS origin, strict CSP, and zero secret leakage.
 * 2. Strict URL validation & scheme enforcement for public HTTPS gateways.
 * 3. Real OkHttp WebSocket Reverse-Bridge (OrionPublicRelayBridge) connecting to an RFC 6455 Gateway,
 *    verifying X-Orion-Bridge-Secret auth, tunneling GET /, GET /health, GET /.well-known/oauth-protected-resource,
 *    and authenticated POST /mcp (initialize, tools/list, search) end-to-end, plus Emergency Stop teardown.
 */
class OrionPublicWebsiteAndBridgeTest {

    private val testToken = "orion_mcp_public_bridge_test_token_7890"
    private val testBridgeSecret = "orion_bridge_secret_xyz_987654"
    private lateinit var server: OrionMcpHttpServer
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val fakeHandler = object : McpToolHandler {
        override suspend fun executeTool(
            toolName: String,
            arguments: Map<String, Any?>,
            clientName: String
        ): McpToolResult {
            return when (toolName) {
                "search" -> McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to """{"results":[{"id":"orion://device/status","title":"Android Device Status","url":"orion://device/status"}]}""")),
                    structuredContent = mapOf(
                        "results" to listOf(
                            mapOf("id" to "orion://device/status", "title" to "Android Device Status", "url" to "orion://device/status")
                        )
                    )
                )
                else -> McpToolResult(
                    content = listOf(mapOf("type" to "text", "text" to "VERIFIED: $toolName"))
                )
            }
        }

        override suspend fun readResource(uri: String, clientName: String): Pair<String, String> {
            return "application/json" to """{"uri":"$uri","status":"ok"}"""
        }
    }

    @Before
    fun setUp() {
        OrionMcpStateBus.clearEmergencyStop()
        OrionMcpStateBus.update {
            it.copy(
                isRunning = true,
                addressName = "orion-public",
                autonomyLevel = 2,
                recentWireLogs = emptyList()
            )
        }
        server = OrionMcpHttpServer(
            protocolEngine = OrionMcpProtocolEngine(fakeHandler),
            bearerTokenProvider = { testToken }
        )
        server.start(0).getOrThrow()
    }

    @After
    fun tearDown() {
        OrionMcpStateBus.onDisconnectPublicBridgeRequested = null
        OrionMcpStateBus.clearEmergencyStop()
        server.stop()
    }

    @Test
    fun liveWebsitePortalServesHtmlWithForwardedPublicOriginAndZeroTokenLeak() {
        val req = Request.Builder()
            .url("http://127.0.0.1:${server.boundPort}/")
            .addHeader("X-Forwarded-Proto", "https")
            .addHeader("X-Forwarded-Host", "orion-mcp.nirexion.workers.dev")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
            assertTrue(resp.header("Content-Type").orEmpty().contains("text/html"))
            assertTrue(resp.header("Content-Security-Policy").orEmpty().contains("frame-ancestors 'none'"))
            assertEquals("nosniff", resp.header("X-Content-Type-Options"))
            val html = resp.body?.string().orEmpty()
            assertTrue(html.contains("ORION ANDROID MCP"))
            assertTrue(html.contains("https://orion-mcp.nirexion.workers.dev/mcp"))
            assertTrue(html.contains("https://orion-mcp.nirexion.workers.dev/.well-known/oauth-protected-resource"))
            assertFalse("Pairing token must never appear in website HTML", html.contains(testToken))
        }
    }

    @Test
    fun publicGatewayUrlNormalizationEnforcesHttpsAndBlocksUnsafeSchemes() {
        assertEquals(
            "https://orion-mcp.nirexion.workers.dev",
            OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("https://orion-mcp.nirexion.workers.dev/mcp")
        )
        assertEquals(
            "https://orion.open",
            OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("orion.open")
        )
        assertEquals(
            "http://127.0.0.1:8080",
            OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("http://127.0.0.1:8080")
        )
        assertNull(OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("http://insecure-public-domain.com"))
        assertNull(OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("javascript:alert(1)"))
        assertNull(OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("file:///etc/passwd"))
        assertNull(OrionPublicRelayBridge.normalizePublicGatewayBaseUrl("   "))
    }

    @Test
    fun endToEndRealWebSocketCloudGatewayBridgeServesWebsiteOAuthAndMcp() = runBlocking {
        val gateway = TestRfc6455GatewayServer(expectedBridgeSecret = testBridgeSecret)
        val gatewayPort = gateway.start()
        val gatewayBase = "http://127.0.0.1:$gatewayPort"

        val connectedLatch = CountDownLatch(1)
        val disconnectedLatch = CountDownLatch(1)
        val bridge = OrionPublicRelayBridge(
            httpServer = server,
            bridgeSecretProvider = { testBridgeSecret },
            deviceSlugProvider = { "orion-test-phone" },
            onStatusChanged = { status, _, _, _ ->
                if (status == PublicBridgeStatus.LIVE_PUBLIC) connectedLatch.countDown()
                if (status == PublicBridgeStatus.OFFLINE) disconnectedLatch.countDown()
            }
        )

        try {
            // 1. Before Android connects, gateway returns 503 on /mcp
            httpClient.newCall(
                Request.Builder().url("$gatewayBase/mcp").post("{}".toRequestBody("application/json".toMediaType())).build()
            ).execute().use { resp ->
                assertEquals(503, resp.code)
            }

            // 2. Connect real OkHttp WebSocket bridge from Android to Gateway
            bridge.connect(gatewayBase).getOrThrow()
            assertTrue("WebSocket bridge did not reach LIVE_PUBLIC", connectedLatch.await(6, TimeUnit.SECONDS))
            assertTrue(bridge.isConnected())

            // 3. Verify GET / Website Portal travels across the WebSocket bridge
            httpClient.newCall(Request.Builder().url("$gatewayBase/").get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val html = resp.body?.string().orEmpty()
                assertTrue(html.contains("ORION ANDROID MCP"))
                assertTrue(html.contains("$gatewayBase/mcp"))
            }

            // 4. Verify full 6-check Website + OAuth 2.1 + ChatGPT MCP conformance suite through the gateway!
            val checks = OrionMcpHttpServer.runChatGptConformanceSuite(
                port = server.boundPort,
                bearerToken = testToken,
                baseUrlOverride = gatewayBase
            )
            assertEquals(6, checks.size)
            assertTrue(
                "All 6 conformance checks must pass over public bridge: ${checks.filterNot { it.passed }}",
                checks.all { it.passed }
            )

            // 5. Verify authenticated POST /mcp tools/call (search) through the gateway
            val searchReq = Request.Builder()
                .url("$gatewayBase/mcp")
                .addHeader("Authorization", "Bearer $testToken")
                .post("""{"jsonrpc":"2.0","id":77,"method":"tools/call","params":{"name":"search","arguments":{"query":"status"}}}""".toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(searchReq).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("orion://device/status"))
                assertTrue(body.contains("structuredContent"))
            }

            // 6. Verify Emergency Stop immediately disconnects the outbound WebSocket bridge
            OrionMcpStateBus.onDisconnectPublicBridgeRequested = { bridge.disconnect("Emergency Stop") }
            OrionMcpStateBus.triggerEmergencyStop()
            assertTrue("Bridge should disconnect on Emergency Stop", disconnectedLatch.await(4, TimeUnit.SECONDS))
            assertFalse(bridge.isConnected())
        } finally {
            bridge.shutdown()
            gateway.stop()
        }
    }

    /**
     * Minimal RFC 6455 WebSocket + HTTP Reverse-Bridge Gateway implemented in pure JVM
     * matching `orion-cloud-gateway/node/server.mjs` and `cloudflare/worker.js`.
     */
    private class TestRfc6455GatewayServer(
        private val expectedBridgeSecret: String
    ) {
        private val moshi = Moshi.Builder().build()
        private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

        private var serverSocket: ServerSocket? = null
        @Volatile private var running = false
        @Volatile private var deviceOut: OutputStream? = null
        @Volatile private var deviceSocket: Socket? = null
        private val pending = ConcurrentHashMap<String, CompletableFuture<Map<String, Any?>>>()

        fun start(): Int {
            val ss = ServerSocket(0)
            serverSocket = ss
            running = true
            thread(isDaemon = true, name = "test-gateway-accept") {
                while (running && !ss.isClosed) {
                    val sock = try { ss.accept() } catch (_: Exception) { break }
                    thread(isDaemon = true, name = "test-gateway-conn") { handleSocket(sock) }
                }
            }
            return ss.localPort
        }

        fun stop() {
            running = false
            runCatching { deviceSocket?.close() }
            runCatching { serverSocket?.close() }
        }

        private fun handleSocket(socket: Socket) {
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val headerBlock = readHeaders(input) ?: run { runCatching { socket.close() }; return }
            val lines = headerBlock.split("\r\n").filter { it.isNotEmpty() }
            if (lines.isEmpty()) { runCatching { socket.close() }; return }
            val parts = lines.first().split(" ")
            val method = parts.getOrElse(0) { "GET" }.uppercase()
            val rawTarget = parts.getOrElse(1) { "/" }
            val path = rawTarget.substringBefore('?')
            val headers = lines.drop(1).mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim() else null
            }.toMap()

            if (path == "/bridge/connect" && headers["upgrade"]?.equals("websocket", ignoreCase = true) == true) {
                if (headers["x-orion-bridge-secret"] != expectedBridgeSecret) {
                    output.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    output.flush()
                    socket.close()
                    return
                }
                val wsKey = headers["sec-websocket-key"].orEmpty()
                val accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1")
                        .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(StandardCharsets.UTF_8))
                )
                output.write(
                    ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n")
                        .toByteArray(StandardCharsets.UTF_8)
                )
                output.flush()
                deviceSocket = socket
                deviceOut = output
                readWsLoop(input, output)
                if (deviceSocket === socket) {
                    deviceSocket = null
                    deviceOut = null
                }
                runCatching { socket.close() }
                return
            }

            // Standard public HTTP request forwarded over WebSocket bridge
            val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = ByteArray(contentLen)
            var read = 0
            while (read < contentLen) {
                val r = input.read(bodyBytes, read, contentLen - read)
                if (r == -1) break
                read += r
            }
            val bodyStr = String(bodyBytes, 0, read, StandardCharsets.UTF_8)

            val wsOut = deviceOut
            if (wsOut == null) {
                val errBody = """{"error":"device_offline"}"""
                writeHttp(output, 503, "Service Unavailable", mapOf("Content-Type" to "application/json"), errBody)
                socket.close()
                return
            }

            val reqId = UUID.randomUUID().toString()
            val future = CompletableFuture<Map<String, Any?>>()
            pending[reqId] = future

            val host = headers["host"] ?: "127.0.0.1:${serverSocket?.localPort}"
            val forwardedHeaders = headers.toMutableMap().apply {
                put("x-forwarded-proto", "http")
                put("x-forwarded-host", host)
            }
            val envelope = mapAdapter.toJson(
                linkedMapOf(
                    "type" to "http_request",
                    "requestId" to reqId,
                    "method" to method,
                    "path" to path,
                    "query" to emptyMap<String, String>(),
                    "headers" to forwardedHeaders,
                    "body" to bodyStr
                )
            )
            synchronized(wsOut) {
                writeWsFrame(wsOut, 0x1, envelope.toByteArray(StandardCharsets.UTF_8))
            }

            val reply = runCatching { future.get(10, TimeUnit.SECONDS) }.getOrNull()
            pending.remove(reqId)
            if (reply == null) {
                writeHttp(output, 504, "Gateway Timeout", mapOf("Content-Type" to "application/json"), """{"error":"timeout"}""")
            } else {
                val status = (reply["statusCode"] as? Number)?.toInt() ?: 200
                val statusText = reply["statusText"]?.toString() ?: "OK"
                val replyHeaders = (reply["headers"] as? Map<*, *>)
                    ?.entries
                    ?.mapNotNull { (k, v) -> if (k != null && v != null) k.toString() to v.toString() else null }
                    ?.toMap() ?: mapOf("Content-Type" to (reply["contentType"]?.toString() ?: "application/json"))
                val replyBody = reply["body"]?.toString().orEmpty()
                writeHttp(output, status, statusText, replyHeaders, replyBody)
            }
            socket.close()
        }

        private fun readWsLoop(input: InputStream, output: OutputStream) {
            try {
                while (running) {
                    val b0 = input.read()
                    if (b0 == -1) break
                    val b1 = input.read()
                    if (b1 == -1) break
                    val opcode = b0 and 0x0f
                    val masked = (b1 and 0x80) != 0
                    var len = (b1 and 0x7f).toLong()
                    if (len == 126L) {
                        len = ((input.read() shl 8) or input.read()).toLong()
                    } else if (len == 127L) {
                        len = 0L
                        repeat(8) { len = (len shl 8) or input.read().toLong() }
                    }
                    val mask = if (masked) ByteArray(4) { input.read().toByte() } else null
                    val payload = ByteArray(len.toInt())
                    var read = 0
                    while (read < payload.size) {
                        val r = input.read(payload, read, payload.size - read)
                        if (r == -1) return
                        read += r
                    }
                    if (mask != null) {
                        for (i in payload.indices) {
                            payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                        }
                    }
                    when (opcode) {
                        0x8 -> break // Close
                        0x9 -> synchronized(output) { writeWsFrame(output, 0xA, payload) } // Ping -> Pong
                        0x1 -> {
                            val text = String(payload, StandardCharsets.UTF_8)
                            val msg = runCatching { mapAdapter.fromJson(text) }.getOrNull() ?: continue
                            if (msg["type"] == "http_response") {
                                val id = msg["requestId"]?.toString().orEmpty()
                                pending[id]?.complete(msg)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Socket closed
            }
        }

        private fun writeWsFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
            val header = ByteArrayOutputStream()
            header.write(0x80 or (opcode and 0x0f))
            when {
                payload.size < 126 -> header.write(payload.size)
                payload.size < 65536 -> {
                    header.write(126)
                    header.write((payload.size ushr 8) and 0xff)
                    header.write(payload.size and 0xff)
                }
                else -> {
                    header.write(127)
                    val len64 = payload.size.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        header.write(((len64 ushr shift) and 0xff).toInt())
                    }
                }
            }
            out.write(header.toByteArray())
            out.write(payload)
            out.flush()
        }

        private fun readHeaders(input: BufferedInputStream): String? {
            val out = ByteArrayOutputStream()
            var matched = 0
            val seq = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
            while (out.size() < 16384) {
                val b = input.read()
                if (b == -1) return null
                out.write(b)
                matched = if (b.toByte() == seq[matched]) matched + 1 else if (b.toByte() == seq[0]) 1 else 0
                if (matched == 4) break
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }

        private fun writeHttp(
            out: OutputStream,
            status: Int,
            statusText: String,
            headers: Map<String, String>,
            body: String
        ) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            val sb = StringBuilder()
            sb.append("HTTP/1.1 $status $statusText\r\n")
            headers.forEach { (k, v) ->
                if (!k.equals("content-length", true) && !k.equals("connection", true)) {
                    sb.append("$k: $v\r\n")
                }
            }
            sb.append("Content-Length: ${bytes.size}\r\n")
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
            out.write(bytes)
            out.flush()
        }
    }
}
