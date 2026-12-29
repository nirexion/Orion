package com.example.orion.mcp

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class PublicBridgeStatus {
    OFFLINE,
    CONNECTING,
    LIVE_PUBLIC,
    ERROR
}

/**
 * Real Outbound Persistent WebSocket Reverse-Bridge Client for Android.
 *
 * Because Android devices sit behind carrier CGNAT and Wi-Fi firewalls, this bridge opens an
 * authenticated outbound TLS WebSocket (`wss://<gateway-host>/bridge/connect`) from Android to
 * ORION's public Cloud Edge Gateway (Cloudflare Workers Durable Object or Node.js Cloud Run).
 *
 * Every public HTTPS request to the website (`https://<host>/`), OAuth 2.1 discovery endpoints
 * (well-known and oauth routes), or ChatGPT/Claude/Gemini MCP endpoint (`POST /mcp`) is
 * tunneled over the encrypted WebSocket directly into `OrionMcpHttpServer.dispatchHttpRequest(...)`,
 * preserving full on-device OAuth 2.1 + Bearer verification, Autonomy Levels 0-4, and Emergency Stop.
 */
class OrionPublicRelayBridge(
    private val httpServer: OrionMcpHttpServer,
    private val bridgeSecretProvider: () -> String,
    private val deviceSlugProvider: () -> String,
    private val onStatusChanged: (status: PublicBridgeStatus, publicBaseUrl: String, detail: String, forwardedCount: Long) -> Unit = { _, _, _, _ -> }
) {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Required for persistent WebSockets
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val desiredActive = AtomicBoolean(false)
    private val reconnectAttempt = AtomicInteger(0)
    private val forwardedCounter = AtomicLong(0L)

    @Volatile
    private var activeGatewayHttpBase: String = ""

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var reconnectJob: Job? = null

    fun isConnected(): Boolean = activeWebSocket != null && desiredActive.get()

    fun connect(gatewayBaseUrl: String): Result<String> = runCatching {
        val normalizedBase = normalizePublicGatewayBaseUrl(gatewayBaseUrl)
            ?: error("Enter your deployed public https:// gateway URL (for example https://orion-gateway.yourname.workers.dev or https://your-service.run.app).")

        disconnectInternal(notifyOffline = false)
        activeGatewayHttpBase = normalizedBase
        desiredActive.set(true)
        reconnectAttempt.set(0)

        openWebSocketAttempt(normalizedBase)
        normalizedBase
    }

    fun disconnect(reason: String = "Public bridge disconnected.") {
        disconnectInternal(notifyOffline = true, reason = reason)
    }

    fun shutdown() {
        disconnectInternal(notifyOffline = false)
        scope.cancel()
        runCatching { client.dispatcher.executorService.shutdown() }
    }

    private fun disconnectInternal(notifyOffline: Boolean, reason: String = "Public bridge offline.") {
        desiredActive.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        val ws = activeWebSocket
        activeWebSocket = null
        runCatching { ws?.close(1000, "ORION bridge closed") }
        if (notifyOffline) {
            onStatusChanged(PublicBridgeStatus.OFFLINE, activeGatewayHttpBase, reason, forwardedCounter.get())
        }
    }

    private fun openWebSocketAttempt(gatewayBase: String) {
        if (!desiredActive.get()) return
        val slug = McpServerRuntimeState.sanitizeAddressName(deviceSlugProvider())
        val wsUrl = buildBridgeWebSocketUrl(gatewayBase, slug)
        val secret = bridgeSecretProvider().trim()

        onStatusChanged(
            PublicBridgeStatus.CONNECTING,
            gatewayBase,
            "Connecting encrypted outbound bridge to $gatewayBase…",
            forwardedCounter.get()
        )

        val requestBuilder = Request.Builder()
            .url(wsUrl)
            .addHeader("X-Orion-Device-Slug", slug)
            .addHeader("X-Orion-Server-Version", OrionMcpProtocolEngine.SERVER_VERSION)
            .addHeader("X-Orion-Protocol-Version", OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION)
            .addHeader("User-Agent", "ORION-Android-Bridge/${OrionMcpProtocolEngine.SERVER_VERSION}")

        if (secret.isNotEmpty()) {
            requestBuilder.addHeader("X-Orion-Bridge-Secret", secret)
        }

        val uri = runCatching { URI(gatewayBase) }.getOrNull()
        val forwardedProto = uri?.scheme?.lowercase() ?: "https"
        val forwardedHost = buildString {
            append(uri?.host ?: "")
            val port = uri?.port ?: -1
            val defaultPort = if (forwardedProto == "https") 443 else 80
            if (port > 0 && port != defaultPort) append(":$port")
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!desiredActive.get()) {
                    webSocket.close(1000, "Bridge stopped")
                    return
                }
                activeWebSocket = webSocket
                reconnectAttempt.set(0)

                val helloJson = mapAdapter.toJson(
                    linkedMapOf(
                        "type" to "device_hello",
                        "deviceSlug" to slug,
                        "serverName" to OrionMcpProtocolEngine.SERVER_NAME,
                        "serverVersion" to OrionMcpProtocolEngine.SERVER_VERSION,
                        "protocolVersion" to OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION,
                        "publicBaseUrl" to gatewayBase
                    )
                )
                webSocket.send(helloJson)

                onStatusChanged(
                    PublicBridgeStatus.LIVE_PUBLIC,
                    gatewayBase,
                    "Public HTTPS Live • Website $gatewayBase/ • MCP $gatewayBase/mcp",
                    forwardedCounter.get()
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch {
                    handleGatewayMessage(webSocket, text, forwardedProto, forwardedHost, gatewayBase)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeWebSocket === webSocket) activeWebSocket = null
                if (desiredActive.get() && code != 1000 && code != 4001 && code != 4003) {
                    scheduleReconnect(gatewayBase, "Bridge closed ($code): ${reason.ifBlank { "reconnecting" }}")
                } else if (desiredActive.get() && (code == 4001 || code == 4003)) {
                    desiredActive.set(false)
                    onStatusChanged(
                        PublicBridgeStatus.ERROR,
                        gatewayBase,
                        "Bridge rejected by gateway ($code): check ORION Bridge Secret.",
                        forwardedCounter.get()
                    )
                } else {
                    onStatusChanged(PublicBridgeStatus.OFFLINE, gatewayBase, "Public bridge disconnected.", forwardedCounter.get())
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeWebSocket === webSocket) activeWebSocket = null
                val httpCode = response?.code ?: 0
                if (httpCode == 401 || httpCode == 403) {
                    desiredActive.set(false)
                    onStatusChanged(
                        PublicBridgeStatus.ERROR,
                        gatewayBase,
                        "Gateway rejected Bridge Secret (HTTP $httpCode). Update Bridge Secret in ORION.",
                        forwardedCounter.get()
                    )
                    return
                }
                if (desiredActive.get()) {
                    scheduleReconnect(
                        gatewayBase,
                        "Bridge interrupted (${t.localizedMessage ?: "HTTP $httpCode"}) — reconnecting…"
                    )
                }
            }
        }

        client.newWebSocket(requestBuilder.build(), listener)
    }

    private fun scheduleReconnect(gatewayBase: String, statusMessage: String) {
        reconnectJob?.cancel()
        val attempt = reconnectAttempt.incrementAndGet()
        val delaySec = when (attempt) {
            1 -> 2L
            2 -> 4L
            3 -> 8L
            4 -> 15L
            else -> 30L
        }
        onStatusChanged(
            PublicBridgeStatus.ERROR,
            gatewayBase,
            "$statusMessage (retry in ${delaySec}s)",
            forwardedCounter.get()
        )
        reconnectJob = scope.launch {
            delay(delaySec * 1000L)
            if (isActive && desiredActive.get()) {
                openWebSocketAttempt(gatewayBase)
            }
        }
    }

    private suspend fun handleGatewayMessage(
        webSocket: WebSocket,
        rawText: String,
        forwardedProto: String,
        forwardedHost: String,
        gatewayBase: String
    ) {
        if (rawText.length > MAX_BRIDGE_FRAME_CHARS) return
        val envelope = runCatching { mapAdapter.fromJson(rawText) }.getOrNull() ?: return
        val type = envelope["type"]?.toString().orEmpty()

        when (type) {
            "ping" -> {
                val pong = mapAdapter.toJson(
                    linkedMapOf(
                        "type" to "pong",
                        "ts" to System.currentTimeMillis()
                    )
                )
                webSocket.send(pong)
            }

            "http_request" -> {
                val requestId = envelope["requestId"]?.toString()?.trim().orEmpty()
                if (requestId.isEmpty()) return

                val method = envelope["method"]?.toString()?.uppercase()?.trim().orEmpty().ifEmpty { "GET" }
                val path = envelope["path"]?.toString()?.trim().orEmpty().ifEmpty { "/" }
                val body = envelope["body"]?.toString().orEmpty()

                val rawQuery = envelope["query"] as? Map<*, *>
                val queryParams = rawQuery?.entries
                    ?.mapNotNull { (k, v) ->
                        val key = k?.toString()?.trim().orEmpty()
                        if (key.isEmpty()) null else key to (v?.toString().orEmpty())
                    }?.toMap() ?: emptyMap()

                val rawHeaders = envelope["headers"] as? Map<*, *>
                val headers = linkedMapOf<String, String>()
                rawHeaders?.forEach { (k, v) ->
                    val key = k?.toString()?.trim()?.lowercase().orEmpty()
                    if (key.isNotEmpty() && v != null) {
                        headers[key] = v.toString()
                    }
                }
                if (headers["x-forwarded-proto"].isNullOrBlank()) {
                    headers["x-forwarded-proto"] = forwardedProto
                }
                if (headers["x-forwarded-host"].isNullOrBlank()) {
                    headers["x-forwarded-host"] = forwardedHost
                }
                val remoteAddr = headers["x-forwarded-for"]?.substringBefore(',')?.trim()
                    ?.ifBlank { null } ?: "public-gateway"

                val reply = try {
                    httpServer.dispatchHttpRequest(
                        req = InboundHttpRequest(
                            method = method,
                            path = path,
                            queryParams = queryParams,
                            headers = headers,
                            body = body,
                            bodyTooLarge = body.toByteArray(StandardCharsets.UTF_8).size > MAX_FORWARDED_BODY_BYTES
                        ),
                        remoteAddress = remoteAddr
                    )
                } catch (err: Exception) {
                    OutboundHttpResponse(
                        statusCode = 500,
                        statusText = "Internal Server Error",
                        contentType = "application/json; charset=utf-8",
                        body = """{"jsonrpc":"2.0","error":{"code":-32603,"message":"Android bridge dispatch error"}}"""
                    )
                }

                val responseHeaders = linkedMapOf<String, String>()
                responseHeaders["Content-Type"] = reply.contentType
                if (reply.allowedOrigin != null) {
                    responseHeaders["Access-Control-Allow-Origin"] = reply.allowedOrigin
                    responseHeaders["Access-Control-Allow-Methods"] = "GET, POST, DELETE, OPTIONS"
                    responseHeaders["Access-Control-Allow-Headers"] = "Content-Type, Authorization, Mcp-Session-Id, MCP-Protocol-Version, Accept"
                    responseHeaders["Access-Control-Expose-Headers"] = "Mcp-Session-Id, MCP-Protocol-Version, WWW-Authenticate"
                    responseHeaders["Vary"] = "Origin"
                }
                reply.extraHeaders.forEach { (k, v) -> responseHeaders[k] = v }

                val responseEnvelope = mapAdapter.toJson(
                    linkedMapOf(
                        "type" to "http_response",
                        "requestId" to requestId,
                        "statusCode" to reply.statusCode,
                        "statusText" to reply.statusText,
                        "contentType" to reply.contentType,
                        "headers" to responseHeaders,
                        "body" to reply.body
                    )
                )
                webSocket.send(responseEnvelope)

                val count = forwardedCounter.incrementAndGet()
                onStatusChanged(
                    PublicBridgeStatus.LIVE_PUBLIC,
                    gatewayBase,
                    "Public HTTPS Live • $count requests served via $gatewayBase",
                    count
                )
            }
        }
    }

    companion object {
        private const val MAX_BRIDGE_FRAME_CHARS = 384 * 1024
        private const val MAX_FORWARDED_BODY_BYTES = 256 * 1024

        /**
         * Normalizes and validates a public cloud gateway base URL.
         * Enforces https:// for public domains; allows http://127.0.0.1 / http://localhost
         * strictly for local automated integration testing.
         */
        fun normalizePublicGatewayBaseUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.trim() ?: return null
            if (host.isEmpty() || host.contains("..")) return null

            val isLoopback = host == "127.0.0.1" || host == "localhost"
            if (scheme != "https" && !(scheme == "http" && isLoopback)) {
                return null
            }
            val cleanPath = (uri.path ?: "")
                .removeSuffix("/mcp")
                .removeSuffix("/bridge/connect")
                .trimEnd('/')
            val portSuffix = if (uri.port > 0 && uri.port != (if (scheme == "https") 443 else 80)) {
                ":${uri.port}"
            } else {
                ""
            }
            return "$scheme://$host$portSuffix$cleanPath"
        }

        fun buildBridgeWebSocketUrl(normalizedGatewayBase: String, deviceSlug: String): String {
            val wsBase = when {
                normalizedGatewayBase.startsWith("https://", ignoreCase = true) ->
                    "wss://" + normalizedGatewayBase.substring("https://".length)
                normalizedGatewayBase.startsWith("http://", ignoreCase = true) ->
                    "ws://" + normalizedGatewayBase.substring("http://".length)
                else -> "wss://$normalizedGatewayBase"
            }.trimEnd('/')
            val encodedSlug = URLEncoder.encode(deviceSlug.ifBlank { "orion" }, "UTF-8")
            return "$wsBase/bridge/connect?device=$encodedSlug"
        }
    }
}
