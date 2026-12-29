package com.example.orion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.orion.update.InAppUpdateStatus
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tailored Connector Setup Sheet for ChatGPT Custom MCP, Claude Remote MCP, and Gemini MCP.
 * Zero AI API keys required — uses only ORION's encrypted pairing Bearer token.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiConnectorSetupBottomSheet(
    target: AiConnectorTarget,
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val pairingToken by viewModel.mcpPairingToken.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()

    val providerKey = when (target) {
        AiConnectorTarget.CHATGPT -> "OPENAI"
        AiConnectorTarget.CLAUDE -> "ANTHROPIC"
        AiConnectorTarget.GEMINI -> "GEMINI"
    }
    val hasLiveSession = mcpState.oauthActiveClients.any {
        it.clientName.contains(target.displayName, ignoreCase = true)
    } || mcpState.connectedClients.any {
        it.clientName.contains(target.displayName, ignoreCase = true) ||
            it.clientName.contains(providerKey, ignoreCase = true)
    }

    val configSnippet = remember(target, mcpState.effectiveConnectorUrl, pairingToken) {
        viewModel.buildConnectorConfigJson(target)
    }
    val cliSnippet = remember(target, mcpState.effectiveConnectorUrl, pairingToken) {
        viewModel.buildConnectorCliCommand(target)
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        viewModel.showToast("Copied $label.")
    }

    val isDarkSheet = com.example.ui.theme.LocalOrionIsDark.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = com.example.ui.theme.LocalOrionNeoColors.current.surface,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Connect ${target.displayName}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (hasLiveSession) OrionStatusVerified.copy(alpha = 0.14f) else OrionPrimaryCyan.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, if (hasLiveSession) OrionStatusVerified.copy(alpha = 0.45f) else OrionPrimaryCyan.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = when {
                            hasLiveSession -> "Live MCP"
                            mcpState.isRunning -> "Server Ready"
                            else -> "Setup"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasLiveSession) OrionStatusVerified else OrionPrimaryCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionStatusVerified.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Direct MCP Bridge (zero API key & zero in-app chat): ORION serves MCP 2025-06-18 with OAuth 2.1 (PKCE S256) and Bearer auth so ${target.displayName} can run autonomous Android operations directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionStatusVerified,
                    modifier = Modifier.padding(12.dp)
                )
            }

            target.steps.forEachIndexed { idx, step ->
                Text(
                    text = "${idx + 1}. $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // ORION Server Endpoints & OAuth 2.1 Discovery Card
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
                        text = "ORION Website & MCP Endpoints",
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionPrimaryCyan
                    )
                    Text(
                        text = "MCP: ${mcpState.effectiveConnectorUrl}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.example.ui.theme.JetBrainsMonoFontFamily),
                        color = OrionStatusVerified
                    )
                    Text(
                        text = "Website: ${mcpState.effectiveWebsiteUrl}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.example.ui.theme.JetBrainsMonoFontFamily),
                        color = OrionPrimaryCyan
                    )
                    Text(
                        text = "OAuth PRM: ${mcpState.oauthProtectedResourceUrl}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.example.ui.theme.JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Token: ${pairingToken.take(12)}••••••${pairingToken.takeLast(4)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.example.ui.theme.JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { copyText("ORION MCP URL", mcpState.effectiveConnectorUrl) },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy URL", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { copyText("ORION Pairing Token", pairingToken) },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Token", style = MaterialTheme.typography.labelSmall, color = OrionPrimaryCyan, maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { copyText("OAuth 2.1 Discovery URL", mcpState.oauthProtectedResourceUrl) },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("connector_copy_oauth_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy OAuth Discovery URL", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (!mcpState.isRunning) viewModel.toggleMcpServer()
                                else viewModel.runLiveMcpSelfTest(usePublicUrlWhenLive = mcpState.isPublicBridgeLive)
                            },
                            enabled = !isRunningSelfTest,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(
                                text = when {
                                    isRunningSelfTest -> "Testing…"
                                    !mcpState.isRunning -> "Start MCP"
                                    else -> "Test Live MCP"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionStatusVerified,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.rotateMcpPairingToken() },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = OrionStatusWarning, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Rotate", style = MaterialTheme.typography.labelSmall, color = OrionStatusWarning, maxLines = 1)
                        }
                    }
                    if (!selfTestResult.isNullOrBlank()) {
                        Text(
                            text = selfTestResult.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan
                        )
                    }
                }
            }

            // Connector Config Snippet & CLI Command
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
                        text = "${target.displayName} MCP Configuration",
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionPrimaryCyan
                    )
                    Text(
                        text = configSnippet,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (target != AiConnectorTarget.CHATGPT) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        Text(
                            text = "One-line CLI Setup",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrionPrimaryCyan
                        )
                        Text(
                            text = cliSnippet,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { copyText("${target.displayName} MCP Config", configSnippet) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy Config", maxLines = 1)
                }
                if (target != AiConnectorTarget.CHATGPT) {
                    OutlinedButton(
                        onClick = { copyText("${target.displayName} CLI Command", cliSnippet) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Copy CLI", color = OrionPrimaryCyan, maxLines = 1)
                    }
                }
                Button(
                    onClick = {
                        onDismiss()
                        viewModel.openOfficialAiConnector(target)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Open", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * Searchable Installed App Picker for Specific-App Autonomous Work Scope.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstalledAppPickerBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(installedApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) installedApps else installedApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    val isDarkPicker = com.example.ui.theme.LocalOrionIsDark.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = com.example.ui.theme.LocalOrionNeoColors.current.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Select Work Scope App",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Pin autonomous AI work to one specific app, or keep Entire Screen for cross-app tasks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = {
                    viewModel.setWorkScopeEntireScreen()
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    if (!mcpState.isAppScoped) OrionPrimaryCyan else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Use Entire Screen (Any Work)")
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search installed apps (Chrome, GitHub, Drive…)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OrionPrimaryCyan,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("installed_app_search_input")
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val isSelected = mcpState.isAppScoped && mcpState.targetAppPackage == app.packageName
                    Surface(
                        onClick = {
                            viewModel.setWorkScopeSelectedApp(app, launchNow = false)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) OrionElectricBlue.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, if (isSelected) OrionPrimaryCyan else MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Apps,
                                contentDescription = null,
                                tint = if (isSelected) OrionPrimaryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSelected) {
                                Text(
                                    text = "Pinned",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionStatusVerified
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * MCP Server, HTTPS Tunnel, Encrypted Pairing Token & Vision Privacy Settings Sheet.
 * Contains ZERO AI API key prompts!
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun McpServerSettingsBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val inAppUpdate by viewModel.inAppUpdateState.collectAsStateWithLifecycle()

    var tunnelUrlDraft by remember(prefs.mcpPublicTunnelUrl) {
        mutableStateOf(prefs.mcpPublicTunnelUrl)
    }
    var bridgeSecretDraft by remember { mutableStateOf("") }
    var requireApproval by remember(prefs.mcpRequireApprovalForSensitive) {
        mutableStateOf(prefs.mcpRequireApprovalForSensitive)
    }
    var captureMode by remember(prefs.observationCaptureMode) {
        mutableStateOf(ObservationCaptureMode.fromCode(prefs.observationCaptureMode))
    }
    var retentionPolicy by remember(prefs.screenshotRetentionPolicy) {
        mutableStateOf(ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = com.example.ui.theme.LocalOrionNeoColors.current.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Hub, contentDescription = null, tint = OrionPrimaryCyan)
                Text(
                    text = "Public MCP Gateway",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = "External AI clients connect only through this public HTTPS MCP endpoint. Orion keeps an encrypted outbound WSS bridge active automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = tunnelUrlDraft,
                onValueChange = { tunnelUrlDraft = it },
                label = { Text("Public HTTPS MCP Gateway URL") },
                placeholder = { Text("https://orion-gateway.yourname.workers.dev") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OrionPrimaryCyan,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mcp_tunnel_url_input")
            )

            OutlinedTextField(
                value = bridgeSecretDraft,
                onValueChange = { bridgeSecretDraft = it },
                label = { Text("Gateway Bridge Secret (optional)") },
                placeholder = { Text("Leave blank to keep existing secret") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OrionPrimaryCyan,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mcp_bridge_secret_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ask Before Sensitive Actions",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Keep OFF for full autonomous execution with instant Floating STOP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = requireApproval,
                    onCheckedChange = { requireApproval = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = OrionPrimaryCyan),
                    modifier = Modifier.testTag("mcp_confirm_sensitive_switch")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Text(
                text = "Screen Vision Capture Cadence",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ObservationCaptureMode.entries.forEach { mode ->
                    FilterChip(
                        selected = captureMode == mode,
                        onClick = { captureMode = mode },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            Text(
                text = "Temporary Screenshot Retention",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScreenshotRetentionPolicy.entries.forEach { policy ->
                    FilterChip(
                        selected = retentionPolicy == policy,
                        onClick = { retentionPolicy = policy },
                        label = { Text(policy.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            Button(
                onClick = {
                    val trimmedUrl = tunnelUrlDraft.trim()
                    if (trimmedUrl.isNotEmpty()) {
                        val err = viewModel.connectPublicWebsiteAndMcp(
                            gatewayUrlInput = trimmedUrl,
                            bridgeSecretInput = bridgeSecretDraft.takeIf { it.isNotBlank() }
                        )
                        if (err != null) return@Button
                    }
                    viewModel.saveMcpServerSettings(
                        portInput = prefs.mcpServerPort.toString(),
                        publicTunnelUrl = trimmedUrl,
                        requireApprovalForSensitive = requireApproval,
                        observationMode = captureMode,
                        retentionPolicy = retentionPolicy
                    )
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_mcp_settings_button")
            ) {
                Text("Save & Connect Public MCP")
            }

            OutlinedButton(
                onClick = { viewModel.rotateMcpPairingToken() },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusWarning),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rotate_mcp_token_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rotate Encrypted Device Pairing Token")
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            // Google Play Immediate In-App Updates Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_in_app_update_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = "Google Play In-App Updates",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "App Version & In-App Updates",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "v${inAppUpdate.installedVersionName} (${inAppUpdate.installedVersionCode})",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan
                        )
                    }

                    Text(
                        text = inAppUpdate.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (inAppUpdate.status) {
                            InAppUpdateStatus.UP_TO_DATE -> OrionStatusVerified
                            InAppUpdateStatus.UPDATE_AVAILABLE,
                            InAppUpdateStatus.USER_DEFERRED,
                            InAppUpdateStatus.UPDATE_IN_PROGRESS -> OrionPrimaryCyan
                            InAppUpdateStatus.ERROR -> OrionStatusError
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.checkForAppUpdates() },
                            enabled = inAppUpdate.status != InAppUpdateStatus.CHECKING,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("check_app_updates_button")
                        ) {
                            if (inAppUpdate.status == InAppUpdateStatus.CHECKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = OrionPrimaryCyan
                                )
                            } else {
                                Text("Check for Updates", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (inAppUpdate.canStartImmediateUpdate) {
                            Button(
                                onClick = { viewModel.launchImmediateAppUpdateNow() },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_install_update_now_button")
                            ) {
                                Text("Update Now", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OperationalAuditBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.activityFilter.collectAsStateWithLifecycle()

    val filteredLogs = remember(auditLogs, selectedFilter) {
        when (selectedFilter) {
            "VERIFIED" -> auditLogs.filter { it.eventType.contains("VERIF") }
            "BLOCKED" -> auditLogs.filter { it.eventType.contains("BLOCK") || it.eventType.contains("UNSUPPORTED") }
            "ERROR" -> auditLogs.filter { it.eventType.contains("ERROR") || it.eventType.contains("FAIL") || it.eventType.contains("STOP") }
            else -> auditLogs
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val isDarkAudit = com.example.ui.theme.LocalOrionIsDark.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = com.example.ui.theme.LocalOrionNeoColors.current.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "MCP Tool Execution Audit",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionStatusVerified.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = OrionStatusVerified,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Zero Local Chat History — stores only operational MCP tool calls & verification results.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL", "VERIFIED", "BLOCKED", "ERROR").forEach { chip ->
                    FilterChip(
                        selected = selectedFilter == chip,
                        onClick = { viewModel.setActivityFilter(chip) },
                        label = { Text(chip) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            if (filteredLogs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No MCP tool calls logged yet. Start the MCP Server and connect ChatGPT, Claude, or Gemini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredLogs.take(40), key = { it.id }) { entry ->
                        val badgeColor = when {
                            entry.eventType.contains("BLOCK") || entry.eventType.contains("ERROR") -> OrionStatusError
                            else -> OrionStatusVerified
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${entry.componentName} • ${entry.eventType}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = badgeColor
                                    )
                                    Text(
                                        text = timeFmt.format(Date(entry.timestamp)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
