package com.example.orion.mcp

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class PeerAiMcpStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class PeerAiMcpToolSummary(
    val name: String,
    val description: String
)

data class PeerAiMcpRuntimeState(
    val serverName: String = "External AI MCP Server",
    val serverUrl: String = "",
    val status: PeerAiMcpStatus = PeerAiMcpStatus.DISCONNECTED,
    val protocolVersion: String = "",
    val sessionId: String = "",
    val remoteServerInfo: String = "",
    val discoveredTools: List<PeerAiMcpToolSummary> = emptyList(),
    val lastMessage: String = "Connect an external AI MCP server (e.g., AI Orchestrator, Claude/Custom MCP) for two-way autonomous Android workflows.",
    val lastExchangeMs: Long = 0L
)

object OrionPeerAiMcpStateBus {
    private val _state = MutableStateFlow(PeerAiMcpRuntimeState())
    val state: StateFlow<PeerAiMcpRuntimeState> = _state.asStateFlow()

    fun update(transform: (PeerAiMcpRuntimeState) -> PeerAiMcpRuntimeState) {
        _state.value = transform(_state.value)
    }

    fun reset(message: String = "Disconnected from Peer AI MCP server.") {
        _state.value = _state.value.copy(
            status = PeerAiMcpStatus.DISCONNECTED,
            sessionId = "",
            discoveredTools = emptyList(),
            lastMessage = message
        )
    }
}

data class PeerMcpCallOutcome(
    val ok: Boolean,
    val httpStatus: Int,
    val toolName: String,
    val responseText: String,
    val latencyMs: Long,
    val error: String? = null
)

/**
 * Real MCP 2025-06-18 Streamable HTTP Client enabling ORION MCP Server on Android
 * to communicate bidirectionally with external AI MCP Servers.
 */
