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
    val localLanIp: String = "127.0.0.1",
    val publicTunnelUrl: String = "",
    val activeSessionsCount: Int = 0,
    val lastConnectedClient: String = "Awaiting ChatGPT, Claude, or Gemini connector",
    val totalToolCalls: Int = 0,
    val activeToolName: String? = null,
    val scopeMode: String = "ENTIRE_SCREEN", // "ENTIRE_SCREEN" or "SELECTED_APP"
    val targetAppPackage: String = "",
    val targetAppLabel: String = "",
    val lastStatusMessage: String = "Start the MCP Server to let ChatGPT, Claude, or Gemini control Android without any AI API key.",
    val pendingApproval: McpPendingApproval? = null,
    val recentCalls: List<McpToolCallRecord> = emptyList()
) {
    val isAppScoped: Boolean get() = scopeMode == "SELECTED_APP" && targetAppPackage.isNotBlank()
    val scopeDisplayLabel: String
        get() = if (isAppScoped) "App: ${targetAppLabel.ifBlank { targetAppPackage }}" else "Entire Screen (Any Work)"
    val lanMcpEndpoint: String get() = "http://$localLanIp:$port/mcp"
    val lanSseEndpoint: String get() = "http://$localLanIp:$port/sse"
    val effectiveConnectorUrl: String
        get() = publicTunnelUrl.trim().trimEnd('/').let { tunnel ->
            when {
                tunnel.isEmpty() -> lanMcpEndpoint
                tunnel.endsWith("/mcp") -> tunnel
                else -> "$tunnel/mcp"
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
        const val SERVER_VERSION = "1.0.0"

        const val SERVER_INSTRUCTIONS =
            "ORION connects your chat directly to the user's Android device. " +
                "Always call `observe_screen` (or `colab_inspect_state` when inside Google Colab) before tapping or typing so you see verified UI controls. " +
                "Every action automatically re-observes the screen to verify whether the UI changed. " +
                "Password, 2FA, and OAuth screens are automatically blanked for user privacy."

        fun buildResourceDefinitions(): List<Map<String, Any>> = listOf(
            mapOf(
                "uri" to "orion://screen/live",
                "name" to "Live Android Screen & UI Hierarchy",
                "description" to "Current sanitized Android foreground app, Accessibility UI tree, and OCR text.",
                "mimeType" to "text/plain"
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
                "description" to "Accessibility, MediaProjection vision, overlay HUD, and safety policy status.",
                "mimeType" to "application/json"
            )
        )

        fun buildToolDefinitions(): List<Map<String, Any>> = listOf(
            toolSpec(
                name = "observe_screen",
                description = "Observe the current Android screen using Accessibility UI hierarchy, on-device OCR, and an authorized live screenshot (JPEG image block when Vision is active). Automatically redacts password and OAuth screens.",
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
                name = "colab_inspect_state",
                description = "Inspect the visible Google Colab notebook state on Android: runtime connection, GPU/RAM readout, visible Colab toolbar controls, and any Python tracebacks or CUDA/missing-file errors.",
                properties = emptyMap(),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "tap_element",
                description = "Tap an Android UI button, link, or control by visible text label, Android view resource ID, or fallback screen coordinates, then verify the resulting screen change.",
                properties = mapOf(
                    "target_text" to mapOf("type" to "string", "description" to "Visible label or content description to tap (e.g., 'Connect', 'Run cell', '+ Code')."),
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
                description = "Long-press a visible UI element or screen coordinate on Android.",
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
                description = "Type text or Python code into a focused or targeted editable field on Android (or copy & paste into a Google Colab cell), then verify the screen state.",
                properties = mapOf(
                    "text" to mapOf("type" to "string", "description" to "Text or Python code to input."),
                    "target_field" to mapOf("type" to "string", "description" to "Optional label or hint of the input field to target."),
                    "use_clipboard_paste" to mapOf("type" to "boolean", "description" to "Set true for multiline Python code or Colab code editors.")
                ),
                required = listOf("text"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "swipe_or_scroll",
                description = "Scroll or swipe the current Android screen (up, down, left, or right).",
                properties = mapOf(
                    "direction" to mapOf(
                        "type" to "string",
                        "enum" to listOf("down", "up", "left", "right"),
                        "description" to "Scroll/swipe direction."
                    )
                ),
                required = listOf("direction"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "open_url",
                description = "Open an https:// or http:// URL (such as a Google Colab notebook or GitHub repository) in the Android browser.",
                properties = mapOf(
                    "url" to mapOf("type" to "string", "description" to "Full https:// URL to open on the phone.")
                ),
                required = listOf("url"),
                readOnly = false,
                destructive = false
            ),
            toolSpec(
                name = "list_installed_apps",
                description = "List real launchable Android apps installed on the user's phone (display name and package name) so you can open the exact app needed for a task.",
                properties = mapOf(
                    "filter" to mapOf("type" to "string", "description" to "Optional substring to filter app names or packages.")
                ),
                required = emptyList(),
                readOnly = true,
                destructive = false
            ),
            toolSpec(
                name = "open_app",
                description = "Launch an installed Android app by package name or common app name (e.g., 'Chrome', 'GitHub', 'Drive', 'Termux', 'Settings'). Respects selected-app scope when pinned.",
                properties = mapOf(
                    "app" to mapOf("type" to "string", "description" to "App display name or Android package name.")
                ),
                required = listOf("app"),
                readOnly = false,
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
                name = "get_device_status",
                description = "Check ORION Android automation readiness: Accessibility service status, live Vision capture status, foreground app, and safety locks.",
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
