package com.example.orion.mcp

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class McpToolCallRecord(
    val id: String = UUID.randomUUID().toString(),
    val clientName: String,
    val toolName: String,
    val summary: String,
    val status: String, // "VERIFIED", "APPROVAL_REQUIRED", "BLOCKED", "ERROR"
    val timestampMs: Long = System.currentTimeMillis()
)

data class McpWireLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val httpMethod: String,
    val path: String,
    val clientName: String,
    val authMode: String, // "OAuth 2.1", "Bearer", "Public", "Rejected"
    val statusCode: Int,
    val latencyMs: Long,
    val summary: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class McpPendingApproval(
    val callId: String,
    val clientName: String,
    val toolName: String,
    val reason: String,
    val targetSummary: String
)

data class ConnectedMcpClientSnapshot(
    val sessionId: String,
    val clientName: String,
    val protocolVersion: String,
    val authMode: String, // "OAuth 2.1", "Bearer", "Native API Loop"
    val lastSeenAtMs: Long,
    val requestCount: Int
)

data class McpServerRuntimeState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val emergencyStopped: Boolean = false,
    val masterAutomationEnabled: Boolean = true,
    val revokedTools: Set<String> = emptySet(),
    val port: Int = 8765,
    val addressName: String = "",
    val localLanIp: String = "127.0.0.1",
    val publicTunnelUrl: String = "",
    val publicBridgeEnabled: Boolean = false,
    val publicBridgeStatus: PublicBridgeStatus = PublicBridgeStatus.OFFLINE,
    val publicBridgeMessage: String = "Configure a public HTTPS Gateway URL to expose ORION as a live internet website & MCP server.",
    val publicForwardedCount: Long = 0L,
    val activeSessionsCount: Int = 0,
    val connectedClients: List<ConnectedMcpClientSnapshot> = emptyList(),
    val oauthActiveTokensCount: Int = 0,
    val oauthActiveClients: List<OrionMcpOAuthEngine.OAuthClientSnapshot> = emptyList(),
    val lastConnectedClient: String = "Awaiting ChatGPT, Claude, or Gemini connector",
    val totalToolCalls: Int = 0,
    val activeToolName: String? = null,
    val scopeMode: String = "ENTIRE_SCREEN", // "ENTIRE_SCREEN" or "SELECTED_APP"
    val targetAppPackage: String = "",
    val targetAppLabel: String = "",
    val autonomyLevel: Int = 2,
    val lastStatusMessage: String = "Start the MCP Bridge to connect ChatGPT, Claude, or Gemini to Android.",
    val pendingApproval: McpPendingApproval? = null,
    val recentCalls: List<McpToolCallRecord> = emptyList(),
    val recentWireLogs: List<McpWireLogEntry> = emptyList()
) {
    val sanitizedAddressName: String
        get() = sanitizeAddressName(addressName)
    val isAppScoped: Boolean get() = scopeMode == "SELECTED_APP" && targetAppPackage.isNotBlank()
    val scopeDisplayLabel: String
        get() = if (isAppScoped) "App: ${targetAppLabel.ifBlank { targetAppPackage }}" else "Entire Screen (Any Work)"
    val lanMcpEndpoint: String get() = "http://$localLanIp:$port/mcp"
    val lanSseEndpoint: String get() = "http://$localLanIp:$port/sse"
    val activeCustomAddressInput: String
        get() = publicTunnelUrl.trim().ifBlank { addressName.trim() }
    val effectiveConnectorUrl: String
        get() = buildEffectiveConnectorUrl(
            customAddressOrUrl = activeCustomAddressInput,
            localLanIp = localLanIp,
            port = port
        )
    val effectiveOriginUrl: String
        get() = effectiveConnectorUrl.removeSuffix("/mcp").trimEnd('/')
    val effectiveWebsiteUrl: String
        get() = "$effectiveOriginUrl/"
    val oauthProtectedResourceUrl: String
        get() = "$effectiveOriginUrl/.well-known/oauth-protected-resource"
    val oauthAuthorizationServerUrl: String
        get() = "$effectiveOriginUrl/.well-known/oauth-authorization-server"
    val oauthAuthorizeUrl: String
        get() = "$effectiveOriginUrl/oauth/authorize"
    val hasPublicGateway: Boolean
        get() {
            val raw = publicTunnelUrl.trim()
            if (raw.isEmpty() || validateAddressInput(raw) != null) return false
            if (raw.startsWith("https://", ignoreCase = true)) return true
            val host = raw.substringAfter("://", missingDelimiterValue = raw).substringBefore('/').lowercase()
            return PUBLIC_TUNNEL_SUFFIXES.any { host.endsWith(it) }
        }
    val publicMcpEndpoint: String
        get() {
            if (!hasPublicGateway) return ""
            return buildEffectiveConnectorUrl(
                customAddressOrUrl = publicTunnelUrl.trim(),
                localLanIp = localLanIp,
                port = port
            )
        }
    val isPublicHttpsTunnel: Boolean
        get() = hasPublicGateway
    val isPublicBridgeLive: Boolean
        get() = publicBridgeStatus == PublicBridgeStatus.LIVE_PUBLIC
    val displayHostLabel: String
        get() = if (hasPublicGateway) extractDisplayHost(publicMcpEndpoint) else "Public MCP not set"

    companion object {
        private val PUBLIC_TUNNEL_SUFFIXES = listOf(
            ".nirexion.dev",
            ".workers.dev",
            ".run.app",
            ".onrender.com",
            ".fly.dev",
            ".railway.app",
            ".vercel.app",
            ".trycloudflare.com",
            ".ngrok-free.app",
            ".ngrok.io",
            ".ngrok.app",
            ".ts.net",
            ".loca.lt",
            ".serveo.net",
            ".cloudflareaccess.com"
        )

        fun sanitizeAddressName(raw: String): String {
            val cleaned = raw.trim()
                .lowercase()
                .replace(Regex("^https?://"), "")
                .substringBefore('/')
                .replace(Regex("[^a-z0-9-]+"), "-")
                .replace(Regex("-{2,}"), "-")
                .trim('-')
                .take(32)
            return cleaned.ifEmpty { "orion-android" }
        }

        /**
         * Validates a user-entered public HTTPS gateway URL (e.g., "https://your-gateway.workers.dev")
         * or domain name. Returns null when valid, or an explanatory error message when invalid.
         */
        fun validateAddressInput(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
                return "Address cannot contain spaces or control characters."
            }
            if (trimmed.contains("://")) {
                val lower = trimmed.lowercase()
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    return "Only http:// or https:// links are supported."
                }
                val hostPart = trimmed.substringAfter("://").substringBefore('/')
                if (hostPart.isBlank() || hostPart.contains("..")) {
                    return "Enter a real deployed HTTPS domain (e.g. https://orion-gateway.your-domain.com)."
                }
                return null
            }
            if (trimmed.contains("..") || trimmed.startsWith(".") || trimmed.endsWith(".")) {
                return "Enter a real deployed domain (e.g. orion-gateway.your-domain.com)."
            }
            val authority = trimmed.substringBefore('/')
            if (authority.contains(':')) {
                val portStr = authority.substringAfter(':')
                val portNum = portStr.toIntOrNull()
                if (portNum == null || portNum !in 1..65535) {
                    return "Only http:// or https:// links or host:port addresses are supported."
                }
            }
            val hostOnly = authority.substringBefore(':')
            val validHost = Regex("^[a-zA-Z0-9.-]{1,128}$").matches(hostOnly)
            return if (validHost) null else "Use letters, numbers, dots, or hyphens (e.g. orion-gateway.your-domain.com)."
        }

        fun buildEffectiveConnectorUrl(
            customAddressOrUrl: String,
            localLanIp: String,
            port: Int
        ): String {
            val raw = customAddressOrUrl.trim().trimEnd('/')
            if (raw.isEmpty() || validateAddressInput(raw) != null) {
                return "http://$localLanIp:$port/mcp"
            }

            val normalizedBase = if (raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true)
            ) {
                val scheme = raw.substringBefore("://").lowercase()
                val rest = raw.substringAfter("://")
                val host = rest.substringBefore('/').lowercase()
                val path = rest.substringAfter('/', missingDelimiterValue = "")
                if (path.isEmpty()) "$scheme://$host" else "$scheme://$host/$path"
            } else {
                val host = raw.substringBefore('/').lowercase()
                val path = raw.substringAfter('/', missingDelimiterValue = "")
                val useHttps = PUBLIC_TUNNEL_SUFFIXES.any { host.endsWith(it) }
                val scheme = if (useHttps) "https" else "http"
                if (path.isEmpty()) "$scheme://$host" else "$scheme://$host/$path"
            }

            return if (normalizedBase.endsWith("/mcp", ignoreCase = true)) {
                normalizedBase
            } else {
                "$normalizedBase/mcp"
            }
        }

        fun extractDisplayHost(url: String): String {
            return url.trim()
                .substringAfter("://", missingDelimiterValue = url)
                .substringBefore('/')
        }
    }
}