class OrionPeerAiMcpBridge(
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val requestIdCounter = AtomicInteger(1)

    @Volatile
    private var activeSessionId: String = ""

    @Volatile
    private var activeEndpointUrl: String = ""

    suspend fun connectAndDiscover(
        rawServerUrl: String,
        serverLabel: String = "External AI MCP Server",
        bearerToken: String = ""
    ): Result<PeerAiMcpRuntimeState> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizePeerMcpUrl(rawServerUrl)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Enter a valid http:// or https:// Peer AI MCP Server URL (for example https://ai-mcp.example.com/mcp or http://192.168.1.50:8790/mcp).")
            )

        OrionPeerAiMcpStateBus.update {
            it.copy(
                serverName = serverLabel.ifBlank { "External AI MCP Server" },
                serverUrl = normalizedUrl,
                status = PeerAiMcpStatus.CONNECTING,
                lastMessage = "Handshaking MCP 2025-06-18 with $normalizedUrl…"
            )
        }

        val startedAt = System.currentTimeMillis()
        runCatching {
            // 1. JSON-RPC initialize
            val initBody = mapAdapter.toJson(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to requestIdCounter.getAndIncrement(),
                    "method" to "initialize",
                    "params" to linkedMapOf(
                        "protocolVersion" to OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION,
                        "capabilities" to emptyMap<String, Any>(),
                        "clientInfo" to linkedMapOf(
                            "name" to "ORION Android MCP Bridge",
                            "version" to OrionMcpProtocolEngine.SERVER_VERSION
                        )
                    )
                )
            )
            val initResp = executeRpcPost(normalizedUrl, initBody, bearerToken, sessionId = "")
            if (initResp.httpCode !in 200..299) {
                error("Peer AI MCP initialize returned HTTP ${initResp.httpCode}: ${initResp.body.take(200)}")
            }
            val parsedInit = parseJsonOrSsePayload(initResp.body)
                ?: error("Peer AI MCP server returned non-JSON initialize payload.")
            val initError = parsedInit["error"] as? Map<*, *>
            if (initError != null) {
                error("Peer AI MCP initialize error: ${initError["message"] ?: initError}")
            }

            @Suppress("UNCHECKED_CAST")
            val resultObj = parsedInit["result"] as? Map<String, Any?> ?: emptyMap()
            val negotiatedProto = (resultObj["protocolVersion"] as? String).orEmpty()
                .ifBlank { OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION }
            @Suppress("UNCHECKED_CAST")
            val serverInfo = resultObj["serverInfo"] as? Map<String, Any?> ?: emptyMap()
            val remoteName = (serverInfo["name"] as? String).orEmpty().ifBlank { serverLabel }
            val remoteVer = (serverInfo["version"] as? String).orEmpty()
            val sessionId = initResp.sessionId

            activeEndpointUrl = normalizedUrl
            activeSessionId = sessionId

            // 2. Best-effort notifications/initialized
            val notifyBody = mapAdapter.toJson(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "method" to "notifications/initialized",
                    "params" to emptyMap<String, Any>()
                )
            )
            runCatching { executeRpcPost(normalizedUrl, notifyBody, bearerToken, sessionId) }

            // 3. Discover remote AI tools via tools/list
            val listBody = mapAdapter.toJson(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to requestIdCounter.getAndIncrement(),
                    "method" to "tools/list",
                    "params" to emptyMap<String, Any>()
                )
            )
            val listResp = executeRpcPost(normalizedUrl, listBody, bearerToken, sessionId)
            val tools = mutableListOf<PeerAiMcpToolSummary>()
            if (listResp.httpCode in 200..299) {
                val parsedList = parseJsonOrSsePayload(listResp.body)
                @Suppress("UNCHECKED_CAST")
                val listResult = parsedList?.get("result") as? Map<String, Any?>
                @Suppress("UNCHECKED_CAST")
                val rawTools = listResult?.get("tools") as? List<Map<String, Any?>> ?: emptyList()
                rawTools.forEach { t ->
                    val name = (t["name"] as? String).orEmpty().trim()
                    if (name.isNotEmpty()) {
                        tools.add(
                            PeerAiMcpToolSummary(
                                name = name,
                                description = (t["description"] as? String).orEmpty().trim()
                            )
                        )
                    }
                }
            }

            val elapsed = System.currentTimeMillis() - startedAt
            val nextState = PeerAiMcpRuntimeState(
                serverName = serverLabel.ifBlank { remoteName },
                serverUrl = normalizedUrl,
                status = PeerAiMcpStatus.CONNECTED,
                protocolVersion = negotiatedProto,
                sessionId = sessionId,
                remoteServerInfo = if (remoteVer.isNotBlank()) "$remoteName v$remoteVer" else remoteName,
                discoveredTools = tools,
                lastMessage = "Connected to $remoteName ($negotiatedProto) • ${tools.size} AI tools discovered in ${elapsed}ms.",
                lastExchangeMs = elapsed
            )
            OrionPeerAiMcpStateBus.update { nextState }
            nextState
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to connect to Peer AI MCP server."
            OrionPeerAiMcpStateBus.update {
                it.copy(
                    status = PeerAiMcpStatus.ERROR,
                    lastMessage = msg,
                    lastExchangeMs = System.currentTimeMillis() - startedAt
                )
            }
        }
    }

    suspend fun callPeerTool(
        rawServerUrl: String,
        toolName: String,
        arguments: Map<String, Any?> = emptyMap(),
        bearerToken: String = ""
    ): PeerMcpCallOutcome = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val normalizedUrl = normalizePeerMcpUrl(rawServerUrl)
            ?: return@withContext PeerMcpCallOutcome(
                ok = false,
                httpStatus = 400,
                toolName = toolName,
                responseText = "",
                latencyMs = 0L,
                error = "Invalid Peer AI MCP Server URL."
            )

        runCatching {
            val sessionToUse = if (normalizedUrl == activeEndpointUrl && activeSessionId.isNotBlank()) {
                activeSessionId
            } else {
                val init = connectAndDiscover(normalizedUrl, bearerToken = bearerToken)
                init.getOrNull()?.sessionId.orEmpty()
            }

            val payload = mapAdapter.toJson(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to requestIdCounter.getAndIncrement(),
                    "method" to "tools/call",
                    "params" to linkedMapOf(
                        "name" to toolName,
                        "arguments" to arguments
                    )
                )
            )
            val resp = executeRpcPost(normalizedUrl, payload, bearerToken, sessionToUse)
            val elapsed = System.currentTimeMillis() - startedAt
            val parsed = parseJsonOrSsePayload(resp.body)
            val rpcError = parsed?.get("error") as? Map<*, *>
            if (resp.httpCode !in 200..299 || rpcError != null) {
                val errText = rpcError?.get("message")?.toString() ?: "HTTP ${resp.httpCode}: ${resp.body.take(240)}"
                OrionPeerAiMcpStateBus.update {
                    it.copy(lastMessage = "Peer tool $toolName failed: $errText", lastExchangeMs = elapsed)
                }
                return@runCatching PeerMcpCallOutcome(
                    ok = false,
                    httpStatus = resp.httpCode,
                    toolName = toolName,
                    responseText = resp.body,
                    latencyMs = elapsed,
                    error = errText
                )
            }

            @Suppress("UNCHECKED_CAST")
            val resultObj = parsed?.get("result") as? Map<String, Any?>
            val isToolError = resultObj?.get("isError") as? Boolean ?: false
            @Suppress("UNCHECKED_CAST")
            val contentList = resultObj?.get("content") as? List<Map<String, Any?>> ?: emptyList()
            val combinedText = contentList
                .mapNotNull { it["text"] as? String }
                .joinToString("\n")
                .ifBlank { resp.body }

            OrionPeerAiMcpStateBus.update {
                it.copy(
                    status = PeerAiMcpStatus.CONNECTED,
                    lastMessage = "Exchanged MCP tool '$toolName' with ${it.serverName} (${elapsed}ms).",
                    lastExchangeMs = elapsed
                )
            }
            PeerMcpCallOutcome(
                ok = !isToolError,
                httpStatus = resp.httpCode,
                toolName = toolName,
                responseText = combinedText,
                latencyMs = elapsed,
                error = if (isToolError) combinedText else null
            )
        }.getOrElse { err ->
            PeerMcpCallOutcome(
                ok = false,
                httpStatus = 0,
                toolName = toolName,
                responseText = "",
                latencyMs = System.currentTimeMillis() - startedAt,
                error = err.localizedMessage ?: "Peer AI MCP call failed."
            )
        }
    }

    private data class RawRpcHttpResponse(
        val httpCode: Int,
        val sessionId: String,
        val body: String
    )

    private fun executeRpcPost(
        endpointUrl: String,
        jsonBody: String,
        bearerToken: String,
        sessionId: String
    ): RawRpcHttpResponse {
        val reqBuilder = Request.Builder()
            .url(endpointUrl)
            .addHeader("Accept", "application/json, text/event-stream")
            .addHeader("MCP-Protocol-Version", OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION)
            .addHeader("User-Agent", "ORION-Android-MCP/${OrionMcpProtocolEngine.SERVER_VERSION}")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))

        val cleanToken = bearerToken.trim()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer $cleanToken")
        }
        if (sessionId.isNotBlank()) {
            reqBuilder.addHeader("Mcp-Session-Id", sessionId)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            return RawRpcHttpResponse(
                httpCode = resp.code,
                sessionId = resp.header("Mcp-Session-Id").orEmpty().ifBlank { sessionId },
                body = resp.body?.string().orEmpty()
            )
        }
    }

    private fun parseJsonOrSsePayload(raw: String): Map<String, Any?>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            return runCatching { mapAdapter.fromJson(trimmed) }.getOrNull()
        }
        // Support text/event-stream responses (`data: {...}`)
        val dataLines = trimmed.lines()
            .map { it.trim() }
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter { it.startsWith("{") }
        val lastJson = dataLines.lastOrNull() ?: return null
        return runCatching { mapAdapter.fromJson(lastJson) }.getOrNull()
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val VAULT_PEER_AI_MCP_TOKEN_KEY = "ORION_PEER_AI_MCP_TOKEN"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        fun normalizePeerMcpUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            if (scheme != "https" && scheme != "http") return null
            if (host.isBlank() || host.contains("..")) return null
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val cleanPath = uri.rawPath.orEmpty().trimEnd('/')
            val finalPath = if (cleanPath.isBlank()) "/mcp" else cleanPath
            return "$scheme://$host$portPart$finalPath"
        }
    }
}
