package com.example.orion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.mcp.McpWireLogEntry
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

private data class InspectorPreset(
    val label: String,
    val isRawRpc: Boolean,
    val targetName: String,
    val defaultJson: String
)

private val INSPECTOR_PRESETS = listOf(
    InspectorPreset("search", false, "search", """{"query":"chrome"}"""),
    InspectorPreset("fetch", false, "fetch", """{"id":"orion://device/status"}"""),
    InspectorPreset("get_device_status", false, "get_device_status", """{}"""),
    InspectorPreset("get_device_controls", false, "get_device_controls", """{}"""),
    InspectorPreset("set_volume", false, "set_volume", """{"stream":"media","percent":50}"""),
    InspectorPreset("set_ringer_mode", false, "set_ringer_mode", """{"mode":"vibrate"}"""),
    InspectorPreset("open_system_settings", false, "open_system_settings", """{"category":"wifi"}"""),
    InspectorPreset("set_alarm", false, "set_alarm", """{"hour":7,"minutes":30,"message":"Morning check"}"""),
    InspectorPreset("set_timer", false, "set_timer", """{"seconds":60,"message":"Focus"}"""),
    InspectorPreset("open_camera", false, "open_camera", """{"mode":"photo"}"""),
    InspectorPreset("open_dialer", false, "open_dialer", """{"phone_number":"+15550100"}"""),
    InspectorPreset("compose_sms", false, "compose_sms", """{"phone_number":"+15550100","message":"On my way"}"""),
    InspectorPreset("compose_email", false, "compose_email", """{"to":"example@domain.com","subject":"Status","body":"Hello from Orion Bridge"}"""),
    InspectorPreset("create_calendar_event", false, "create_calendar_event", """{"title":"Project Sync","description":"Draft event"}"""),
    InspectorPreset("open_maps", false, "open_maps", """{"query":"coffee shop"}"""),
    InspectorPreset("set_clipboard", false, "set_clipboard", """{"text":"Orion MCP test"}"""),
    InspectorPreset("get_clipboard", false, "get_clipboard", """{}"""),
    InspectorPreset("share_content", false, "share_content", """{"text":"Shared via Orion Bridge","title":"Share"}"""),
    InspectorPreset("observe_screen", false, "observe_screen", """{"include_screenshot":false}"""),
    InspectorPreset("get_accessibility_tree", false, "get_accessibility_tree", """{"interactive_only":true,"max_nodes":25}"""),
    InspectorPreset("get_installed_apps", false, "get_installed_apps", """{"filter":""}"""),
    InspectorPreset("get_workflow_status", false, "get_workflow_status", """{}"""),
    InspectorPreset("execute_autonomous_workflow_plan", false, "execute_autonomous_workflow_plan", """{"workflow_name":"Inspect & Verify","goal":"Inspect local Android state","steps":[{"tool":"get_device_status","arguments":{}},{"tool":"observe_screen","arguments":{"include_screenshot":false}}]}"""),
    InspectorPreset("get_peer_ai_mcp_status", false, "get_peer_ai_mcp_status", """{}"""),
    InspectorPreset("prompts/list", true, "prompts/list", """{}"""),
    InspectorPreset("resources/list", true, "resources/list", """{}""")
)