/**
 * Shared live telemetry, wire log, OAuth session status, and human-in-the-loop approval bus
 * between the embedded MCP Server, Foreground Service, Floating Control Overlay HUD, and UI.
 */
object OrionMcpStateBus {
    private val _state = MutableStateFlow(McpServerRuntimeState())
    val state: StateFlow<McpServerRuntimeState> = _state.asStateFlow()

    @Volatile
    private var pendingDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    var onRevokeAllOAuthTokensRequested: (() -> Unit)? = null

    @Volatile
    var onClearSessionsRequested: (() -> Unit)? = null

    @Volatile
    var onRevokeSessionRequested: ((String) -> Unit)? = null

    @Volatile
    var onDisconnectPublicBridgeRequested: (() -> Unit)? = null

    fun update(transform: (McpServerRuntimeState) -> McpServerRuntimeState) {
        _state.value = transform(_state.value)
    }

    fun recordToolCall(record: McpToolCallRecord) {
        _state.value = _state.value.copy(
            totalToolCalls = _state.value.totalToolCalls + 1,
            recentCalls = (listOf(record) + _state.value.recentCalls).take(30),
            lastStatusMessage = "${record.clientName} -> ${record.toolName}: ${record.summary}"
        )
    }

    fun recordWireLog(entry: McpWireLogEntry) {
        _state.value = _state.value.copy(
            recentWireLogs = (listOf(entry) + _state.value.recentWireLogs).take(40)
        )
    }

    fun clearWireLogs() {
        _state.value = _state.value.copy(recentWireLogs = emptyList())
    }

    fun setMasterAutomationEnabled(enabled: Boolean) {
        if (!enabled) {
            pendingDeferred?.complete(false)
            pendingDeferred = null
        }
        _state.value = _state.value.copy(
            masterAutomationEnabled = enabled,
            pendingApproval = if (!enabled) null else _state.value.pendingApproval,
            lastStatusMessage = if (enabled) {
                "Master automation switch enabled."
            } else {
                "Master automation switch disabled — all tool requests are blocked."
            }
        )
    }

    fun setToolAllowed(toolName: String, allowed: Boolean) {
        val clean = toolName.trim()
        if (clean.isEmpty()) return
        val next = if (allowed) {
            _state.value.revokedTools - clean
        } else {
            _state.value.revokedTools + clean
        }
        _state.value = _state.value.copy(
            revokedTools = next,
            lastStatusMessage = if (allowed) {
                "Re-enabled tool permission '$clean'."
            } else {
                "Revoked permission for tool '$clean'."
            }
        )
    }

    fun clearAllLocalOperationalData() {
        _state.value = _state.value.copy(
            totalToolCalls = 0,
            recentCalls = emptyList(),
            recentWireLogs = emptyList(),
            lastStatusMessage = "Cleared all local operational metadata and wire logs."
        )
    }

    fun revokeSession(sessionId: String) {
        onRevokeSessionRequested?.invoke(sessionId)
        val remaining = _state.value.connectedClients.filterNot { it.sessionId == sessionId }
        _state.value = _state.value.copy(
            connectedClients = remaining,
            activeSessionsCount = remaining.size,
            lastStatusMessage = "Revoked MCP client session ${sessionId.take(8)}…"
        )
    }

    fun revokeAllOAuthSessions() {
        onRevokeAllOAuthTokensRequested?.invoke()
        onClearSessionsRequested?.invoke()
        _state.value = _state.value.copy(
            activeSessionsCount = 0,
            connectedClients = emptyList(),
            oauthActiveTokensCount = 0,
            oauthActiveClients = emptyList(),
            lastStatusMessage = "Revoked all active OAuth 2.1 MCP client tokens and sessions."
        )
    }

    fun requestHumanApproval(request: McpPendingApproval): CompletableDeferred<Boolean> {
        pendingDeferred?.complete(false)
        val deferred = CompletableDeferred<Boolean>()
        pendingDeferred = deferred
        _state.value = _state.value.copy(
            pendingApproval = request,
            lastStatusMessage = "Approval needed: ${request.toolName} (${request.reason})"
        )
        return deferred
    }

