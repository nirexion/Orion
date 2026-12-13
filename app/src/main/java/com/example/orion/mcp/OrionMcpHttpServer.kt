package com.example.orion.mcp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Embedded Lightweight Kotlin MCP HTTP Server for Android.
 *
 * Implements:
 * - Official Streamable HTTP MCP endpoint: POST /mcp (and DELETE /mcp)
 * - Legacy SSE MCP transport: GET /sse + POST /messages?sessionId=...
 * - Health probe: GET /health
 * - Constant-time Bearer token verification (never wildcard CORS on authenticated routes)
 * - Bounded request headers (16 KB) & body (256 KB) to protect device memory
 * - Real live loopback handshake self-test over TCP/HTTP
 */
class OrionMcpHttpServer(
    private val protocolEngine: OrionMcpProtocolEngine,
    private val bearerTokenProvider: () -> String,
    private val maxRequestsPerMinute: Int = DEFAULT_MAX_REQUESTS_PER_MINUTE
) {
    private data class McpSessionInfo(
        val sessionId: String,
        val clientName: String,
        val createdAtMs: Long,
        @Volatile var lastSeenAtMs: Long,
        @Volatile var requestCount: Int = 1
    )

    private var serverSocket: ServerSocket? = null
    private var serverScope: CoroutineScope? = null
    private var acceptJob: Job? = null

    private val sessions = ConcurrentHashMap<String, McpSessionInfo>() // sessionId -> session metadata
    private val sseStreams = ConcurrentHashMap<String, OutputStream>()
    private val rateWindowMap = ConcurrentHashMap<String, ArrayDeque<Long>>()

    @Volatile
    var boundPort: Int = 0
        private set

    fun isRunning(): Boolean = serverSocket?.isClosed == false

    fun activeSessionCount(): Int {
        pruneExpiredSessions()
        return sessions.size
    }

    fun start(port: Int = 8765): Result<Int> = runCatching {
        stop()
        val socket = ServerSocket(port)
        socket.reuseAddress = true
        serverSocket = socket
        boundPort = socket.localPort

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverScope = scope
        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    continue
                }
                launch { handleClientSocket(client) }
            }
        }
        boundPort
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        sseStreams.values.forEach { runCatching { it.close() } }
        sseStreams.clear()
        sessions.clear()
        rateWindowMap.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        serverScope?.cancel()
        serverScope = null
        boundPort = 0
    }

    private fun pruneExpiredSessions(nowMs: Long = System.currentTimeMillis()) {
        val expired = sessions.entries
            .filter { nowMs - it.value.lastSeenAtMs > SESSION_IDLE_TTL_MS && !sseStreams.containsKey(it.key) }
            .map { it.key }
        expired.forEach { sessions.remove(it) }
    }

    /**
     * Sliding-window rate limiter per client key (sessionId or remote IP).
     * Returns 0 when allowed, or Retry-After seconds when limit is exceeded.
     */
    private fun checkRateLimit(clientKey: String, nowMs: Long = System.currentTimeMillis()): Int {
        val limit = maxRequestsPerMinute.coerceAtLeast(1)
        val queue = rateWindowMap.computeIfAbsent(clientKey) { ArrayDeque() }
        synchronized(queue) {
            val cutoff = nowMs - 60_000L
            while (queue.isNotEmpty() && queue.first() < cutoff) {
                queue.removeFirst()
            }
            if (queue.size >= limit) {
                val oldest = queue.first()
                val retryAfterMs = (oldest + 60_000L - nowMs).coerceAtLeast(1_000L)
                return ((retryAfterMs + 999L) / 1000L).toInt()
            }
            queue.addLast(nowMs)
            return 0
        }
    }

    private suspend fun handleClientSocket(socket: Socket) {
        var keepOpenForSse = false
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val parsed = readHttpRequest(input) ?: return
            val origin = parsed.headers["origin"]
            val allowedOrigin = resolveAllowedOrigin(origin)

            // Handle CORS Preflight
            if (parsed.method == "OPTIONS") {
                writeHttpResponse(
                    output = output,
                    statusCode = 204,
                    statusText = "No Content",
                    contentType = "text/plain",
                    body = "",
                    allowedOrigin = allowedOrigin
                )
                return
            }

            val routePath = normalizeMcpRoute(parsed.path)

            // Public liveness probe (reveals zero sensitive data, no tools executed)
            if (parsed.method == "GET" && routePath == "/health") {
                pruneExpiredSessions()
                val runtime = OrionMcpStateBus.state.value
                val activeName = runtime.sanitizedAddressName
                val healthJson = """{"status":"ok","server":"${OrionMcpProtocolEngine.SERVER_NAME}","addressName":"$activeName","version":"${OrionMcpProtocolEngine.SERVER_VERSION}","auth":"bearer_required","autonomyLevel":${runtime.autonomyLevel},"activeSessions":${sessions.size}}"""
                writeHttpResponse(
                    output = output,
                    statusCode = 200,
                    statusText = "OK",
                    contentType = "application/json; charset=utf-8",
                    body = healthJson,
                    allowedOrigin = allowedOrigin
                )
                return
            }

            // Reject oversized bodies explicitly before parsing
            if (parsed.bodyTooLarge) {
                writeHttpResponse(
                    output = output,
                    statusCode = 413,
                    statusText = "Payload Too Large",
                    contentType = "application/json; charset=utf-8",
                    body = """{"jsonrpc":"2.0","error":{"code":-32013,"message":"Request body exceeds maximum allowed size ($MAX_BODY_BYTES bytes)."}}""",
                    allowedOrigin = allowedOrigin
                )
                return
            }

            // Enforce constant-time Bearer Token Auth on ALL MCP endpoints
            val expectedToken = bearerTokenProvider().trim()
            if (!isAuthorized(parsed.headers["authorization"], expectedToken)) {
                writeHttpResponse(
                    output = output,
                    statusCode = 401,
                    statusText = "Unauthorized",
                    contentType = "application/json; charset=utf-8",
                    body = """{"jsonrpc":"2.0","error":{"code":-32001,"message":"Unauthorized: missing or invalid Authorization: Bearer token"}}""",
                    allowedOrigin = allowedOrigin,
                    extraHeaders = mapOf("WWW-Authenticate" to "Bearer realm=\"orion-mcp\"")
                )
                return
            }

            // Enforce per-session/client sliding-window rate limiting
            val rateKey = parsed.headers["mcp-session-id"]?.trim().orEmpty()
                .ifBlank { socket.inetAddress?.hostAddress ?: "local" }
            val retryAfterSec = checkRateLimit(rateKey)
            if (retryAfterSec > 0) {
                writeHttpResponse(
                    output = output,
                    statusCode = 429,
                    statusText = "Too Many Requests",
                    contentType = "application/json; charset=utf-8",
                    body = """{"jsonrpc":"2.0","error":{"code":-32029,"message":"Rate limit exceeded ($maxRequestsPerMinute req/min). Retry after ${retryAfterSec}s."}}""",
                    allowedOrigin = allowedOrigin,
                    extraHeaders = mapOf("Retry-After" to retryAfterSec.toString())
                )
                return
            }

            pruneExpiredSessions()

            when {
                // 1. Official Streamable HTTP MCP Endpoint (/mcp or /<address-name>/mcp)
                routePath == "/mcp" && parsed.method == "POST" -> {
                    val incomingSessionId = parsed.headers["mcp-session-id"]?.trim().orEmpty()
                    val sessionId = incomingSessionId.ifEmpty { UUID.randomUUID().toString() }
                    val now = System.currentTimeMillis()
                    val existingSession = sessions[sessionId]
                    val existingClient = existingSession?.clientName
                        ?: inferClientNameFromUserAgent(parsed.headers["user-agent"])

                    val rpc = protocolEngine.handleJsonRpc(parsed.body, existingClient)
                    val resolvedClient = rpc.negotiatedClientName ?: existingClient
                    sessions[sessionId] = if (existingSession != null) {
                        existingSession.copy(
                            clientName = resolvedClient,
                            lastSeenAtMs = now,
                            requestCount = existingSession.requestCount + 1
                        )
                    } else {
                        McpSessionInfo(
                            sessionId = sessionId,
                            clientName = resolvedClient,
                            createdAtMs = now,
                            lastSeenAtMs = now
                        )
                    }
                    OrionMcpStateBus.update {
                        it.copy(
                            activeSessionsCount = sessions.size,
                            lastConnectedClient = resolvedClient
                        )
                    }

                    writeHttpResponse(
                        output = output,
                        statusCode = rpc.httpStatus,
                        statusText = if (rpc.httpStatus == 202) "Accepted" else "OK",
                        contentType = "application/json; charset=utf-8",
                        body = rpc.responseJson.orEmpty(),
                        allowedOrigin = allowedOrigin,
                        extraHeaders = mapOf("Mcp-Session-Id" to sessionId)
                    )
                }

                routePath == "/mcp" && parsed.method == "DELETE" -> {
                    val sid = parsed.headers["mcp-session-id"]?.trim().orEmpty()
                    if (sid.isNotEmpty()) {
                        sessions.remove(sid)
                        sseStreams.remove(sid)?.let { runCatching { it.close() } }
                        OrionMcpStateBus.update { it.copy(activeSessionsCount = sessions.size) }
                    }
                    writeHttpResponse(
                        output = output,
                        statusCode = 204,
                        statusText = "No Content",
                        contentType = "text/plain",
                        body = "",
                        allowedOrigin = allowedOrigin
                    )
                }

                // 2. Legacy SSE MCP Endpoint (GET /sse or /<address-name>/sse + POST /messages)
                routePath == "/sse" && parsed.method == "GET" -> {
                    keepOpenForSse = true
                    socket.soTimeout = 0
                    val sessionId = UUID.randomUUID().toString()
                    val now = System.currentTimeMillis()
                    val clientLabel = inferClientNameFromUserAgent(parsed.headers["user-agent"])
                    sessions[sessionId] = McpSessionInfo(
                        sessionId = sessionId,
                        clientName = clientLabel,
                        createdAtMs = now,
                        lastSeenAtMs = now
                    )
                    sseStreams[sessionId] = output
                    OrionMcpStateBus.update {
                        it.copy(
                            activeSessionsCount = sessions.size,
                            lastConnectedClient = clientLabel
                        )
                    }

                    val slugPrefix = parsed.path.removeSuffix("/sse").trimEnd('/')
                    val messagesPath = if (slugPrefix.isEmpty()) "/messages" else "$slugPrefix/messages"
                    val header = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/event-stream; charset=utf-8\r\n")
                        append("Cache-Control: no-cache\r\n")
                        append("Connection: keep-alive\r\n")
                        if (allowedOrigin != null) {
                            append("Access-Control-Allow-Origin: $allowedOrigin\r\n")
                            append("Vary: Origin\r\n")
                        }
                        append("\r\n")
                        append("event: endpoint\n")
                        append("data: $messagesPath?sessionId=$sessionId\n\n")
                    }
                    output.write(header.toByteArray(StandardCharsets.UTF_8))
                    output.flush()

                    // Keep SSE stream alive with periodic comments until client disconnects
                    while (isRunning() && !socket.isClosed) {
                        kotlinx.coroutines.delay(15_000L)
                        try {
                            output.write(": keepalive\n\n".toByteArray(StandardCharsets.UTF_8))
                            output.flush()
                        } catch (_: Exception) {
                            break
                        }
                    }
                    sseStreams.remove(sessionId)
                    sessions.remove(sessionId)
                    OrionMcpStateBus.update { it.copy(activeSessionsCount = sessions.size) }
                }

                routePath == "/messages" && parsed.method == "POST" -> {
                    val sessionId = parsed.queryParams["sessionId"].orEmpty()
                    val now = System.currentTimeMillis()
                    val existing = sessions[sessionId]
                    val clientLabel = existing?.clientName
                        ?: inferClientNameFromUserAgent(parsed.headers["user-agent"])
                    val rpc = protocolEngine.handleJsonRpc(parsed.body, clientLabel)
                    if (rpc.negotiatedClientName != null && sessionId.isNotEmpty()) {
                        sessions[sessionId] = (existing ?: McpSessionInfo(sessionId, clientLabel, now, now))
                            .copy(clientName = rpc.negotiatedClientName, lastSeenAtMs = now)
                    }

                    val sseOut = sseStreams[sessionId]
                    if (sseOut != null && rpc.responseJson != null) {
                        synchronized(sseOut) {
                            runCatching {
                                sseOut.write("event: message\ndata: ${rpc.responseJson}\n\n".toByteArray(StandardCharsets.UTF_8))
                                sseOut.flush()
                            }
                        }
                        writeHttpResponse(
                            output = output,
                            statusCode = 202,
                            statusText = "Accepted",
                            contentType = "application/json; charset=utf-8",
                            body = "",
                            allowedOrigin = allowedOrigin
                        )
                    } else {
                        writeHttpResponse(
                            output = output,
                            statusCode = rpc.httpStatus,
                            statusText = "OK",
                            contentType = "application/json; charset=utf-8",
                            body = rpc.responseJson.orEmpty(),
                            allowedOrigin = allowedOrigin
                        )
                    }
                }

                else -> {
                    writeHttpResponse(
                        output = output,
                        statusCode = 404,
                        statusText = "Not Found",
                        contentType = "application/json; charset=utf-8",
                        body = """{"error":"Not Found. Use POST /mcp (Streamable HTTP) or GET /sse."}""",
                        allowedOrigin = allowedOrigin
                    )
                }
            }
        } catch (_: Exception) {
            // Connection reset or malformed client socket; close cleanly
        } finally {
            if (!keepOpenForSse) {
                runCatching { socket.close() }
            }
        }
    }

    private data class ParsedHttpRequest(
        val method: String,
        val path: String,
        val queryParams: Map<String, String>,
        val headers: Map<String, String>,
        val body: String,
        val bodyTooLarge: Boolean = false
    )

    private fun readHttpRequest(input: BufferedInputStream): ParsedHttpRequest? {
        val headerBytes = ByteArray(MAX_HEADER_BYTES)
        var headerLen = 0
        var matchedEnd = 0
        while (headerLen < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes[headerLen++] = b.toByte()
            if (headerLen >= 4 &&
                headerBytes[headerLen - 4] == '\r'.code.toByte() &&
                headerBytes[headerLen - 3] == '\n'.code.toByte() &&
                headerBytes[headerLen - 2] == '\r'.code.toByte() &&
                headerBytes[headerLen - 1] == '\n'.code.toByte()
            ) {
                matchedEnd = headerLen
                break
            }
        }
        if (matchedEnd == 0) return null

        val headerText = String(headerBytes, 0, matchedEnd, StandardCharsets.UTF_8)
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestLine = lines.first().split(" ")
        if (requestLine.size < 2) return null
        val method = requestLine[0].uppercase()
        val rawTarget = requestLine[1]
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val queryParams = if (qIdx >= 0) {
            rawTarget.substring(qIdx + 1).split("&").mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0) pair.substring(0, eq) to pair.substring(eq + 1) else null
            }.toMap()
        } else {
            emptyMap()
        }

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) {
                val key = lines[i].substring(0, colon).trim().lowercase()
                val value = lines[i].substring(colon + 1).trim()
                headers[key] = value
            }
        }

        val rawContentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (rawContentLength > MAX_BODY_BYTES) {
            return ParsedHttpRequest(method, path, queryParams, headers, "", bodyTooLarge = true)
        }
        val contentLength = rawContentLength.coerceIn(0, MAX_BODY_BYTES)
        val body = if (contentLength > 0) {
            val buf = ByteArray(contentLength)
            var totalRead = 0
            while (totalRead < contentLength) {
                val r = input.read(buf, totalRead, contentLength - totalRead)
                if (r == -1) break
                totalRead += r
            }
            String(buf, 0, totalRead, StandardCharsets.UTF_8)
        } else {
            ""
        }

        return ParsedHttpRequest(method, path, queryParams, headers, body, bodyTooLarge = false)
    }

    private fun writeHttpResponse(
        output: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: String,
        allowedOrigin: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n")
            if (allowedOrigin != null) {
                append("Access-Control-Allow-Origin: $allowedOrigin\r\n")
                append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
                append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id, Accept\r\n")
                append("Access-Control-Expose-Headers: Mcp-Session-Id\r\n")
                append("Vary: Origin\r\n")
            }
            extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bodyBytes.isNotEmpty()) {
            output.write(bodyBytes)
        }
        output.flush()
    }

    companion object {
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 256 * 1024
        const val DEFAULT_MAX_REQUESTS_PER_MINUTE = 60
        private const val SESSION_IDLE_TTL_MS = 30 * 60_000L

        private val ALLOWED_CORS_ORIGINS = setOf(
            "https://chatgpt.com",
            "https://chat.openai.com",
            "https://claude.ai",
            "https://gemini.google.com",
            "https://aistudio.google.com",
            "http://localhost",
            "http://127.0.0.1"
        )

        fun resolveAllowedOrigin(origin: String?): String? {
            val clean = origin?.trim()?.trimEnd('/') ?: return null
            if (clean in ALLOWED_CORS_ORIGINS) return clean
            if (clean.startsWith("http://localhost:") || clean.startsWith("http://127.0.0.1:")) return clean
            return null
        }

        fun isAuthorized(authHeader: String?, expectedToken: String): Boolean {
            if (expectedToken.isBlank()) return false
            val header = authHeader?.trim() ?: return false
            if (!header.startsWith("Bearer ", ignoreCase = true)) return false
            val supplied = header.substring(7).trim()
            if (supplied.isEmpty()) return false
            return MessageDigest.isEqual(
                supplied.toByteArray(StandardCharsets.UTF_8),
                expectedToken.toByteArray(StandardCharsets.UTF_8)
            )
        }

        fun generateSecureBearerToken(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            return "orion_mcp_$encoded"
        }

        fun resolveLocalWifiIpv4(): String {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            return addr.hostAddress ?: "127.0.0.1"
                        }
                    }
                }
                "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }

        private fun inferClientNameFromUserAgent(ua: String?): String {
            val lower = ua.orEmpty().lowercase()
            return when {
                lower.contains("spike") -> "SPIKE LLM Brain"
                lower.contains("openai") || lower.contains("chatgpt") -> "ChatGPT Connector"
                lower.contains("anthropic") || lower.contains("claude") -> "Claude Connector"
                lower.contains("gemini") || lower.contains("google") -> "Gemini Connector"
                lower.contains("okhttp") -> "ORION Self-Test"
                else -> "MCP AI Client"
            }
        }

        private val NAMED_ROUTE_REGEX = Regex("^/[a-z0-9-]{1,32}/(mcp|sse|messages|health)$")

        fun normalizeMcpRoute(rawPath: String): String {
            val trimmed = rawPath.trim().trimEnd('/').ifEmpty { "/" }
            if (trimmed == "/mcp" || trimmed == "/sse" || trimmed == "/messages" || trimmed == "/health") {
                return trimmed
            }
            val match = NAMED_ROUTE_REGEX.matchEntire(trimmed.lowercase())
            if (match != null) {
                return "/${match.groupValues[1]}"
            }
            return trimmed
        }

        /**
         * Live TCP/HTTP Loopback Self-Test: runs a genuine MCP handshake (`initialize` -> `tools/list`)
         * against the running local Android MCP server on 127.0.0.1.
         * Explicitly validates LOCAL connectivity only (separate from external tunnel reachability).
         */
        suspend fun runLocalHandshakeSelfTest(
            port: Int,
            bearerToken: String,
            addressName: String = "orion.open"
        ): Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .build()
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val url = "http://127.0.0.1:$port/mcp"

                // 1. initialize
                val initBody = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","clientInfo":{"name":"ORION Self-Test","version":"2.0"}}}"""
                val initReq = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $bearerToken")
                    .addHeader("Accept", "application/json")
                    .post(initBody.toRequestBody(mediaType))
                    .build()
                val sessionId = client.newCall(initReq).execute().use { resp ->
                    if (!resp.isSuccessful) error("Initialize failed with HTTP ${resp.code}")
                    resp.header("Mcp-Session-Id").orEmpty()
                }

                // 2. tools/list
                val listBody = """{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}"""
                val listReq = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $bearerToken")
                    .apply { if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId) }
                    .post(listBody.toRequestBody(mediaType))
                    .build()
                val listJson = client.newCall(listReq).execute().use { resp ->
                    if (!resp.isSuccessful) error("tools/list failed with HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
                val requiredTools = listOf(
                    "observe_screen", "tap_element", "long_press_element", "type_text",
                    "swipe", "swipe_or_scroll", "press_back", "open_app", "open_url",
                    "get_device_status", "get_installed_apps", "execute_workflow",
                    "stop_workflow", "get_workflow_status", "get_accessibility_tree"
                )
                val matchedCount = requiredTools.count { tool ->
                    Regex("\"name\"\\s*:\\s*\"$tool\"").containsMatchIn(listJson)
                }

                val label = addressName.trim().ifBlank { "127.0.0.1:$port" }
                "Local Loopback OK • $label • $matchedCount/15 core Android MCP tools verified on 127.0.0.1:$port"
            }
        }

        /**
         * Validates EXTERNAL connectivity of a configured domain or HTTPS tunnel endpoint
         * (e.g., https://xyz.trycloudflare.com/mcp or http://orion.open/mcp) separately
         * from local loopback health so unreachable DNS/tunnels are reported honestly.
         */
        suspend fun probeExternalEndpointReachability(
            endpointUrl: String,
            bearerToken: String
        ): Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                val clean = endpointUrl.trim()
                if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                    error("Endpoint must start with http:// or https://")
                }
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(6, TimeUnit.SECONDS)
                    .build()
                val healthUrl = clean.removeSuffix("/mcp").trimEnd('/') + "/health"
                val started = System.currentTimeMillis()
                val req = Request.Builder()
                    .url(healthUrl)
                    .apply { if (bearerToken.isNotBlank()) addHeader("Authorization", "Bearer $bearerToken") }
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val elapsed = System.currentTimeMillis() - started
                    if (!resp.isSuccessful) {
                        error("External endpoint $healthUrl returned HTTP ${resp.code} (${elapsed}ms)")
                    }
                    "External endpoint reachable • $healthUrl (HTTP ${resp.code} in ${elapsed}ms)"
                }
            }
        }
    }
}