/**
 * Interactive Live MCP Inspector & Wire Console for ORION's ChatGPT-compatible MCP Server.
 * Sends genuine live HTTP/JSON-RPC requests to ORION's running on-device endpoints and
 * displays real-time OAuth 2.1 + Bearer wire telemetry with secrets automatically redacted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrionMcpInspectorBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val conformanceChecks by viewModel.conformanceChecks.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val inspectorResult by viewModel.inspectorResult.collectAsStateWithLifecycle()
    val isRunningInspectorCall by viewModel.isRunningInspectorCall.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val peerAiState by viewModel.peerAiMcpState.collectAsStateWithLifecycle()
    val isConnectingPeerAi by viewModel.isConnectingPeerAiMcp.collectAsStateWithLifecycle()
    val peerAiCallResult by viewModel.peerAiCallResult.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedPreset by remember { mutableStateOf(INSPECTOR_PRESETS.first()) }
    var argsJson by remember { mutableStateOf(INSPECTOR_PRESETS.first().defaultJson) }
    var peerServerNameInput by remember(prefs.peerAiMcpServerName) { mutableStateOf(prefs.peerAiMcpServerName) }
    var peerServerUrlInput by remember(prefs.peerAiMcpServerUrl) { mutableStateOf(prefs.peerAiMcpServerUrl) }
    var peerBearerTokenInput by remember { mutableStateOf("") }
    var peerToolNameInput by remember { mutableStateOf("") }
    var peerToolArgsInput by remember { mutableStateOf("{}") }

    fun copyText(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        viewModel.showToast("Copied $label.")
    }

    val isDarkInspector = com.example.ui.theme.LocalOrionIsDark.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = if (isDarkInspector) Color(0xF212141A) else Color(0xF8FFFFFF),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Live MCP Inspector",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "MCP 2025-06-18 • OAuth 2.1 + Bearer • Port ${mcpState.port}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (mcpState.isRunning) OrionStatusVerified.copy(alpha = 0.16f) else OrionStatusWarning.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, if (mcpState.isRunning) OrionStatusVerified.copy(alpha = 0.5f) else OrionStatusWarning.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (mcpState.isRunning) "LIVE" else "STOPPED",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mcpState.isRunning) OrionStatusVerified else OrionStatusWarning,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // ORION Server Endpoints Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "ORION Website & Server Endpoints",
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionPrimaryCyan
                    )
                    EndpointCopyRow("Website Portal", mcpState.effectiveWebsiteUrl) {
                        copyText("ORION Website URL", mcpState.effectiveWebsiteUrl)
                    }
                    EndpointCopyRow("MCP Endpoint", mcpState.effectiveConnectorUrl) {
                        copyText("ORION MCP URL", mcpState.effectiveConnectorUrl)
                    }
                    EndpointCopyRow("OAuth 2.1 PRM", mcpState.oauthProtectedResourceUrl) {
                        copyText("OAuth PRM URL", mcpState.oauthProtectedResourceUrl)
                    }
                    EndpointCopyRow("OAuth Auth Server", mcpState.oauthAuthorizationServerUrl) {
                        copyText("OAuth AS URL", mcpState.oauthAuthorizationServerUrl)
                    }
                    OutlinedButton(
                        onClick = { viewModel.openLiveWebsiteInBrowser() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_open_website_button")
                    ) {
                        Text("Open Live Website Portal in Browser", color = OrionPrimaryCyan, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Inspector Mode Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    0 to "Conformance",
                    1 to "Tool Runner",
                    2 to "Wire (${mcpState.recentWireLogs.size})",
                    3 to "Peer AI"
                ).forEach { (idx, label) ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier.testTag("inspector_tab_$idx")
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    Button(
                        onClick = { viewModel.runLiveMcpSelfTest(usePublicUrlWhenLive = mcpState.isPublicBridgeLive) },
                        enabled = !isRunningSelfTest,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_run_conformance_button")
                    ) {
                        if (isRunningSelfTest) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Running Website + ChatGPT MCP Check…")
                        } else {
                            Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (mcpState.isPublicBridgeLive) "Verify Public Website + OAuth 2.1 + MCP"
                                else "Run Full Website + ChatGPT MCP Check"
                            )
                        }
                    }

                    if (conformanceChecks.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Tap above while ORION MCP Server is running to verify RFC 9728, RFC 8414, PKCE S256, MCP 2025-06-18 initialize, search/fetch, all ${com.example.orion.mcp.OrionMcpProtocolEngine.buildToolDefinitions().size} Android tools, and prompts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            conformanceChecks.forEach { check ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (check.passed) OrionStatusVerified.copy(alpha = 0.4f) else OrionStatusError.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (check.passed) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                            contentDescription = if (check.passed) "Passed" else "Failed",
                                            tint = if (check.passed) OrionStatusVerified else OrionStatusError,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = check.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = check.detail,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "HTTP ${check.httpStatus} • ${check.latencyMs}ms",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (check.passed) OrionStatusVerified else OrionStatusError
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active OAuth 2.1 Sessions
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Security,
                                        contentDescription = null,
                                        tint = OrionPrimaryCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Active OAuth 2.1 Sessions (${mcpState.oauthActiveTokensCount})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                OutlinedButton(
                                    onClick = { viewModel.revokeAllMcpOAuthSessions() },
                                    enabled = mcpState.oauthActiveTokensCount > 0,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, OrionStatusError.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("inspector_revoke_oauth_button")
                                ) {
                                    Text("Revoke All", style = MaterialTheme.typography.labelSmall, color = OrionStatusError)
                                }
                            }
                            if (mcpState.oauthActiveClients.isEmpty()) {
                                Text(
                                    text = "No active OAuth 2.1 access tokens yet. When ChatGPT completes PKCE authorization, active sessions appear here.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionTextMuted
                                )
                            } else {
                                mcpState.oauthActiveClients.forEach { client ->
                                    Text(
                                        text = "• ${client.clientName} (${client.scope})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OrionStatusVerified
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        INSPECTOR_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = {
                                    selectedPreset = preset
                                    argsJson = preset.defaultJson
                                },
                                label = { Text(preset.label, fontFamily = FontFamily.Monospace) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OrionElectricBlue.copy(alpha = 0.28f),
                                    selectedLabelColor = OrionPrimaryCyan,
                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = argsJson,
                        onValueChange = { argsJson = it },
                        label = {
                            Text(if (selectedPreset.isRawRpc) "JSON-RPC params" else "Tool arguments (JSON)")
                        },
                        minLines = 2,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrionPrimaryCyan,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_args_input")
                    )

                    Button(
                        onClick = {
                            if (selectedPreset.isRawRpc) {
                                viewModel.executeLiveInspectorRpc(selectedPreset.targetName, argsJson)
                            } else {
                                viewModel.executeLiveInspectorTool(selectedPreset.targetName, argsJson)
                            }
                        },
                        enabled = !isRunningInspectorCall,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_send_call_button")
                    ) {
                        if (isRunningInspectorCall) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sending to 127.0.0.1:${mcpState.port}/mcp…")
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Live ${selectedPreset.label} Request")
                        }
                    }

                    inspectorResult?.let { res ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (res.ok) OrionStatusVerified.copy(alpha = 0.45f) else OrionStatusError.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (res.ok) {
                                            "HTTP ${res.httpStatus} • ${res.latencyMs}ms • v${res.protocolVersion.ifBlank { "2025-06-18" }}"
                                        } else {
                                            res.errorDetail ?: "HTTP ${res.httpStatus} Error"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (res.ok) OrionStatusVerified else OrionStatusError
                                    )
                                    if (res.responseJson.isNotBlank()) {
                                        IconButton(
                                            onClick = { copyText("MCP Response JSON", res.responseJson) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy response JSON",
                                                tint = OrionPrimaryCyan,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                                if (res.responseJson.isNotBlank()) {
                                    Text(
                                        text = res.responseJson.take(1800),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .verticalScroll(rememberScrollState())
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live HTTP / MCP Wire Log (Redacted)",
                            style = MaterialTheme.typography.labelLarge,
                            color = OrionPrimaryCyan
                        )
                        OutlinedButton(
                            onClick = { viewModel.clearMcpWireLogs() },
                            enabled = mcpState.recentWireLogs.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (mcpState.recentWireLogs.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No wire traffic recorded yet. Run a conformance check or connect ChatGPT to watch live HTTP requests here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            mcpState.recentWireLogs.take(20).forEach { entry ->
                                WireLogEntryCard(entry)
                            }
                        }
                    }
                }

                3 -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Peer AI MCP Server Bridge",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OrionPrimaryCyan
                                )
                                Text(
                                    text = peerAiState.status.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (peerAiState.status) {
                                        com.example.orion.mcp.PeerAiMcpStatus.CONNECTED -> OrionStatusVerified
                                        com.example.orion.mcp.PeerAiMcpStatus.ERROR -> OrionStatusError
                                        else -> OrionStatusWarning
                                    }
                                )
                            }
                            Text(
                                text = peerAiState.lastMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = peerServerNameInput,
                                onValueChange = { peerServerNameInput = it },
                                label = { Text("Peer AI Server Name") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("peer_ai_name_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionPrimaryCyan,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            OutlinedTextField(
                                value = peerServerUrlInput,
                                onValueChange = { peerServerUrlInput = it },
                                label = { Text("Peer AI MCP Server URL") },
                                placeholder = { Text("https://ai-orchestrator.example.com/mcp") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("peer_ai_url_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionPrimaryCyan,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            OutlinedTextField(
                                value = peerBearerTokenInput,
                                onValueChange = { peerBearerTokenInput = it },
                                label = { Text("Peer Bearer Token (Optional, Keystore Encrypted)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("peer_ai_token_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionPrimaryCyan,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.connectPeerAiMcpServer(
                                            serverName = peerServerNameInput,
                                            serverUrl = peerServerUrlInput,
                                            bearerTokenInput = peerBearerTokenInput.takeIf { it.isNotBlank() }
                                        )
                                    },
                                    enabled = !isConnectingPeerAi,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("peer_ai_connect_button")
                                ) {
                                    if (isConnectingPeerAi) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text("Connect & Discover")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.disconnectPeerAiMcpServer() },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.testTag("peer_ai_disconnect_button")
                                ) {
                                    Text("Reset", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            if (peerAiState.discoveredTools.isNotEmpty()) {
                                Text(
                                    text = "Discovered AI Server Tools (${peerAiState.discoveredTools.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OrionStatusVerified
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    peerAiState.discoveredTools.forEach { tool ->
                                        FilterChip(
                                            selected = peerToolNameInput == tool.name,
                                            onClick = { peerToolNameInput = tool.name },
                                            label = { Text(tool.name, maxLines = 1) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = peerToolArgsInput,
                                    onValueChange = { peerToolArgsInput = it },
                                    label = { Text("Remote AI Tool Arguments (JSON)") },
                                    minLines = 2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("peer_ai_tool_args_input"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = OrionPrimaryCyan,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                    )
                                )
                                Button(
                                    onClick = {
                                        val chosen = peerToolNameInput.ifBlank {
                                            peerAiState.discoveredTools.first().name
                                        }
                                        viewModel.invokePeerAiMcpTool(chosen, peerToolArgsInput)
                                    },
                                    enabled = !isConnectingPeerAi,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("peer_ai_invoke_button")
                                ) {
                                    Text("Invoke Peer AI Tool")
                                }
                            }

                            peerAiCallResult?.let { outcome ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = OrionSecondaryBackground,
                                    border = BorderStroke(
                                        1.dp,
                                        if (outcome.ok) OrionStatusVerified.copy(alpha = 0.5f) else OrionStatusError.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${outcome.toolName} (${outcome.latencyMs}ms)\n${outcome.responseText.ifBlank { outcome.error.orEmpty() }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (outcome.ok) MaterialTheme.colorScheme.onSurface else OrionStatusError,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun EndpointCopyRow(
    label: String,
    url: String,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = OrionTextMuted)
            Text(
                text = url,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = OrionStatusVerified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = OrionPrimaryCyan,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun WireLogEntryCard(entry: McpWireLogEntry) {
    val statusColor = when {
        entry.statusCode in 200..299 -> OrionStatusVerified
        entry.statusCode in 300..399 -> OrionPrimaryCyan
        entry.statusCode == 429 -> OrionStatusWarning
        else -> OrionStatusError
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.httpMethod} ${entry.path}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${entry.statusCode} • ${entry.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = statusColor
                )
            }
            Text(
                text = "${entry.authMode} • ${entry.clientName} • ${entry.summary}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
