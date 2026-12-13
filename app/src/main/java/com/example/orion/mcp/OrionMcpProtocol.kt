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

data class McpPendingApproval(
    val callId: String,
    val clientName: String,
    val toolName: String,
    val reason: String,
    val targetSummary: String
)

data class McpServerRuntimeState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val emergencyStopped: Boolean = false,
    val port: Int = 8765,
    val addressName: String = "orion.open",
    val localLanIp: String = "127.0.0.1",
    val publicTunnelUrl: String = "",
    val activeSessionsCount: Int = 0,
    val lastConnectedClient: String = "Awaiting ChatGPT, Claude, or Gemini connector",
    val totalToolCalls: Int = 0,
    val activeToolName: String? = null,
    val scopeMode: String = "ENTIRE_SCREEN", // "ENTIRE_SCREEN" or "SELECTED_APP"
    val targetAppPackage: String = "",
    val targetAppLabel: String = "",
    val autonomyLevel: Int = 2,
    val lastStatusMessage: String = "Start the MCP Server to connect SPIKE, ChatGPT, Claude, or Gemini to Android.",
    val pendingApproval: McpPendingApproval? = null,
    val recentCalls: List<McpToolCallRecord> = emptyList()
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
    val isPublicHttpsTunnel: Boolean
        get() = effectiveConnectorUrl.startsWith("https://", ignoreCase = true)
    val displayHostLabel: String
        get() = extractDisplayHost(effectiveConnectorUrl).ifBlank { "$localLanIp:$port" }

    companion object {
        private val PUBLIC_TUNNEL_SUFFIXES = listOf(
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
         * Validates a user-entered custom MCP address name (e.g., "orion.open", "http://Orion.open/mcp")
         * or public HTTPS tunnel URL (e.g., "https://abc.trycloudflare.com").
         * Returns null when valid, or an explanatory error message when invalid.
         */
        fun validateAddressInput(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null // Empty resets to local LAN IP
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
                    return "Enter a valid hostname or domain (for example orion.open)."
                }
                return null
            }
            if (trimmed.contains("..") || trimmed.startsWith(".") || trimmed.endsWith(".")) {
                return "Enter a valid address name (for example orion.open or your tunnel domain)."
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
            return if (validHost) null else "Use letters, numbers, dots, or hyphens (for example orion.open)."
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
 * Shared live telemetry & human-in-the-loop approval bus between the embedded MCP Server,
 * Foreground Service, Floating Control Overlay HUD, and Launcher UI.
 */
object OrionMcpStateBus {
    private val _state = MutableStateFlow(McpServerRuntimeState())
    val state: StateFlow<McpServerRuntimeState> = _state.asStateFlow()

    @Volatile
    private var pendingDeferred: CompletableDeferred<Boolean>? = null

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
        _state.value = _state.value.copy(
            emergencyStopped = true,
            isPaused = true,
            activeToolName = null,
            pendingApproval = null,
            lastStatusMessage = "Emergency Stop active — all incoming AI connector tool calls rejected."
        )
    }

    fun clearEmergencyStop() {
        _state.value = _state.value.copy(
            emergencyStopped = false,
            isPaused = false,
            lastStatusMessage = "MCP Server ready for ChatGPT, Claude, and Gemini tool calls."
        )
    }
}

data class McpToolResult(
    val content: List<Map<String, Any>>,
    val isError: Boolean = false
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
 * Compatible with ChatGPT Custom MCP Connectors, Claude Remote MCP Integrations,
 * and Gemini MCP Clients (Protocol Versions 2025-03-26 & 2024-11-05).
 */
class OrionMcpProtocolEngine(
    private val toolHandler: McpToolHandler
) {
    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    data class RpcProcessResult(
        val httpStatus: Int,
        val responseJson: String?, // null for 202 Accepted notifications
        val negotiatedClientName: String? = null
    )

    suspend fun handleJsonRpc(
        rawBody: String,
        sessionClientName: String = "AI Connector"
    ): RpcProcessResult {
        val request = runCatching { mapAdapter.fromJson(rawBody) }.getOrNull()
            ?: return RpcProcessResult(
                httpStatus = 400,
                responseJson = jsonRpcError(null, -32700, "Parse error: invalid JSON-RPC payload")
            )

        val id = request["id"]
        val method = (request["method"] as? String).orEmpty().trim()
        @Suppress("UNCHECKED_CAST")
        val params = request["params"] as? Map<String, Any?> ?: emptyMap()

        if (method.isEmpty()) {
            return RpcProcessResult(
                httpStatus = 400,
                responseJson = jsonRpcError(id, -32600, "Invalid Request: missing method")
            )
        }

        // Notifications (no id) return HTTP 202 Accepted per MCP Streamable HTTP spec
        if (method.startsWith("notifications/") || id == null && method == "notifications/initialized") {
            return RpcProcessResult(httpStatus = 202, responseJson = null)
        }

        return when (method) {
            "initialize" -> {
                @Suppress("UNCHECKED_CAST")
                val clientInfo = params["clientInfo"] as? Map<String, Any?>
                val clientTitle = (clientInfo?.get("name") as? String)?.ifBlank { null } ?: sessionClientName
                val requestedVersion = (params["protocolVersion"] as? String).orEmpty()
                val protocolVersion = when {
                    requestedVersion.startsWith("2025-") -> "2025-03-26"
                    requestedVersion.startsWith("2024-") -> "2024-11-05"
                    else -> "2025-03-26"
                }

                val result = linkedMapOf<String, Any>(
                    "protocolVersion" to protocolVersion,
                    "capabilities" to mapOf(
                        "tools" to mapOf("listChanged" to false),
                        "resources" to mapOf("subscribe" to false, "listChanged" to false)
                    ),
                    "serverInfo" to mapOf(
                        "name" to SERVER_NAME,
                        "version" to SERVER_VERSION,
                        "title" to "ORION Android Autonomous Device MCP Server"
                    ),
                    "instructions" to SERVER_INSTRUCTIONS
                )
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(id, result),
                    negotiatedClientName = clientTitle
                )
            }

            "ping" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, emptyMap<String, Any>())
            )

            "tools/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("tools" to buildToolDefinitions()))
            )

            "tools/call" -> {
                val toolName = (params["name"] as? String).orEmpty().trim()
                @Suppress("UNCHECKED_CAST")
                val arguments = params["arguments"] as? Map<String, Any?> ?: emptyMap()
                if (toolName.isEmpty()) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcError(id, -32602, "Missing tool name in tools/call")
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
                        )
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
                        )
                    )
                }

                val toolResult = toolHandler.executeTool(toolName, arguments, sessionClientName)
                RpcProcessResult(
                    httpStatus = 200,
                    responseJson = jsonRpcSuccess(
                        id,
                        mapOf(
                            "content" to toolResult.content,
                            "isError" to toolResult.isError
                        )
                    )
                )
            }

            "resources/list" -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcSuccess(id, mapOf("resources" to buildResourceDefinitions()))
            )

            "resources/read" -> {
                val uri = (params["uri"] as? String).orEmpty().trim()
                if (uri.isEmpty()) {
                    return RpcProcessResult(
                        httpStatus = 200,
                        responseJson = jsonRpcError(id, -32602, "Missing resource uri")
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
                    )
                )
            }

            else -> RpcProcessResult(
                httpStatus = 200,
                responseJson = jsonRpcError(id, -32601, "Method not found: $method")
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
        const val SERVER_VERSION = "2.0.0"

        const val SERVER_INSTRUCTIONS =
            "ORION exposes real, verified Android device observation and control via MCP. " +
                "Always call `observe_screen` or `get_accessibility_tree` before tapping or typing so you act on real UI controls. " +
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

        fun buildToolDefinitions(): List<Map<String, Any>> = listOf(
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
                description = "Trigger an Android system navigation action: back, home, or recents.",
                properties = mapOf(
                    "action" to mapOf(
                        "type" to "string",
                        "enum" to listOf("back", "home", "recents"),
                        "description" to "System navigation key."
                    )
                ),
                required = listOf("action"),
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
            )
        )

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