    fun resolveHumanApproval(approved: Boolean) {
        val current = _state.value.pendingApproval
        pendingDeferred?.complete(approved)
        pendingDeferred = null
        _state.value = _state.value.copy(
            pendingApproval = null,
            lastStatusMessage = if (approved) {
                "Approved MCP action: ${current?.toolName ?: "step"}"
            } else {
                "Denied MCP action: ${current?.toolName ?: "step"}"
            }
        )
    }

    fun triggerEmergencyStop() {
        pendingDeferred?.complete(false)
        pendingDeferred = null
        onRevokeAllOAuthTokensRequested?.invoke()
        onClearSessionsRequested?.invoke()
        onDisconnectPublicBridgeRequested?.invoke()
        _state.value = _state.value.copy(
            emergencyStopped = true,
            isPaused = true,
            activeToolName = null,
            activeSessionsCount = 0,
            connectedClients = emptyList(),
            pendingApproval = null,
            oauthActiveTokensCount = 0,
            oauthActiveClients = emptyList(),
            publicBridgeStatus = PublicBridgeStatus.OFFLINE,
            publicBridgeMessage = "Public bridge disconnected by Emergency Stop.",
            lastStatusMessage = "Emergency Stop active — all incoming AI connector calls rejected, OAuth tokens revoked & public bridge closed."
        )
    }

    fun clearEmergencyStop() {
        _state.value = _state.value.copy(
            emergencyStopped = false,
            isPaused = false,
            lastStatusMessage = "MCP Server ready for ChatGPT, Claude, Gemini, and SPIKE tool calls."
        )
    }
}

data class McpToolResult(
    val content: List<Map<String, Any>>,
    val isError: Boolean = false,
    val structuredContent: Map<String, Any>? = null
)

interface McpToolHandler {
    suspend fun executeTool(
        toolName: String,
        arguments: Map<String, Any?>,
        clientName: String
    ): McpToolResult

    suspend fun readResource(uri: String, clientName: String): Pair<String, String>
}

/**
 * Pure Kotlin + Moshi Model Context Protocol (MCP) JSON-RPC 2.0 Processor.
 * Fully compatible with OpenAI ChatGPT Custom Connectors (OAuth 2.1 + search/fetch + prompts),
 * Claude Remote MCP, Gemini MCP Clients, and SPIKE
 * across MCP Protocol Versions 2025-06-18, 2025-03-26, and 2024-11-05.
 */
