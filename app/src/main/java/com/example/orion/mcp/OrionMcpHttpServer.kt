package com.example.orion.mcp

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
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
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class McpConformanceCheckResult(
    val id: String,
    val label: String,
    val passed: Boolean,
    val httpStatus: Int,
    val latencyMs: Long,
    val detail: String
)

data class McpInspectorCallResult(
    val ok: Boolean,
    val httpStatus: Int,
    val latencyMs: Long,
    val protocolVersion: String,
    val sessionId: String,
    val requestJson: String,
    val responseJson: String,
    val errorDetail: String? = null
)

/**
 * Transport-agnostic HTTP request/response envelope shared between the direct TCP socket server
 * and the non-local outbound WebSocket Cloud Bridge (OrionPublicRelayBridge).
 */
data class InboundHttpRequest(
    val method: String,
    val path: String,
    val queryParams: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val bodyTooLarge: Boolean = false
)

data class OutboundHttpResponse(
    val statusCode: Int,
    val statusText: String,
    val contentType: String,
    val body: String,
    val extraHeaders: Map<String, String> = emptyMap(),
    val allowedOrigin: String? = null
)

/**
 * Embedded Production Kotlin MCP HTTP Server for Android (ChatGPT / Claude / Gemini / SPIKE).
 *
 * Implements:
 * - Official Streamable HTTP MCP endpoint: POST /mcp, GET /mcp (SSE stream), DELETE /mcp
 * - Full OAuth 2.1 Discovery & Authorization:
 *   - GET /.well-known/oauth-protected-resource (+ /mcp)
 *   - GET /.well-known/oauth-authorization-server
 *   - POST /oauth/register (RFC 7591 Dynamic Client Registration)
 *   - GET & POST /oauth/authorize (PKCE S256 consent + single-use auth code)
 *   - POST /oauth/token & POST /oauth/revoke
 * - Direct Constant-Time Bearer Token Auth alongside OAuth 2.1 Access Tokens
 * - RFC 9112 Chunked Transfer-Encoding & Content-Length body decoding (256 KB cap -> 413)
 * - Sliding-window rate limiting (429 + Retry-After) & 30-min idle session TTL
 * - Legacy SSE transport: GET /sse + POST /messages?sessionId=...
 * - Live redacted wire telemetry published to OrionMcpStateBus
 */