class OrionMcpProtocolEngine(
    private val toolHandler: McpToolHandler
) {
    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val listOfMapsType = Types.newParameterizedType(List::class.java, mapType)
    private val listOfMapsAdapter = moshi.adapter<List<Map<String, Any?>>>(listOfMapsType)

    data class RpcProcessResult(
        val httpStatus: Int,
        val responseJson: String?, // null for 202 Accepted notifications
        val negotiatedClientName: String? = null,
        val negotiatedProtocolVersion: String? = null,
        val methodSummary: String = ""
    )

    suspend fun handleJsonRpc(
        rawBody: String,
        sessionClientName: String = "AI Connector"
    ): RpcProcessResult {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return RpcProcessResult(
                httpStatus = 400,
                responseJson = jsonRpcError(null, -32700, "Parse error: empty JSON-RPC payload"),
                methodSummary = "parse_error"
            )
        }

        // Support JSON-RPC 2.0 batch arrays ([{...}, {...}]) per MCP Streamable HTTP spec
        if (trimmed.startsWith("[")) {
            val batch = runCatching { listOfMapsAdapter.fromJson(trimmed) }.getOrNull()
                ?: return RpcProcessResult(
                    httpStatus = 400,
                    responseJson = jsonRpcError(null, -32700, "Parse error: invalid JSON-RPC batch array"),
                    methodSummary = "batch_parse_error"
                )
            if (batch.isEmpty()) {
                return RpcProcessResult(
                    httpStatus = 400,
                    responseJson = jsonRpcError(null, -32600, "Invalid Request: empty batch array"),
                    methodSummary = "empty_batch"
                )
            }
            val responses = mutableListOf<Map<String, Any?>>()
            var negotiatedClient: String? = null
            var negotiatedVersion: String? = null
            val methods = mutableListOf<String>()

            for (item in batch) {
                val itemRes = handleSingleRpcMap(item, negotiatedClient ?: sessionClientName)
                if (itemRes.negotiatedClientName != null) negotiatedClient = itemRes.negotiatedClientName
                if (itemRes.negotiatedProtocolVersion != null) negotiatedVersion = itemRes.negotiatedProtocolVersion
                if (itemRes.methodSummary.isNotBlank()) methods.add(itemRes.methodSummary)
                val body = itemRes.responseJson
                if (!body.isNullOrBlank()) {
                    runCatching { mapAdapter.fromJson(body) }.getOrNull()?.let { responses.add(it) }
                }
            }
            return if (responses.isEmpty()) {
                RpcProcessResult(
                    httpStatus = 202,
                    responseJson = null,
                    negotiatedClientName = negotiatedClient,
                    negotiatedProtocolVersion = negotiatedVersion,
                    methodSummary = "batch(${methods.joinToString(",")})"
                )
            } else {
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = listOfMapsAdapter.toJson(responses),
                    negotiatedClientName = negotiatedClient,
                    negotiatedProtocolVersion = negotiatedVersion,
                    methodSummary = "batch(${methods.joinToString(",")})"
                )
            }
        }

        val request = runCatching { mapAdapter.fromJson(trimmed) }.getOrNull()
            ?: return RpcProcessResult(
                httpStatus = 400,
                responseJson = jsonRpcError(null, -32700, "Parse error: invalid JSON-RPC payload"),
                methodSummary = "parse_error"
            )

        return handleSingleRpcMap(request, sessionClientName)
    }

    private suspend fun handleSingleRpcMap(
        request: Map<String, Any?>,
        sessionClientName: String
    ): RpcProcessResult {
        val id = request["id"]
        val method = (request["method"] as? String).orEmpty().trim()
        @Suppress("UNCHECKED_CAST")
        val params = request["params"] as? Map<String, Any?> ?: emptyMap()

        if (method.isEmpty()) {
            return RpcProcessResult(
                httpStatus = 400,
                responseJson = jsonRpcError(id, -32600, "Invalid Request: missing method"),
                methodSummary = "invalid_request"
            )
        }

        // Notifications (no id) return HTTP 202 Accepted per MCP Streamable HTTP spec
        if (method.startsWith("notifications/") || (id == null && method == "notifications/initialized")) {
            return RpcProcessResult(httpStatus = 202, responseJson = null, methodSummary = method)
        }

        return when (method) {
            "initialize" -> {
                @Suppress("UNCHECKED_CAST")
                val clientInfo = params["clientInfo"] as? Map<String, Any?>
                val clientTitle = (clientInfo?.get("name") as? String)?.ifBlank { null } ?: sessionClientName
                val requestedVersion = (params["protocolVersion"] as? String).orEmpty().trim()
                val protocolVersion = negotiateProtocolVersion(requestedVersion)

                val result = linkedMapOf<String, Any>(
                    "protocolVersion" to protocolVersion,
                    "capabilities" to linkedMapOf(
                        "tools" to mapOf("listChanged" to false),
                        "resources" to mapOf("subscribe" to false, "listChanged" to false),
                        "prompts" to mapOf("listChanged" to false),
                        "logging" to emptyMap<String, Any>()
                    ),
                    "serverInfo" to linkedMapOf(
                        "name" to SERVER_NAME,
                        "version" to SERVER_VERSION,
                        "title" to "ORION Android Autonomous Device MCP Server"
                    ),
                    "instructions" to SERVER_INSTRUCTIONS
                )
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(id, result),
                    negotiatedClientName = clientTitle,
                    negotiatedProtocolVersion = protocolVersion,
                    methodSummary = "initialize($protocolVersion)"
                )
            }

            "ping" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, emptyMap<String, Any>()),
                methodSummary = "ping"
            )

            "logging/setLevel" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, emptyMap<String, Any>()),
                methodSummary = "logging/setLevel"
            )

            "tools/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("tools" to buildToolDefinitions())),
                methodSummary = "tools/list"
            )

            "tools/call" -> {
                val toolName = (params["name"] as? String).orEmpty().trim()
                @Suppress("UNCHECKED_CAST")
                val arguments = params["arguments"] as? Map<String, Any?> ?: emptyMap()
                if (toolName.isEmpty()) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcError(id, -32602, "Missing tool name in tools/call"),
                        methodSummary = "tools/call(missing)"
                    )
                }

                val currentState = OrionMcpStateBus.state.value
                if (currentState.emergencyStopped) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcSuccess(
                            id,
                            mapOf(
                                "isError" to true,
                                "content" to listOf(
                                    mapOf(
                                        "type" to "text",
                                        "text" to "BLOCKED: Device owner triggered Emergency Stop on ORION. Resume on phone before calling mobile tools."
                                    )
                                )
                            )
                        ),
                        methodSummary = "tools/call($toolName:stopped)"
                    )
                }
                if (!currentState.masterAutomationEnabled) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcSuccess(
                            id,
                            mapOf(
                                "isError" to true,
                                "content" to listOf(
                                    mapOf(
                                        "type" to "text",
                                        "text" to "BLOCKED: Master automation switch is turned off on Orion. Re-enable it in Security Center before invoking tools."
                                    )
                                )
                            )
                        ),
                        methodSummary = "tools/call($toolName:master_off)"
                    )
                }
                if (toolName in currentState.revokedTools) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcSuccess(
                            id,
                            mapOf(
                                "isError" to true,
                                "content" to listOf(
                                    mapOf(
                                        "type" to "text",
                                        "text" to "PERMISSION_DENIED: Permission for tool '$toolName' has been revoked by the device owner."
                                    )
                                )
                            )
                        ),
                        methodSummary = "tools/call($toolName:revoked)"
                    )
                }
                if (currentState.isPaused) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcSuccess(
                            id,
                            mapOf(
                                "isError" to true,
                                "content" to listOf(
                                    mapOf(
                                        "type" to "text",
                                        "text" to "PAUSED: Device owner paused ORION MCP execution. Ask the user to tap Resume on the floating ORION orb."
                                    )
                                )
                            )
                        ),
                        methodSummary = "tools/call($toolName:paused)"
                    )
                }

                val toolResult = toolHandler.executeTool(toolName, arguments, sessionClientName)
                val responsePayload = linkedMapOf<String, Any>(
                    "content" to toolResult.content,
                    "isError" to toolResult.isError
                )
                if (toolResult.structuredContent != null) {
                    responsePayload["structuredContent"] = toolResult.structuredContent
                }
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(id, responsePayload),
                    methodSummary = "tools/call($toolName)"
                )
            }

            "resources/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("resources" to buildResourceDefinitions())),
                methodSummary = "resources/list"
            )

            "resources/templates/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("resourceTemplates" to buildResourceTemplateDefinitions())),
                methodSummary = "resources/templates/list"
            )

            "resources/read" -> {
                val uri = (params["uri"] as? String).orEmpty().trim()
                if (uri.isEmpty()) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcError(id, -32602, "Missing resource uri"),
                        methodSummary = "resources/read(missing)"
                    )
                }
                val (mimeType, textBody) = toolHandler.readResource(uri, sessionClientName)
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(
                        id,
                        mapOf(
                            "contents" to listOf(
                                mapOf(
                                    "uri" to uri,
                                    "mimeType" to mimeType,
                                    "text" to textBody
                                )
                            )
                        )
                    ),
                    methodSummary = "resources/read($uri)"
                )
            }

            "prompts/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("prompts" to buildPromptDefinitions())),
                methodSummary = "prompts/list"
            )

            "prompts/get" -> {
                val promptName = (params["name"] as? String).orEmpty().trim()
                @Suppress("UNCHECKED_CAST")
                val promptArgs = params["arguments"] as? Map<String, Any?> ?: emptyMap()
                val rendered = renderPrompt(promptName, promptArgs)
                    ?: return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcError(id, -32602, "Unknown prompt: $promptName"),
                        methodSummary = "prompts/get(unknown)"
                    )
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(id, rendered),
                    methodSummary = "prompts/get($promptName)"
                )
            }

            else -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcError(id, -32601, "Method not found: $method"),
                methodSummary = "unknown($method)"
            )
        }
    }

    private fun jsonRpcSuccess(id: Any?, result: Any): String {
        val payload = linkedMapOf<String, Any?>(
            "jsonrpc" to "2.0",
            "id" to id,
            "result" to result
        )
        return mapAdapter.toJson(payload)
    }

    private fun jsonRpcError(id: Any?, code: Int, message: String): String {
        val payload = linkedMapOf<String, Any?>(
            "jsonrpc" to "2.0",
            "id" to id,
            "error" to mapOf("code" to code, "message" to message)
        )
        return mapAdapter.toJson(payload)
    }

    companion object {
        const val SERVER_NAME = "orion-android-mcp"
        const val SERVER_VERSION = "2.1.0"
        const val LATEST_PROTOCOL_VERSION = "2025-06-18"

        val SUPPORTED_PROTOCOL_VERSIONS = setOf(
            "2025-11-25",
            "2025-06-18",
            "2025-03-26",
            "2024-11-05"
        )

        fun negotiateProtocolVersion(requested: String): String = when {
            requested in SUPPORTED_PROTOCOL_VERSIONS -> requested
            requested.startsWith("2025-11") -> "2025-11-25"
            requested.startsWith("2025-06") -> "2025-06-18"
            requested.startsWith("2025-") -> "2025-03-26"
            requested.startsWith("2024-") -> "2024-11-05"
            else -> LATEST_PROTOCOL_VERSION
        }

        const val SERVER_INSTRUCTIONS =
            "ORION exposes real, verified Android device observation and control via MCP (compatible with ChatGPT Connectors, Claude, Gemini, and SPIKE). " +
                "Use `search` and `fetch` to locate and inspect live screen elements, installed apps, or workflow telemetry, " +
                "and always call `observe_screen` or `get_accessibility_tree` before tapping or typing. " +
                "Use `open_app`, `open_url`, `tap_element`, `long_press_element`, `type_text`, `swipe`, `swipe_or_scroll`, `press_back`, " +
                "and workflow tools (`execute_workflow`, `get_workflow_status`, `stop_workflow`). " +
                "Every interaction respects ORION Autonomy Levels 0-4, re-observes to verify results, and redacts password/2FA/OAuth screens."

        fun buildResourceDefinitions(): List<Map<String, Any>> = listOf(
            mapOf(
                "uri" to "orion://screen/live",
                "name" to "Live Android Screen & UI Hierarchy",
                "description" to "Current sanitized Android foreground app, Accessibility UI tree, and OCR text.",
                "mimeType" to "text/plain"
            ),
            mapOf(
                "uri" to "orion://accessibility/tree",
                "name" to "Structured Android Accessibility Tree",
                "description" to "JSON tree of visible UI elements with coordinates, labels, view IDs, and screen states.",
                "mimeType" to "application/json"
            ),
            mapOf(
                "uri" to "orion://workflow/status",
                "name" to "Active ORION Workflow Status",
                "description" to "Real-time task ID, state, progress, recovery state, and history of active workflow.",
                "mimeType" to "application/json"
            ),
            mapOf(
                "uri" to "orion://colab/state",
                "name" to "Google Colab Workspace Inspection",
                "description" to "Detected Google Colab runtime, GPU/RAM telemetry, visible notebook actions, and Python errors.",
                "mimeType" to "text/plain"
            ),
            mapOf(
                "uri" to "orion://device/status",
                "name" to "ORION Device Readiness Status",
                "description" to "Accessibility, MediaProjection vision, autonomy level, overlay HUD, and safety policy status.",
                "mimeType" to "application/json"
            )
        )

        fun buildResourceTemplateDefinitions(): List<Map<String, Any>> = listOf(
            mapOf(
                "uriTemplate" to "orion://app/{package_name}",
                "name" to "Installed Android App Metadata",
                "description" to "Inspect whether a specific Android package is installed and launchable on the device.",
                "mimeType" to "application/json"
            ),
            mapOf(
                "uriTemplate" to "orion://workflow/{workflow_id}",
                "name" to "ORION Workflow Snapshot",
                "description" to "Fetch detailed execution status and history for an ORION workflow ID.",
                "mimeType" to "application/json"
            )
        )

        fun buildPromptDefinitions(): List<Map<String, Any>> = listOf(
            mapOf(
                "name" to "android_observe_and_act",
                "description" to "Safely observe the current Android screen and execute a verified user-requested action.",
                "arguments" to listOf(
                    mapOf("name" to "goal", "description" to "What the user wants to accomplish on Android.", "required" to true)
                )
            ),
            mapOf(
                "name" to "open_app_and_search",
                "description" to "Open an installed Android app, locate its search input via the accessibility tree, and submit a query.",
                "arguments" to listOf(
                    mapOf("name" to "app", "description" to "App display name or package (e.g., Chrome, YouTube).", "required" to true),
                    mapOf("name" to "query", "description" to "Search query to type.", "required" to true)
                )
            ),
            mapOf(
                "name" to "diagnose_screen_issue",
                "description" to "Inspect the current Android screen and Accessibility tree for errors, dialogs, or Colab tracebacks without mutating state.",
                "arguments" to emptyList<Map<String, Any>>()
            ),
            mapOf(
                "name" to "run_supervised_workflow",
                "description" to "Launch a supervised multi-step ORION automation workflow and monitor status until verified completion.",
                "arguments" to listOf(
                    mapOf("name" to "goal", "description" to "End-to-end multi-step objective.", "required" to true),
                    mapOf("name" to "max_steps", "description" to "Optional maximum steps (default 12).", "required" to false)
                )
            )
        )

        fun renderPrompt(name: String, arguments: Map<String, Any?>): Map<String, Any>? {
            val goal = (arguments["goal"] as? String).orEmpty().trim().ifBlank { "inspect current Android screen" }
            val app = (arguments["app"] as? String).orEmpty().trim().ifBlank { "Chrome" }
            val query = (arguments["query"] as? String).orEmpty().trim().ifBlank { "ORION MCP" }
            val maxSteps = (arguments["max_steps"] as? Number)?.toInt() ?: 12

            val (description, instruction) = when (name) {
                "android_observe_and_act" -> "Observe Android screen and execute verified action" to
                    "First call `observe_screen` and `get_accessibility_tree` to inspect real visible UI elements. " +
                    "Then accomplish this goal step-by-step using semantic Accessibility targets: \"$goal\". " +
                    "Verify the screen changed after every action and stop immediately if a sensitive confirmation or password screen appears."

                "open_app_and_search" -> "Open $app and search for $query" to
                    "1. Call `open_app` with app=\"$app\".\n" +
                    "2. Call `get_accessibility_tree` to locate the editable search input.\n" +
                    "3. Call `tap_element` on the search field, then `type_text` with text=\"$query\".\n" +
                    "4. Submit search and call `observe_screen` to verify the results."

                "diagnose_screen_issue" -> "Read-only Android screen diagnostic" to
                    "Call `get_device_status`, `observe_screen`, and `get_accessibility_tree` (read-only). " +
                    "Summarize the foreground app, any permission dialogs, loading indicators, error messages, or Colab tracebacks without performing any taps."

                "run_supervised_workflow" -> "Run supervised ORION workflow" to
                    "Call `execute_workflow` with goal=\"$goal\" and max_steps=$maxSteps, then poll `get_workflow_status` to report verified progress and completion."

                else -> return null
            }

            return linkedMapOf(
                "description" to description,
                "messages" to listOf(
                    mapOf(
                        "role" to "user",
                        "content" to mapOf(
                            "type" to "text",
                            "text" to instruction
                        )
                    )
                )
            )
        }

        fun buildToolDefinitions(): List<Map<String, Any>> = listOf(
            // ChatGPT Custom Connector & Deep Research standard read-only search/fetch tools
            toolSpec(
                name = "search",
                description = "Search live ORION Android device context—installed apps, visible screen controls, active workflow state, and ORION device resources—returning ChatGPT-compatible result references for `fetch`.",
                properties = mapOf(
                    "query" to mapOf(
                        "type" to "string",
                        "description" to "Search query (e.g., 'chrome', 'search button', 'workflow', 'screen', 'colab', 'status')."
                    )
                ),
                required = listOf("query"),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "fetch",
                description = "Fetch the complete live content and structured metadata for an ORION item ID returned by `search` (such as `orion://screen/live`, `orion://accessibility/tree`, `orion://device/status`, `orion://workflow/status`, or `orion://app/<package>`).",
                properties = mapOf(
                    "id" to mapOf(
                        "type" to "string",
                        "description" to "Unique ORION item ID returned by `search`."
                    )
                ),
                required = listOf("id"),
                readOnly = true,
                destructive = false
            ),
            // Core 15 Android Automation MCP Tools
            toolSpec(
                name = "observe_screen",
                description = "Capture the current Android screen using Accessibility UI hierarchy, on-device ML Kit OCR, and an authorized JPEG screenshot (when MediaProjection Vision is active). Automatically redacts password, 2FA, and OAuth screens. (Backward-compatible alias: get_screen).",
                properties = mapOf(
                    "include_screenshot" to mapOf(
                        "type" to "boolean",
                        "description" to "Include an authorized JPEG screenshot image block if MediaProjection screen capture is active (default true)."
                    )
                ),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "tap_element",
                description = "Tap an Android UI button, link, or control preferentially via semantic Accessibility node (visible text label or Android viewIdResourceName), with optional coordinate fallback, then verify whether the screen changed. (Backward-compatible alias: tap).",
                properties = mapOf(
                    "target_text" to mapOf("type" to "string", "description" to "Visible label or content description to tap (e.g., 'Search', 'Connect', 'Run cell')."),
                    "text" to mapOf("type" to "string", "description" to "Alias for target_text."),
                    "resource_id" to mapOf("type" to "string", "description" to "Optional Android viewIdResourceName."),
                    "x" to mapOf("type" to "number", "description" to "Optional fallback X coordinate in pixels."),
                    "y" to mapOf("type" to "number", "description" to "Optional fallback Y coordinate in pixels."),
                    "expected_change" to mapOf("type" to "string", "description" to "Optional text expected on screen after tapping for verification.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "long_press_element",
                description = "Long-press a visible UI element by label/resource ID or fallback screen coordinate on Android and verify the resulting UI state.",
                properties = mapOf(
                    "target_text" to mapOf("type" to "string", "description" to "Visible label to long-press."),
                    "resource_id" to mapOf("type" to "string", "description" to "Optional Android viewIdResourceName."),
                    "x" to mapOf("type" to "number", "description" to "Optional fallback X coordinate."),
                    "y" to mapOf("type" to "number", "description" to "Optional fallback Y coordinate.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "type_text",
                description = "Type text or code into a focused or targeted editable field on Android (or stage via clipboard paste for multiline code), then verify the screen state.",
                properties = mapOf(
                    "text" to mapOf("type" to "string", "description" to "Text or code to input."),
                    "target_field" to mapOf("type" to "string", "description" to "Optional label or hint of the editable input field."),
                    "use_clipboard_paste" to mapOf("type" to "boolean", "description" to "Set true for multiline code or rich web editors.")
                ),
                required = listOf("text"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "swipe",
                description = "Perform a directional touch swipe gesture on the current Android screen (up, down, left, or right).",
                properties = mapOf(
                    "direction" to mapOf(
                        "type" to "string",
                        "enum" to listOf("down", "up", "left", "right"),
                        "description" to "Swipe gesture direction."
                    )
                ),
                required = listOf("direction"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "swipe_or_scroll",
                description = "Scroll a scrollable Accessibility container or fall back to a directional swipe gesture (up, down, left, or right) and verify content movement.",
                properties = mapOf(
                    "direction" to mapOf(
                        "type" to "string",
                        "enum" to listOf("down", "up", "left", "right"),
                        "description" to "Scroll or swipe direction."
                    )
                ),
                required = listOf("direction"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "press_back",
                description = "Press the Android system Back navigation button via AccessibilityService and verify the resulting foreground screen.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_app",
                description = "Launch an installed Android app by display name or package name (e.g., 'Chrome', 'com.android.chrome', 'Settings'). Respects Selected-App scope when pinned.",
                properties = mapOf(
                    "app" to mapOf("type" to "string", "description" to "App display name (e.g., 'Chrome') or Android package name."),
                    "package_name" to mapOf("type" to "string", "description" to "Optional explicit Android package name.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_url",
                description = "Open an https:// or http:// URL in the Android browser and verify foreground transition.",
                properties = mapOf(
                    "url" to mapOf("type" to "string", "description" to "Full https:// or http:// URL to open on Android.")
                ),
                required = listOf("url"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "get_device_status",
                description = "Return real ORION Android readiness telemetry: Accessibility service status, live MediaProjection status, foreground app, autonomy level (0-4), work scope, and active workflow state.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "get_installed_apps",
                description = "List launchable Android apps installed on the device (display label and package name) with optional substring filter. (Backward-compatible alias: list_installed_apps).",
                properties = mapOf(
                    "filter" to mapOf("type" to "string", "description" to "Optional substring to filter app labels or packages.")
                ),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "execute_workflow",
                description = "Start a supervised multi-step Android automation workflow with unique task ID, step verification, recovery, and autonomy-level guardrails.",
                properties = mapOf(
                    "goal" to mapOf("type" to "string", "description" to "Natural-language automation objective (e.g., 'Open Chrome, search for Python tutorials, and open python.org')."),
                    "max_steps" to mapOf("type" to "integer", "description" to "Optional maximum step budget (clamped by active autonomy level)."),
                    "provider" to mapOf("type" to "string", "description" to "Optional reasoning provider override (SPIKE, OPENAI, GEMINI, ANTHROPIC, OLLAMA, CUSTOM).")
                ),
                required = listOf("goal"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "stop_workflow",
                description = "Immediately stop and cancel any running ORION multi-step automation workflow.",
                properties = mapOf(
                    "workflow_id" to mapOf("type" to "string", "description" to "Optional workflow ID to stop (defaults to active workflow)."),
                    "reason" to mapOf("type" to "string", "description" to "Optional human-readable stop reason.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "get_workflow_status",
                description = "Inspect the live state, task ID, progress, recovery count, execution history, and final result of the active or most recent automation workflow.",
                properties = mapOf(
                    "workflow_id" to mapOf("type" to "string", "description" to "Optional workflow ID filter.")
                ),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "get_accessibility_tree",
                description = "Return a structured JSON representation of the live Android Accessibility UI tree including coordinates, labels, view resource IDs, interactive flags, confidence scores, and detected loading/dialog/error states.",
                properties = mapOf(
                    "interactive_only" to mapOf("type" to "boolean", "description" to "When true, return only clickable, editable, or scrollable nodes (default false)."),
                    "max_nodes" to mapOf("type" to "integer", "description" to "Maximum UI nodes to return (1-120, default 60).")
                ),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "navigate_device",
                description = "Trigger an Android system global action via AccessibilityService: back, home, recents, notifications, quick_settings, lock_screen (API 28+), or screenshot (API 28+).",
                properties = mapOf(
                    "action" to mapOf(
                        "type" to "string",
                        "enum" to listOf("back", "home", "recents", "notifications", "quick_settings", "lock_screen", "screenshot"),
                        "description" to "System navigation or global action."
                    )
                ),
                required = listOf("action"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "double_tap_element",
                description = "Double-tap a visible Android UI element by label/resource ID or fallback screen coordinate.",
                properties = mapOf(
                    "target_text" to mapOf("type" to "string", "description" to "Visible label to double-tap."),
                    "resource_id" to mapOf("type" to "string", "description" to "Optional Android viewIdResourceName."),
                    "x" to mapOf("type" to "number", "description" to "Optional fallback X coordinate."),
                    "y" to mapOf("type" to "number", "description" to "Optional fallback Y coordinate.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_system_settings",
                description = "Open a specific Android Settings panel directly (general, wifi, bluetooth, display, sound, battery, apps, storage, location, accessibility, overlay, notifications, security, date).",
                properties = mapOf(
                    "section" to mapOf(
                        "type" to "string",
                        "enum" to listOf("general", "wifi", "bluetooth", "display", "sound", "battery", "apps", "storage", "location", "accessibility", "overlay", "notifications", "security", "date"),
                        "description" to "Android Settings screen to open."
                    )
                ),
                required = listOf("section"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "get_device_controls",
                description = "Read real Android hardware/system state: battery percentage, charging status, screen interactive state, power save mode, ringer mode, and media/ring/alarm/notification volume percentages.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "set_volume",
                description = "Adjust Android volume percentage (0-100) for a stream: media, ring, alarm, or notification.",
                properties = mapOf(
                    "stream" to mapOf(
                        "type" to "string",
                        "enum" to listOf("media", "ring", "alarm", "notification"),
                        "description" to "Audio stream to adjust."
                    ),
                    "percent" to mapOf(
                        "type" to "integer",
                        "description" to "Target volume percentage from 0 to 100."
                    )
                ),
                required = listOf("stream", "percent"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "get_clipboard",
                description = "Read text currently stored on the Android clipboard (requires approval in guarded autonomy levels; contents are redacted in audit logs).",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "set_clipboard",
                description = "Write text directly to the Android clipboard for pasting into any app.",
                properties = mapOf(
                    "text" to mapOf("type" to "string", "description" to "Text content to copy to the Android clipboard.")
                ),
                required = listOf("text"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "share_content",
                description = "Open the native Android Share sheet with text or a URL so any installed app can receive it.",
                properties = mapOf(
                    "text" to mapOf("type" to "string", "description" to "Text or URL to share."),
                    "title" to mapOf("type" to "string", "description" to "Optional share sheet title or subject.")
                ),
                required = listOf("text"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "set_ringer_mode",
                description = "Switch Android ringer mode between normal, vibrate, or silent (may require Do Not Disturb access for silent mode).",
                properties = mapOf(
                    "mode" to mapOf(
                        "type" to "string",
                        "enum" to listOf("normal", "vibrate", "silent"),
                        "description" to "Target ringer mode."
                    )
                ),
                required = listOf("mode"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "set_alarm",
                description = "Set an Android alarm via the Clock app (uses SET_ALARM permission).",
                properties = mapOf(
                    "hour" to mapOf("type" to "integer", "description" to "Hour of day (0-23)."),
                    "minute" to mapOf("type" to "integer", "description" to "Minute of hour (0-59, default 0)."),
                    "message" to mapOf("type" to "string", "description" to "Optional alarm label."),
                    "skip_ui" to mapOf("type" to "boolean", "description" to "When true, asks Clock app to create the alarm without showing UI.")
                ),
                required = listOf("hour"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "set_timer",
                description = "Start a countdown timer in the Android Clock app.",
                properties = mapOf(
                    "seconds" to mapOf("type" to "integer", "description" to "Timer length in seconds (>0)."),
                    "message" to mapOf("type" to "string", "description" to "Optional timer label."),
                    "skip_ui" to mapOf("type" to "boolean", "description" to "When true, asks Clock app to start immediately.")
                ),
                required = listOf("seconds"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_camera",
                description = "Open the Android Camera app in photo or video mode.",
                properties = mapOf(
                    "mode" to mapOf(
                        "type" to "string",
                        "enum" to listOf("photo", "video"),
                        "description" to "Camera mode (default photo)."
                    )
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_dialer",
                description = "Open the Android Phone dialer prefilled with a number (user places the call; sensitive action gated by approval).",
                properties = mapOf(
                    "phone_number" to mapOf("type" to "string", "description" to "Phone number to prefill.")
                ),
                required = listOf("phone_number"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "compose_sms",
                description = "Open the Android SMS app with a prefilled draft (user must press Send; sensitive action gated by approval).",
                properties = mapOf(
                    "phone_number" to mapOf("type" to "string", "description" to "Recipient phone number."),
                    "body" to mapOf("type" to "string", "description" to "Draft message body.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "compose_email",
                description = "Open the Android email app with a prefilled draft (user must press Send; sensitive action gated by approval).",
                properties = mapOf(
                    "to" to mapOf("type" to "string", "description" to "Recipient email address."),
                    "subject" to mapOf("type" to "string", "description" to "Email subject."),
                    "body" to mapOf("type" to "string", "description" to "Draft email body.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "create_calendar_event",
                description = "Open the Android Calendar app prefilled to create a new event.",
                properties = mapOf(
                    "title" to mapOf("type" to "string", "description" to "Event title."),
                    "location" to mapOf("type" to "string", "description" to "Optional event location."),
                    "description" to mapOf("type" to "string", "description" to "Optional event description."),
                    "begin_ms" to mapOf("type" to "integer", "description" to "Optional start epoch timestamp in ms."),
                    "end_ms" to mapOf("type" to "integer", "description" to "Optional end epoch timestamp in ms.")
                ),
                required = listOf("title"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_maps",
                description = "Open the Android Maps app at a search query or latitude/longitude coordinates.",
                properties = mapOf(
                    "query" to mapOf("type" to "string", "description" to "Place or address search query."),
                    "lat" to mapOf("type" to "number", "description" to "Optional latitude."),
                    "lng" to mapOf("type" to "number", "description" to "Optional longitude.")
                ),
                required = emptyList(),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "colab_inspect_state",
                description = "Inspect the visible Google Colab notebook state on Android: runtime connection, GPU/RAM readout, visible Colab toolbar controls, and any Python tracebacks or CUDA/missing-file errors.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "execute_autonomous_workflow_plan",
                description = "Execute an autonomous multi-step workflow plan dispatched by an external AI MCP server on the local Android system with real Accessibility/Vision verification, Autonomy Level enforcement, and live progress telemetry.",
                properties = mapOf(
                    "workflow_name" to mapOf("type" to "string", "description" to "Human-readable name of this autonomous workflow."),
                    "goal" to mapOf("type" to "string", "description" to "Overall objective of the autonomous Android workflow."),
                    "steps" to mapOf(
                        "type" to "array",
                        "description" to "Ordered list of local Android MCP steps to execute autonomously. Each item has 'tool' (e.g., open_app, observe_screen, get_accessibility_tree, tap_element, type_text, swipe_or_scroll, open_url, press_back, navigate_device, wait), 'arguments' (object), and optional 'delay_ms' (integer).",
                        "items" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "tool" to mapOf("type" to "string"),
                                "arguments" to mapOf("type" to "object"),
                                "delay_ms" to mapOf("type" to "integer")
                            ),
                            "required" to listOf("tool")
                        )
                    ),
                    "stop_on_error" to mapOf("type" to "boolean", "description" to "Halt immediately if any step fails verification (default true).")
                ),
                required = listOf("goal", "steps"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "communicate_with_peer_ai_mcp",
                description = "Send a live MCP 2025-06-18 JSON-RPC request from ORION MCP Server to a connected external AI MCP Server (handshake/discover tools or invoke a remote AI tool) for bidirectional AI-to-ORION workflow orchestration.",
                properties = mapOf(
                    "server_url" to mapOf("type" to "string", "description" to "Optional Peer AI MCP Server URL (defaults to the Peer AI MCP Server configured in ORION)."),
                    "action" to mapOf("type" to "string", "enum" to listOf("discover", "call_tool"), "description" to "Either 'discover' (initialize + tools/list) or 'call_tool' (tools/call)."),
                    "tool_name" to mapOf("type" to "string", "description" to "Remote AI MCP tool name when action='call_tool'."),
                    "arguments" to mapOf("type" to "object", "description" to "JSON arguments object for the remote AI MCP tool.")
                ),
                required = listOf("action"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "get_peer_ai_mcp_status",
                description = "Inspect the connected external Peer AI MCP Server status, protocol version, discovered remote AI tools, and last exchange latency.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            )
        )

        enum class McpToolRiskTier(val label: String) {
            READ("Read"),
            ACTION("Action"),
            SENSITIVE("Sensitive")
        }

        data class McpToolCatalogEntry(
            val name: String,
            val category: String,
            val riskTier: McpToolRiskTier,
            val description: String
        )

        private val sensitiveToolNames = setOf(
            "get_clipboard",
            "open_dialer",
            "compose_sms",
            "compose_email"
        )

        /**
         * Single-source-of-truth live tool catalog derived straight from [buildToolDefinitions]
         * so UI screens and diagnostics never drift from the actual MCP server schema.
         */
        fun getToolCatalog(): List<McpToolCatalogEntry> {
            return buildToolDefinitions().map { spec ->
                val name = spec["name"] as String
                val description = spec["description"] as String
                @Suppress("UNCHECKED_CAST")
                val annotations = spec["annotations"] as? Map<String, Any>
                val isReadOnly = annotations?.get("readOnlyHint") == true
                val tier = when {
                    name in sensitiveToolNames -> McpToolRiskTier.SENSITIVE
                    isReadOnly -> McpToolRiskTier.READ
                    else -> McpToolRiskTier.ACTION
                }
                val category = when (name) {
                    "search", "fetch", "observe_screen", "get_accessibility_tree", "get_device_status", "get_installed_apps", "colab_inspect_state" -> "Observe"
                    "tap_element", "long_press_element", "double_tap_element", "type_text", "swipe", "swipe_or_scroll", "press_back", "navigate_device" -> "Screen & UI"
                    "get_device_controls", "set_volume", "set_ringer_mode", "open_system_settings", "get_clipboard", "set_clipboard", "share_content" -> "Device Controls"
                    "open_app", "open_url", "set_alarm", "set_timer", "open_camera", "open_dialer", "compose_sms", "compose_email", "create_calendar_event", "open_maps" -> "Apps & Intents"
                    else -> "Workflows & Peer"
                }
                McpToolCatalogEntry(name = name, category = category, riskTier = tier, description = description)
            }
        }

        private fun toolSpec(
            name: String,
            description: String,
            properties: Map<String, Any>,
            required: List<String>,
            readOnly: Boolean,
            destructive: Boolean
        ): Map<String, Any> = linkedMapOf(
            "name" to name,
            "description" to description,
            "inputSchema" to linkedMapOf(
                "type" to "object",
                "properties" to properties,
                "required" to required
            ),
            "annotations" to mapOf(
                "readOnlyHint" to readOnly,
                "destructiveHint" to destructive,
                "idempotentHint" to readOnly,
                "openWorldHint" to true
            )
        )
    }
}