class OrionMcpHttpServer(
    private val protocolEngine: OrionMcpProtocolEngine,
    private val bearerTokenProvider: () -> String,
    private val maxRequestsPerMinute: Int = DEFAULT_MAX_REQUESTS_PER_MINUTE,
    val oauthEngine: OrionMcpOAuthEngine = OrionMcpOAuthEngine(bearerTokenProvider)
) {
    private data class McpSessionInfo(
        val sessionId: String,
        val clientName: String,
        val protocolVersion: String,
        val authMode: String,
        val authFingerprint: String,
        val createdAtMs: Long,
        @Volatile var lastSeenAtMs: Long,
        @Volatile var requestCount: Int = 1
    )

    private data class AuthOutcome(
        val authorized: Boolean,
        val authMode: String, // "OAuth 2.1" or "Bearer" or "Rejected"
        val clientNameHint: String? = null,
        val authFingerprint: String = ""
    )

    private var serverSocket: ServerSocket? = null
    private var serverScope: CoroutineScope? = null
    private var acceptJob: Job? = null

    private val sessions = ConcurrentHashMap<String, McpSessionInfo>()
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

    fun revokeAllOAuthTokens() {
        oauthEngine.revokeAllTokens()
        syncOAuthStateToBus()
    }

    private fun syncOAuthStateToBus() {
        val clients = oauthEngine.activeClientsSnapshot()
        OrionMcpStateBus.update {
            it.copy(
                oauthActiveTokensCount = clients.size,
                oauthActiveClients = clients
            )
        }
    }

    fun start(port: Int = 8765): Result<Int> = runCatching {
        stop()
        val socket = ServerSocket(port)
        socket.reuseAddress = true
        serverSocket = socket
        boundPort = socket.localPort

        OrionMcpStateBus.onRevokeAllOAuthTokensRequested = {
            oauthEngine.revokeAllTokens()
        }
        OrionMcpStateBus.onClearSessionsRequested = {
            sseStreams.values.forEach { runCatching { it.close() } }
            sseStreams.clear()
            sessions.clear()
        }
        OrionMcpStateBus.onRevokeSessionRequested = { sessionId ->
            sessions.remove(sessionId)
            sseStreams.remove(sessionId)?.let { runCatching { it.close() } }
            syncSessionsToBus()
        }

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
        oauthEngine.revokeAllTokens()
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

    private fun syncSessionsToBus(lastClient: String? = null) {
        val snapshots = sessions.values
            .sortedByDescending { it.lastSeenAtMs }
            .take(16)
            .map {
                ConnectedMcpClientSnapshot(
                    sessionId = it.sessionId,
                    clientName = it.clientName,
                    protocolVersion = it.protocolVersion,
                    authMode = it.authMode,
                    lastSeenAtMs = it.lastSeenAtMs,
                    requestCount = it.requestCount
                )
            }
        OrionMcpStateBus.update {
            it.copy(
                activeSessionsCount = sessions.size,
                connectedClients = snapshots,
                lastConnectedClient = lastClient ?: it.lastConnectedClient
            )
        }
    }

    private fun checkRateLimit(
        clientKey: String,
        limitOverride: Int = maxRequestsPerMinute,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val limit = limitOverride.coerceAtLeast(1)
        if (rateWindowMap.size > MAX_RATE_KEYS) {
            val cutoff = nowMs - 60_000L
            rateWindowMap.entries.removeIf { entry ->
                synchronized(entry.value) {
                    while (entry.value.isNotEmpty() && entry.value.first() < cutoff) {
                        entry.value.removeFirst()
                    }
                    entry.value.isEmpty()
                }
            }
            while (rateWindowMap.size > MAX_RATE_KEYS) {
                val firstKey = rateWindowMap.keys.firstOrNull() ?: break
                rateWindowMap.remove(firstKey)
            }
        }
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

    private fun resolveRequestOrigin(headers: Map<String, String>): String {
        val forwardedProto = headers["x-forwarded-proto"]?.substringBefore(',')?.trim()?.lowercase()
        val proto = if (forwardedProto == "https" || forwardedProto == "http") forwardedProto else "http"
        val forwardedHost = headers["x-forwarded-host"]?.substringBefore(',')?.trim()
        val rawHost = forwardedHost?.ifBlank { null }
            ?: headers["host"]?.trim()?.ifBlank { null }
        val safeHost = rawHost?.takeIf { SAFE_HOST_REGEX.matches(it) } ?: "127.0.0.1:$boundPort"
        return "$proto://$safeHost"
    }

    private fun authenticateRequest(
        authHeader: String?,
        canonicalResource: String
    ): AuthOutcome {
        val header = authHeader?.trim().orEmpty()
        if (!header.startsWith("Bearer ", ignoreCase = true)) {
            return AuthOutcome(authorized = false, authMode = "Rejected")
        }
        val supplied = header.substring(7).trim()
        if (supplied.isEmpty()) {
            return AuthOutcome(authorized = false, authMode = "Rejected")
        }
        val fingerprint = tokenFingerprint(supplied)

        // 1. Check OAuth 2.1 issued access token (audience-bound)
        val oauthSession = oauthEngine.verifyAccessToken(supplied, canonicalResource)
        if (oauthSession != null) {
            return AuthOutcome(
                authorized = true,
                authMode = "OAuth 2.1",
                clientNameHint = oauthSession.clientName,
                authFingerprint = fingerprint
            )
        }

        // 2. Check direct constant-time ORION pairing Bearer token
        val expectedToken = bearerTokenProvider().trim()
        if (isAuthorized(header, expectedToken)) {
            return AuthOutcome(
                authorized = true,
                authMode = "Bearer",
                authFingerprint = fingerprint
            )
        }

        return AuthOutcome(authorized = false, authMode = "Rejected")
    }

    private fun logWire(
        method: String,
        path: String,
        client: String,
        authMode: String,
        statusCode: Int,
        startedAtMs: Long,
        summary: String
    ) {
        val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
        OrionMcpStateBus.recordWireLog(
            McpWireLogEntry(
                httpMethod = method,
                path = path,
                clientName = client,
                authMode = authMode,
                statusCode = statusCode,
                latencyMs = elapsed,
                summary = AndroidMcpToolExecutor.redactSensitiveTokens(summary).take(140)
            )
        )
    }

    /**
     * Dispatches any standard request/response HTTP call (Website Portal, OAuth 2.1, Health,
     * POST /mcp, DELETE /mcp, POST /messages) identically for both direct TCP sockets and
     * public HTTPS requests tunneled from the Cloud Edge Gateway over WebSocket.
     */
    suspend fun dispatchHttpRequest(
        req: InboundHttpRequest,
        remoteAddress: String = "bridge"
    ): OutboundHttpResponse {
        val startedAtMs = System.currentTimeMillis()
        val normalizedHeaders = req.headers.entries.associate { (k, v) -> k.lowercase() to v }
        val serverOrigin = resolveRequestOrigin(normalizedHeaders)
        val allowedOrigin = resolveAllowedOrigin(normalizedHeaders["origin"], serverOrigin)
        val routePath = normalizeMcpRoute(req.path)
        val uaClient = inferClientNameFromUserAgent(normalizedHeaders["user-agent"])

        if (req.method == "OPTIONS") {
            return OutboundHttpResponse(
                statusCode = 204,
                statusText = "No Content",
                contentType = "text/plain",
                body = "",
                allowedOrigin = allowedOrigin
            )
        }

        if (req.bodyTooLarge || req.body.toByteArray(StandardCharsets.UTF_8).size > MAX_BODY_BYTES) {
            logWire(req.method, routePath, uaClient, "Rejected", 413, startedAtMs, "Body exceeded 256 KB limit")
            return OutboundHttpResponse(
                statusCode = 413,
                statusText = "Payload Too Large",
                contentType = "application/json; charset=utf-8",
                body = """{"jsonrpc":"2.0","error":{"code":-32013,"message":"Request body exceeds maximum allowed size ($MAX_BODY_BYTES bytes)."}}""",
                allowedOrigin = allowedOrigin
            )
        }

        // --- PUBLIC WEBSITE PORTAL & DISCOVERY / OAUTH 2.1 ROUTES ---

        if ((req.method == "GET" || req.method == "HEAD") &&
            (routePath == "/" || routePath == "/index.html" || routePath == "/portal")
        ) {
            val runtime = OrionMcpStateBus.state.value
            val html = if (req.method == "HEAD") "" else OrionMcpWebPortal.buildWebsiteHtml(serverOrigin, runtime)
            logWire(req.method, routePath, uaClient, "Public", 200, startedAtMs, "ORION Website Portal served")
            return OutboundHttpResponse(
                statusCode = 200,
                statusText = "OK",
                contentType = "text/html; charset=utf-8",
                body = html,
                extraHeaders = mapOf(
                    "Content-Security-Policy" to "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'",
                    "X-Content-Type-Options" to "nosniff",
                    "Referrer-Policy" to "no-referrer",
                    "Cache-Control" to "no-store"
                ),
                allowedOrigin = allowedOrigin
            )
        }

        if (req.method == "GET" && routePath == "/health") {
            pruneExpiredSessions()
            val runtime = OrionMcpStateBus.state.value
            val activeName = runtime.sanitizedAddressName
            val toolCount = OrionMcpProtocolEngine.buildToolDefinitions().size
            val healthJson = healthJsonAdapter.toJson(
                linkedMapOf(
                    "status" to "ok",
                    "server" to OrionMcpProtocolEngine.SERVER_NAME,
                    "addressName" to activeName,
                    "version" to OrionMcpProtocolEngine.SERVER_VERSION,
                    "protocolVersion" to OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION,
                    "website" to "$serverOrigin/",
                    "mcpEndpoint" to "$serverOrigin/mcp",
                    "auth" to listOf("oauth2.1", "bearer"),
                    "toolCount" to toolCount,
                    "autonomyLevel" to runtime.autonomyLevel,
                    "activeSessions" to sessions.size,
                    "oauthTokens" to oauthEngine.activeAccessTokenCount()
                )
            )
            logWire("GET", "/health", uaClient, "Public", 200, startedAtMs, "Health probe OK")
            return OutboundHttpResponse(
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = healthJson,
                allowedOrigin = allowedOrigin
            )
        }

        if (req.method == "GET" && (routePath == "/.well-known/oauth-protected-resource" ||
                routePath == "/.well-known/oauth-protected-resource/mcp")
        ) {
            val metadata = oauthEngine.buildProtectedResourceMetadata(serverOrigin, "/mcp")
            logWire("GET", routePath, uaClient, "Public", 200, startedAtMs, "RFC 9728 Protected Resource metadata")
            return OutboundHttpResponse(
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = metadata,
                allowedOrigin = allowedOrigin
            )
        }

        if (req.method == "GET" && (routePath == "/.well-known/oauth-authorization-server" ||
                routePath == "/.well-known/openid-configuration")
        ) {
            val metadata = oauthEngine.buildAuthorizationServerMetadata(serverOrigin)
            logWire("GET", routePath, uaClient, "Public", 200, startedAtMs, "RFC 8414 OAuth 2.1 AS metadata")
            return OutboundHttpResponse(
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = metadata,
                allowedOrigin = allowedOrigin
            )
        }

        if (routePath.startsWith("/oauth/")) {
            val authRetry = checkRateLimit("oauth:$remoteAddress", limitOverride = AUTH_RATE_LIMIT_PER_MIN)
            if (authRetry > 0) {
                logWire(req.method, routePath, uaClient, "RateLimit", 429, startedAtMs, "OAuth rate limit exceeded")
                return OutboundHttpResponse(
                    statusCode = 429,
                    statusText = "Too Many Requests",
                    contentType = "application/json; charset=utf-8",
                    body = """{"error":"rate_limited","error_description":"Too many OAuth requests. Retry later."}""",
                    extraHeaders = mapOf("Retry-After" to authRetry.toString()),
                    allowedOrigin = allowedOrigin
                )
            }
        }

        if (req.method == "POST" && routePath == "/oauth/register") {
            val reply = oauthEngine.handleDynamicClientRegistration(req.body)
            logWire("POST", "/oauth/register", uaClient, "OAuth 2.1", reply.statusCode, startedAtMs, "Dynamic Client Registration")
            return reply.toOutbound(allowedOrigin)
        }

        if (req.method == "GET" && routePath == "/oauth/authorize") {
            val reply = oauthEngine.handleAuthorizeGet(req.queryParams, serverOrigin)
            logWire("GET", "/oauth/authorize", uaClient, "OAuth 2.1", reply.statusCode, startedAtMs, "OAuth consent page served")
            return reply.toOutbound(allowedOrigin)
        }

        if (req.method == "POST" && routePath == "/oauth/authorize") {
            val reply = oauthEngine.handleAuthorizePost(req.body, normalizedHeaders["content-type"].orEmpty())
            logWire("POST", "/oauth/authorize", uaClient, "OAuth 2.1", reply.statusCode, startedAtMs, "OAuth consent decision")
            return reply.toOutbound(allowedOrigin)
        }

        if (req.method == "POST" && routePath == "/oauth/token") {
            val reply = oauthEngine.handleTokenPost(
                rawBody = req.body,
                contentType = normalizedHeaders["content-type"].orEmpty(),
                canonicalResource = "$serverOrigin/mcp"
            )
            if (reply.statusCode == 200) syncOAuthStateToBus()
            logWire("POST", "/oauth/token", uaClient, "OAuth 2.1", reply.statusCode, startedAtMs, "OAuth 2.1 token exchange")
            return reply.toOutbound(allowedOrigin)
        }

        if (req.method == "POST" && routePath == "/oauth/revoke") {
            val reply = oauthEngine.handleRevokePost(req.body, normalizedHeaders["content-type"].orEmpty())
            syncOAuthStateToBus()
            logWire("POST", "/oauth/revoke", uaClient, "OAuth 2.1", reply.statusCode, startedAtMs, "OAuth token revoked")
            return reply.toOutbound(allowedOrigin)
        }

        // --- AUTHENTICATED MCP ENDPOINTS (OAuth 2.1 Access Token OR Direct Bearer Token) ---

        val canonicalResource = "$serverOrigin/mcp"
        val authOutcome = authenticateRequest(normalizedHeaders["authorization"], canonicalResource)
        if (!authOutcome.authorized) {
            logWire(req.method, routePath, uaClient, "Rejected", 401, startedAtMs, "401 + WWW-Authenticate OAuth discovery")
            return OutboundHttpResponse(
                statusCode = 401,
                statusText = "Unauthorized",
                contentType = "application/json; charset=utf-8",
                body = """{"jsonrpc":"2.0","error":{"code":-32001,"message":"Unauthorized: provide a valid OAuth 2.1 access token or Authorization: Bearer pairing token."}}""",
                extraHeaders = mapOf("WWW-Authenticate" to oauthEngine.buildWwwAuthenticateHeader(serverOrigin)),
                allowedOrigin = allowedOrigin
            )
        }

        val rateKey = "api:$remoteAddress"
        val retryAfterSec = checkRateLimit(rateKey)
        if (retryAfterSec > 0) {
            logWire(req.method, routePath, authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 429, startedAtMs, "Rate limit exceeded")
            return OutboundHttpResponse(
                statusCode = 429,
                statusText = "Too Many Requests",
                contentType = "application/json; charset=utf-8",
                body = """{"jsonrpc":"2.0","error":{"code":-32029,"message":"Rate limit exceeded ($maxRequestsPerMinute req/min). Retry after ${retryAfterSec}s."}}""",
                extraHeaders = mapOf("Retry-After" to retryAfterSec.toString()),
                allowedOrigin = allowedOrigin
            )
        }

        pruneExpiredSessions()

        return when {
            routePath == "/mcp" && req.method == "POST" -> {
                val incomingSessionId = normalizedHeaders["mcp-session-id"]?.trim().orEmpty()
                val existingSession = if (incomingSessionId.isNotEmpty()) sessions[incomingSessionId] else null
                if (existingSession != null && existingSession.authFingerprint != authOutcome.authFingerprint) {
                    logWire("POST", "/mcp", authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 403, startedAtMs, "Session ownership mismatch")
                    return OutboundHttpResponse(
                        statusCode = 403,
                        statusText = "Forbidden",
                        contentType = "application/json; charset=utf-8",
                        body = """{"jsonrpc":"2.0","error":{"code":-32003,"message":"Forbidden: session belongs to a different credential."}}""",
                        allowedOrigin = allowedOrigin
                    )
                }
                val sessionId = incomingSessionId.ifEmpty { UUID.randomUUID().toString() }
                val now = System.currentTimeMillis()
                val existingClient = existingSession?.clientName
                    ?: authOutcome.clientNameHint
                    ?: uaClient
                val requestedHeaderVersion = normalizedHeaders["mcp-protocol-version"]?.trim().orEmpty()

                val rpc = protocolEngine.handleJsonRpc(req.body, existingClient)
                val resolvedClient = rpc.negotiatedClientName ?: existingClient
                val resolvedVersion = rpc.negotiatedProtocolVersion
                    ?: existingSession?.protocolVersion
                    ?: requestedHeaderVersion.ifBlank { OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION }

                sessions[sessionId] = if (existingSession != null) {
                    existingSession.copy(
                        clientName = resolvedClient,
                        protocolVersion = resolvedVersion,
                        authMode = authOutcome.authMode,
                        lastSeenAtMs = now,
                        requestCount = existingSession.requestCount + 1
                    )
                } else {
                    McpSessionInfo(
                        sessionId = sessionId,
                        clientName = resolvedClient,
                        protocolVersion = resolvedVersion,
                        authMode = authOutcome.authMode,
                        authFingerprint = authOutcome.authFingerprint,
                        createdAtMs = now,
                        lastSeenAtMs = now
                    )
                }
                syncSessionsToBus(resolvedClient)

                val acceptHeader = normalizedHeaders["accept"].orEmpty().lowercase()
                val preferSseResponse = acceptHeader.contains("text/event-stream") &&
                    !acceptHeader.contains("application/json") &&
                    !acceptHeader.contains("*/*") &&
                    !rpc.responseJson.isNullOrBlank()

                val responseHeaders = linkedMapOf(
                    "Mcp-Session-Id" to sessionId,
                    "MCP-Protocol-Version" to resolvedVersion
                )
                logWire(
                    method = "POST",
                    path = "/mcp",
                    client = resolvedClient,
                    authMode = authOutcome.authMode,
                    statusCode = rpc.httpStatus,
                    startedAtMs = startedAtMs,
                    summary = rpc.methodSummary.ifBlank { "JSON-RPC" }
                )
                if (preferSseResponse) {
                    OutboundHttpResponse(
                        statusCode = 200,
                        statusText = "OK",
                        contentType = "text/event-stream; charset=utf-8",
                        body = "event: message\ndata: ${rpc.responseJson}\n\n",
                        extraHeaders = responseHeaders + mapOf("Cache-Control" to "no-cache"),
                        allowedOrigin = allowedOrigin
                    )
                } else {
                    OutboundHttpResponse(
                        statusCode = rpc.httpStatus,
                        statusText = if (rpc.httpStatus == 202) "Accepted" else "OK",
                        contentType = "application/json; charset=utf-8",
                        body = rpc.responseJson.orEmpty(),
                        extraHeaders = responseHeaders,
                        allowedOrigin = allowedOrigin
                    )
                }
            }

            routePath == "/mcp" && req.method == "GET" -> {
                logWire("GET", "/mcp", authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 405, startedAtMs, "Non-SSE GET rejected (405)")
                OutboundHttpResponse(
                    statusCode = 405,
                    statusText = "Method Not Allowed",
                    contentType = "application/json; charset=utf-8",
                    body = """{"error":"Use Accept: text/event-stream for GET /mcp SSE stream, or POST /mcp for JSON-RPC."}""",
                    extraHeaders = mapOf("Allow" to "POST, GET, DELETE, OPTIONS"),
                    allowedOrigin = allowedOrigin
                )
            }

            routePath == "/mcp" && req.method == "DELETE" -> {
                val sid = normalizedHeaders["mcp-session-id"]?.trim().orEmpty()
                if (sid.isNotEmpty()) {
                    val existing = sessions[sid]
                    if (existing != null && existing.authFingerprint != authOutcome.authFingerprint) {
                        logWire("DELETE", "/mcp", authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 403, startedAtMs, "Session delete denied")
                        return OutboundHttpResponse(
                            statusCode = 403,
                            statusText = "Forbidden",
                            contentType = "application/json; charset=utf-8",
                            body = """{"error":"Forbidden: session belongs to a different credential."}""",
                            allowedOrigin = allowedOrigin
                        )
                    }
                    sessions.remove(sid)
                    sseStreams.remove(sid)?.let { runCatching { it.close() } }
                    syncSessionsToBus()
                }
                logWire("DELETE", "/mcp", authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 204, startedAtMs, "Session terminated")
                OutboundHttpResponse(
                    statusCode = 204,
                    statusText = "No Content",
                    contentType = "text/plain",
                    body = "",
                    allowedOrigin = allowedOrigin
                )
            }

            routePath == "/messages" && req.method == "POST" -> {
                val sessionId = req.queryParams["sessionId"].orEmpty()
                val now = System.currentTimeMillis()
                val existing = if (sessionId.isNotEmpty()) sessions[sessionId] else null
                if (existing != null && existing.authFingerprint != authOutcome.authFingerprint) {
                    logWire("POST", "/messages", authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 403, startedAtMs, "Session ownership mismatch")
                    return OutboundHttpResponse(
                        statusCode = 403,
                        statusText = "Forbidden",
                        contentType = "application/json; charset=utf-8",
                        body = """{"error":"Forbidden: session belongs to a different credential."}""",
                        allowedOrigin = allowedOrigin
                    )
                }
                val clientLabel = existing?.clientName ?: authOutcome.clientNameHint ?: uaClient
                val rpc = protocolEngine.handleJsonRpc(req.body, clientLabel)
                if (sessionId.isNotEmpty()) {
                    sessions[sessionId] = (existing ?: McpSessionInfo(
                        sessionId = sessionId,
                        clientName = clientLabel,
                        protocolVersion = rpc.negotiatedProtocolVersion ?: "2024-11-05",
                        authMode = authOutcome.authMode,
                        authFingerprint = authOutcome.authFingerprint,
                        createdAtMs = now,
                        lastSeenAtMs = now
                    )).copy(
                        clientName = rpc.negotiatedClientName ?: clientLabel,
                        authMode = authOutcome.authMode,
                        lastSeenAtMs = now,
                        requestCount = (existing?.requestCount ?: 0) + 1
                    )
                    syncSessionsToBus(rpc.negotiatedClientName ?: clientLabel)
                }

                val sseOut = sseStreams[sessionId]
                if (sseOut != null && rpc.responseJson != null) {
                    synchronized(sseOut) {
                        runCatching {
                            sseOut.write("event: message\ndata: ${rpc.responseJson}\n\n".toByteArray(StandardCharsets.UTF_8))
                            sseOut.flush()
                        }
                    }
                    logWire("POST", "/messages", clientLabel, authOutcome.authMode, 202, startedAtMs, rpc.methodSummary)
                    OutboundHttpResponse(
                        statusCode = 202,
                        statusText = "Accepted",
                        contentType = "application/json; charset=utf-8",
                        body = "",
                        allowedOrigin = allowedOrigin
                    )
                } else {
                    logWire("POST", "/messages", clientLabel, authOutcome.authMode, rpc.httpStatus, startedAtMs, rpc.methodSummary)
                    OutboundHttpResponse(
                        statusCode = rpc.httpStatus,
                        statusText = "OK",
                        contentType = "application/json; charset=utf-8",
                        body = rpc.responseJson.orEmpty(),
                        allowedOrigin = allowedOrigin
                    )
                }
            }

            else -> {
                logWire(req.method, routePath, authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 404, startedAtMs, "Route not found")
                OutboundHttpResponse(
                    statusCode = 404,
                    statusText = "Not Found",
                    contentType = "application/json; charset=utf-8",
                    body = """{"error":"Not Found. Visit GET / for the ORION Website Portal, POST /mcp for MCP JSON-RPC, GET /.well-known/oauth-protected-resource, or GET /health."}""",
                    allowedOrigin = allowedOrigin
                )
            }
        }
    }

    private fun OrionMcpOAuthEngine.OAuthHttpReply.toOutbound(allowedOrigin: String?): OutboundHttpResponse {
        return OutboundHttpResponse(
            statusCode = statusCode,
            statusText = statusText,
            contentType = contentType,
            body = body,
            extraHeaders = extraHeaders,
            allowedOrigin = allowedOrigin
        )
    }

    private suspend fun handleClientSocket(socket: Socket) {
        var keepOpenForSse = false
        val startedAtMs = System.currentTimeMillis()
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val parsed = readHttpRequest(input) ?: return
            val serverOrigin = resolveRequestOrigin(parsed.headers)
            val allowedOrigin = resolveAllowedOrigin(parsed.headers["origin"], serverOrigin)
            val routePath = normalizeMcpRoute(parsed.path)
            val uaClient = inferClientNameFromUserAgent(parsed.headers["user-agent"])
            val accept = parsed.headers["accept"].orEmpty().lowercase()

            // Long-lived SSE streams stay bound to the raw TCP socket
            val isLongLivedSse = (routePath == "/sse" && parsed.method == "GET") ||
                (routePath == "/mcp" && parsed.method == "GET" && accept.contains("text/event-stream"))

            if (!isLongLivedSse) {
                val reply = dispatchHttpRequest(
                    req = InboundHttpRequest(
                        method = parsed.method,
                        path = parsed.path,
                        queryParams = parsed.queryParams,
                        headers = parsed.headers,
                        body = parsed.body,
                        bodyTooLarge = parsed.bodyTooLarge
                    ),
                    remoteAddress = socket.inetAddress?.hostAddress ?: "local"
                )
                writeHttpResponse(
                    output = output,
                    statusCode = reply.statusCode,
                    statusText = reply.statusText,
                    contentType = reply.contentType,
                    body = reply.body,
                    allowedOrigin = reply.allowedOrigin,
                    extraHeaders = reply.extraHeaders
                )
                return
            }

            // Authenticate & rate-limit long-lived SSE sockets
            val canonicalResource = "$serverOrigin/mcp"
            val authOutcome = authenticateRequest(parsed.headers["authorization"], canonicalResource)
            if (!authOutcome.authorized) {
                writeHttpResponse(
                    output = output,
                    statusCode = 401,
                    statusText = "Unauthorized",
                    contentType = "application/json; charset=utf-8",
                    body = """{"jsonrpc":"2.0","error":{"code":-32001,"message":"Unauthorized: provide a valid OAuth 2.1 access token or Authorization: Bearer pairing token."}}""",
                    allowedOrigin = allowedOrigin,
                    extraHeaders = mapOf(
                        "WWW-Authenticate" to oauthEngine.buildWwwAuthenticateHeader(serverOrigin)
                    )
                )
                logWire(parsed.method, routePath, uaClient, "Rejected", 401, startedAtMs, "401 + WWW-Authenticate OAuth discovery")
                return
            }

            val rateKey = "api:${socket.inetAddress?.hostAddress ?: "local"}"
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
                logWire(parsed.method, routePath, authOutcome.clientNameHint ?: uaClient, authOutcome.authMode, 429, startedAtMs, "Rate limit exceeded")
                return
            }

            pruneExpiredSessions()

            when {
                // Streamable HTTP GET /mcp SSE Notification Stream
                routePath == "/mcp" && parsed.method == "GET" -> {
                    val requestedSid = parsed.headers["mcp-session-id"]?.trim().orEmpty()
                    val existing = if (requestedSid.isNotEmpty()) sessions[requestedSid] else null
                    if (existing != null && existing.authFingerprint != authOutcome.authFingerprint) {
                        writeHttpResponse(
                            output = output,
                            statusCode = 403,
                            statusText = "Forbidden",
                            contentType = "application/json; charset=utf-8",
                            body = """{"error":"Forbidden: session belongs to a different credential."}""",
                            allowedOrigin = allowedOrigin
                        )
                        return
                    }
                    keepOpenForSse = true
                    socket.soTimeout = 0
                    val sessionId = requestedSid.ifEmpty { UUID.randomUUID().toString() }
                    val now = System.currentTimeMillis()
                    val clientLabel = existing?.clientName ?: authOutcome.clientNameHint ?: uaClient
                    val protoVer = existing?.protocolVersion ?: OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION
                    sessions[sessionId] = McpSessionInfo(
                        sessionId = sessionId,
                        clientName = clientLabel,
                        protocolVersion = protoVer,
                        authMode = authOutcome.authMode,
                        authFingerprint = authOutcome.authFingerprint,
                        createdAtMs = existing?.createdAtMs ?: now,
                        lastSeenAtMs = now
                    )
                    sseStreams[sessionId] = output
                    syncSessionsToBus(clientLabel)
                    logWire("GET", "/mcp", clientLabel, authOutcome.authMode, 200, startedAtMs, "Streamable HTTP SSE opened")

                    val header = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/event-stream; charset=utf-8\r\n")
                        append("Cache-Control: no-cache\r\n")
                        append("Connection: keep-alive\r\n")
                        append("Mcp-Session-Id: $sessionId\r\n")
                        append("MCP-Protocol-Version: $protoVer\r\n")
                        if (allowedOrigin != null) {
                            append("Access-Control-Allow-Origin: $allowedOrigin\r\n")
                            append("Access-Control-Expose-Headers: Mcp-Session-Id, MCP-Protocol-Version\r\n")
                            append("Vary: Origin\r\n")
                        }
                        append("\r\n")
                        append(": orion-mcp-stream-ready\n\n")
                    }
                    output.write(header.toByteArray(StandardCharsets.UTF_8))
                    output.flush()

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
                    syncSessionsToBus()
                }

                routePath == "/sse" && parsed.method == "GET" -> {
                    keepOpenForSse = true
                    socket.soTimeout = 0
                    val sessionId = UUID.randomUUID().toString()
                    val now = System.currentTimeMillis()
                    val clientLabel = authOutcome.clientNameHint ?: uaClient
                    sessions[sessionId] = McpSessionInfo(
                        sessionId = sessionId,
                        clientName = clientLabel,
                        protocolVersion = "2024-11-05",
                        authMode = authOutcome.authMode,
                        authFingerprint = authOutcome.authFingerprint,
                        createdAtMs = now,
                        lastSeenAtMs = now
                    )
                    sseStreams[sessionId] = output
                    syncSessionsToBus(clientLabel)
                    logWire("GET", "/sse", clientLabel, authOutcome.authMode, 200, startedAtMs, "Legacy SSE stream opened")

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
                    syncSessionsToBus()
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
                if (eq > 0) {
                    val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                    val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                    k to v
                } else null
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

        // RFC 9112 Transfer-Encoding: chunked decoding (critical for gateways & ChatGPT proxies)
        val transferEncoding = headers["transfer-encoding"].orEmpty().lowercase()
        if (transferEncoding.contains("chunked")) {
            val decoded = readChunkedBody(input, MAX_BODY_BYTES)
            return if (decoded == null) {
                ParsedHttpRequest(method, path, queryParams, headers, "", bodyTooLarge = true)
            } else {
                ParsedHttpRequest(method, path, queryParams, headers, decoded, bodyTooLarge = false)
            }
        }

        val rawContentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (rawContentLength < 0) return null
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

    /**
     * Reads an RFC 9112 chunked HTTP request body safely, bounded by [maxBytes].
     * Returns null if the decoded body exceeds [maxBytes].
     */
    private fun readChunkedBody(input: BufferedInputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        var totalBytes = 0

        while (true) {
            val sizeLine = readAsciiLine(input) ?: break
            val cleanHex = sizeLine.substringBefore(';').trim()
            if (cleanHex.isEmpty()) continue
            val chunkSize = cleanHex.toIntOrNull(16) ?: break
            if (chunkSize == 0) {
                // Consume trailing headers up to terminating CRLF
                while (true) {
                    val trailer = readAsciiLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (chunkSize < 0 || totalBytes + chunkSize > maxBytes) {
                return null
            }
            val chunkBuf = ByteArray(chunkSize)
            var read = 0
            while (read < chunkSize) {
                val r = input.read(chunkBuf, read, chunkSize - read)
                if (r == -1) break
                read += r
            }
            out.write(chunkBuf, 0, read)
            totalBytes += read
            // Consume chunk trailing CRLF
            readAsciiLine(input)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) {
                    sb.deleteCharAt(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
            if (sb.length > 4096) return sb.toString()
        }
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
            if (!extraHeaders.keys.any { it.equals("X-Content-Type-Options", ignoreCase = true) }) {
                append("X-Content-Type-Options: nosniff\r\n")
            }
            if (!extraHeaders.keys.any { it.equals("X-Frame-Options", ignoreCase = true) }) {
                append("X-Frame-Options: DENY\r\n")
            }
            if (!extraHeaders.keys.any { it.equals("Referrer-Policy", ignoreCase = true) }) {
                append("Referrer-Policy: no-referrer\r\n")
            }
            if (allowedOrigin != null) {
                append("Access-Control-Allow-Origin: $allowedOrigin\r\n")
                append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
                append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id, MCP-Protocol-Version, Accept\r\n")
                append("Access-Control-Expose-Headers: Mcp-Session-Id, MCP-Protocol-Version, WWW-Authenticate\r\n")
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
        private const val MAX_RATE_KEYS = 2_000
        private const val AUTH_RATE_LIMIT_PER_MIN = 20
        const val DEFAULT_MAX_REQUESTS_PER_MINUTE = 60
        private const val SESSION_IDLE_TTL_MS = 30 * 60_000L
        private val SAFE_HOST_REGEX = Regex("^[a-zA-Z0-9._-]+(:[0-9]{1,5})?$")
        private val healthJsonAdapter = Moshi.Builder().build()
            .adapter<Map<String, Any?>>(
                Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            )

        private fun tokenFingerprint(rawToken: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(rawToken.toByteArray(StandardCharsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).take(22)
        }

        private val ALLOWED_CORS_ORIGINS = setOf(
            "https://chatgpt.com",
            "https://chat.openai.com",
            "https://platform.openai.com",
            "https://claude.ai",
            "https://gemini.google.com",
            "https://aistudio.google.com",
            "http://localhost",
            "http://127.0.0.1"
        )

        fun resolveAllowedOrigin(origin: String?, serverOrigin: String? = null): String? {
            val clean = origin?.trim()?.trimEnd('/') ?: return null
            if (clean in ALLOWED_CORS_ORIGINS) return clean
            val parsed = runCatching { java.net.URI(clean) }.getOrNull()
            if (parsed != null && parsed.userInfo == null) {
                val scheme = parsed.scheme?.lowercase()
                val host = parsed.host?.lowercase()
                if (scheme == "http" && (host == "localhost" || host == "127.0.0.1") && parsed.path.isNullOrEmpty()) {
                    return clean
                }
            }
            val cleanServer = serverOrigin?.trim()?.trimEnd('/')
            if (!cleanServer.isNullOrBlank() && clean.equals(cleanServer, ignoreCase = true)) {
                return clean
            }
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
                lower.contains("orion-inspector") -> "ORION Inspector"
                lower.contains("okhttp") -> "ORION Self-Test"
                else -> "MCP AI Client"
            }
        }

        private val NAMED_ROUTE_REGEX = Regex("^/[a-z0-9-]{1,32}/(mcp|sse|messages|health|portal)$")
        private val KNOWN_ROOT_ROUTES = setOf(
            "/",
            "/index.html",
            "/portal",
            "/mcp",
            "/sse",
            "/messages",
            "/health",
            "/.well-known/oauth-protected-resource",
            "/.well-known/oauth-protected-resource/mcp",
            "/.well-known/oauth-authorization-server",
            "/.well-known/openid-configuration",
            "/oauth/register",
            "/oauth/authorize",
            "/oauth/token",
            "/oauth/revoke"
        )

        fun normalizeMcpRoute(rawPath: String): String {
            val trimmed = rawPath.trim().trimEnd('/').ifEmpty { "/" }
            if (trimmed in KNOWN_ROOT_ROUTES) return trimmed
            val match = NAMED_ROUTE_REGEX.matchEntire(trimmed.lowercase())
            if (match != null) {
                return "/${match.groupValues[1]}"
            }
            return trimmed
        }

        /**
         * Live TCP/HTTP Loopback Self-Test: runs a genuine MCP 2025-06-18 handshake + OAuth 2.1 discovery check
         * against the running local Android MCP server on 127.0.0.1.
         */
        suspend fun runLocalHandshakeSelfTest(
            port: Int,
            bearerToken: String,
            addressName: String = "orion.open"
        ): Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                val checks = runChatGptConformanceSuite(port, bearerToken)
                val failed = checks.filterNot { it.passed }
                if (failed.isNotEmpty()) {
                    error(failed.joinToString("; ") { "${it.label}: ${it.detail}" })
                }
                val label = addressName.trim().ifBlank { "127.0.0.1:$port" }
                val toolsCheck = checks.firstOrNull { it.id == "tools" }?.detail.orEmpty()
                "Local Loopback OK • $label • OAuth 2.1 + ChatGPT search/fetch + $toolsCheck on 127.0.0.1:$port"
            }
        }

        /**
         * Runs the full ChatGPT MCP Server + Website Portal Conformance Suite against either
         * ORION's live loopback server or a real remote HTTPS Public Gateway URL.
         */
        suspend fun runChatGptConformanceSuite(
            port: Int,
            bearerToken: String,
            baseUrlOverride: String? = null
        ): List<McpConformanceCheckResult> = withContext(Dispatchers.IO) {
            val client = OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val baseUrl = baseUrlOverride?.trim()?.removeSuffix("/mcp")?.trimEnd('/')
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: "http://127.0.0.1:$port"
            val results = mutableListOf<McpConformanceCheckResult>()

            // 0. Live Website Portal (GET /)
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val req = Request.Builder()
                        .url("$baseUrl/")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        val ok = resp.code == 200 && body.contains("ORION ANDROID MCP")
                        McpConformanceCheckResult(
                            id = "website",
                            label = "Live Website Portal (GET /)",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = if (ok) "$baseUrl/ live HTML console" else "HTTP ${resp.code}"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("website", "Live Website Portal (GET /)", false, 0, 0, err.localizedMessage ?: "Unreachable")
                }.also { results.add(it) }
            }

            // 1. OAuth 2.1 Protected Resource Metadata (RFC 9728)
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val req = Request.Builder()
                        .url("$baseUrl/.well-known/oauth-protected-resource")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        val ok = resp.code == 200 && body.contains("authorization_servers")
                        McpConformanceCheckResult(
                            id = "oauth_prm",
                            label = "OAuth 2.1 Resource Metadata",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = if (ok) "RFC 9728 verified" else "HTTP ${resp.code}"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("oauth_prm", "OAuth 2.1 Resource Metadata", false, 0, 0, err.localizedMessage ?: "Unreachable")
                }.also { results.add(it) }
            }

            // 2. OAuth 2.1 Authorization Server Discovery (RFC 8414)
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val req = Request.Builder()
                        .url("$baseUrl/.well-known/oauth-authorization-server")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        val ok = resp.code == 200 && body.contains("S256") && body.contains("/oauth/register")
                        McpConformanceCheckResult(
                            id = "oauth_as",
                            label = "OAuth 2.1 AS + PKCE S256",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = if (ok) "RFC 8414 + DCR + S256" else "HTTP ${resp.code}"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("oauth_as", "OAuth 2.1 AS + PKCE S256", false, 0, 0, err.localizedMessage ?: "Unreachable")
                }.also { results.add(it) }
            }

            // 3. MCP initialize (2025-06-18)
            var sessionId = ""
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val initBody = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","clientInfo":{"name":"ORION Inspector","version":"2.1"}}}"""
                    val req = Request.Builder()
                        .url("$baseUrl/mcp")
                        .addHeader("Authorization", "Bearer $bearerToken")
                        .addHeader("Accept", "application/json, text/event-stream")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .post(initBody.toRequestBody(mediaType))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        sessionId = resp.header("Mcp-Session-Id").orEmpty()
                        val proto = resp.header("MCP-Protocol-Version").orEmpty()
                        val body = resp.body?.string().orEmpty()
                        val ok = resp.code == 200 && body.contains("2025-06-18") && sessionId.isNotBlank()
                        McpConformanceCheckResult(
                            id = "initialize",
                            label = "MCP Initialize Handshake",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = if (ok) "v${proto.ifBlank { "2025-06-18" }} • session issued" else "HTTP ${resp.code}"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("initialize", "MCP Initialize Handshake", false, 0, 0, err.localizedMessage ?: "Failed")
                }.also { results.add(it) }
            }

            // 4. MCP tools/list (ChatGPT search/fetch + all 15 Android automation tools)
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val listReq = Request.Builder()
                        .url("$baseUrl/mcp")
                        .addHeader("Authorization", "Bearer $bearerToken")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .apply { if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId) }
                        .post("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""".toRequestBody(mediaType))
                        .build()
                    client.newCall(listReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        val core15 = listOf(
                            "observe_screen", "tap_element", "long_press_element", "type_text",
                            "swipe", "swipe_or_scroll", "press_back", "open_app", "open_url",
                            "get_device_status", "get_installed_apps", "execute_workflow",
                            "stop_workflow", "get_workflow_status", "get_accessibility_tree"
                        )
                        val matchedCore = core15.count { tool ->
                            Regex("\"name\"\\s*:\\s*\"$tool\"").containsMatchIn(body)
                        }
                        val hasSearchFetch = Regex("\"name\"\\s*:\\s*\"search\"").containsMatchIn(body) &&
                            Regex("\"name\"\\s*:\\s*\"fetch\"").containsMatchIn(body)
                        val ok = resp.code == 200 && matchedCore == 15 && hasSearchFetch
                        McpConformanceCheckResult(
                            id = "tools",
                            label = "Tools Catalog (ChatGPT + Android)",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = "$matchedCore/15 core Android MCP tools verified" + if (hasSearchFetch) " + search/fetch" else " (missing search/fetch)"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("tools", "Tools Catalog (ChatGPT + Android)", false, 0, 0, err.localizedMessage ?: "Failed")
                }.also { results.add(it) }
            }

            // 5. MCP prompts/list
            run {
                val start = System.currentTimeMillis()
                runCatching {
                    val req = Request.Builder()
                        .url("$baseUrl/mcp")
                        .addHeader("Authorization", "Bearer $bearerToken")
                        .addHeader("User-Agent", "ORION-Inspector/2.1")
                        .apply { if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId) }
                        .post("""{"jsonrpc":"2.0","id":3,"method":"prompts/list","params":{}}""".toRequestBody(mediaType))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        val ok = resp.code == 200 && body.contains("android_observe_and_act")
                        McpConformanceCheckResult(
                            id = "prompts",
                            label = "MCP Prompts Catalog",
                            passed = ok,
                            httpStatus = resp.code,
                            latencyMs = System.currentTimeMillis() - start,
                            detail = if (ok) "4 workflow prompts ready" else "HTTP ${resp.code}"
                        )
                    }
                }.getOrElse { err ->
                    McpConformanceCheckResult("prompts", "MCP Prompts Catalog", false, 0, 0, err.localizedMessage ?: "Failed")
                }.also { results.add(it) }
            }

            results
        }

        /**
         * Sends a genuine live JSON-RPC 2.0 request to ORION's running MCP server for the Live Inspector UI.
         */
        suspend fun executeLiveInspectorRpc(
            port: Int,
            bearerToken: String,
            rpcMethod: String,
            paramsJson: String = "{}"
        ): McpInspectorCallResult = withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val moshi = Moshi.Builder().build()
            val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

            val parsedParams = runCatching {
                val clean = paramsJson.trim().ifEmpty { "{}" }
                mapAdapter.fromJson(clean) ?: emptyMap()
            }.getOrElse { err ->
                return@withContext McpInspectorCallResult(
                    ok = false,
                    httpStatus = 0,
                    latencyMs = 0L,
                    protocolVersion = "",
                    sessionId = "",
                    requestJson = paramsJson,
                    responseJson = "",
                    errorDetail = "Invalid JSON parameters: ${err.localizedMessage}"
                )
            }

            val reqPayload = mapAdapter.toJson(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to (System.currentTimeMillis() % 100_000L),
                    "method" to rpcMethod,
                    "params" to parsedParams
                )
            )

            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(28, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url("http://127.0.0.1:$port/mcp")
                    .addHeader("Authorization", "Bearer $bearerToken")
                    .addHeader("Accept", "application/json, text/event-stream")
                    .addHeader("User-Agent", "ORION-Inspector/2.1")
                    .post(reqPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    McpInspectorCallResult(
                        ok = resp.isSuccessful,
                        httpStatus = resp.code,
                        latencyMs = System.currentTimeMillis() - started,
                        protocolVersion = resp.header("MCP-Protocol-Version").orEmpty(),
                        sessionId = resp.header("Mcp-Session-Id").orEmpty(),
                        requestJson = reqPayload,
                        responseJson = body
                    )
                }
            }.getOrElse { err ->
                McpInspectorCallResult(
                    ok = false,
                    httpStatus = 0,
                    latencyMs = System.currentTimeMillis() - started,
                    protocolVersion = "",
                    sessionId = "",
                    requestJson = reqPayload,
                    responseJson = "",
                    errorDetail = "Could not reach ORION MCP server on 127.0.0.1:$port (${err.localizedMessage ?: "stopped"})."
                )
            }
        }

        /**
         * Validates EXTERNAL connectivity of a configured domain/URL separately from local loopback health.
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
