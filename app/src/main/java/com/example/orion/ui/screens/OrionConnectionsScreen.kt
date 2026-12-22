package com.example.orion.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.OrionPublicRelayBridge
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionAssistantBadge
import com.example.ui.components.OrionGlassPanel
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning

@Composable
fun OrionConnectionsScreen(
    viewModel: OrionAgentViewModel,
    onBack: () -> Unit,
    onOpenConnectorSheet: (AiConnectorTarget) -> Unit,
    onOpenInspectorSheet: () -> Unit,
    onOpenMcpSettingsSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val configuredProviders by viewModel.configuredProviders.collectAsStateWithLifecycle()
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val hasBridgeSecret by viewModel.hasPublicBridgeSecret.collectAsStateWithLifecycle()

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var settingsAccEnabled by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }
    var showUrlEditor by remember { mutableStateOf(false) }
    var endpointDraft by remember(mcpState.activeCustomAddressInput) {
        mutableStateOf(mcpState.activeCustomAddressInput)
    }
    var bridgeSecretDraft by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
                settingsAccEnabled = OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startLiveMediaProjection(result.resultCode, data)
        }
    }

    fun copyToClipboard(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        viewModel.showToast("Copied $label.")
    }

    val colors = MaterialTheme.colorScheme
    val isAccessibilityReady = accSnap.isConnected || settingsAccEnabled
    val endpointError = remember(endpointDraft) { McpServerRuntimeState.validateAddressInput(endpointDraft) }
    val normalizedPublic = remember(endpointDraft) {
        OrionPublicRelayBridge.normalizePublicGatewayBaseUrl(endpointDraft)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("connections_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.onBackground
                    )
                }
                Text(
                    text = "Connections",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.onBackground
                )
            }

            // 1. Official AI Assistants
            Text(
                text = "Official AI Assistants",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurfaceVariant
            )

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 12.dp)
            ) {
                AiConnectorTarget.entries.forEachIndexed { idx, target ->
                    val providerKey = when (target) {
                        AiConnectorTarget.CHATGPT -> "OPENAI"
                        AiConnectorTarget.CLAUDE -> "ANTHROPIC"
                        AiConnectorTarget.GEMINI -> "GEMINI"
                    }
                    val matchingOAuth = mcpState.oauthActiveClients.any {
                        it.clientName.contains(target.displayName, ignoreCase = true)
                    }
                    val matchingSession = mcpState.connectedClients.firstOrNull {
                        it.clientName.contains(target.displayName, ignoreCase = true) ||
                            it.clientName.contains(providerKey, ignoreCase = true)
                    }
                    val isActuallyConnected = matchingOAuth || matchingSession != null
                    val statusLabel = when {
                        matchingSession != null -> "Connected • ${matchingSession.authMode} • ${matchingSession.requestCount} calls"
                        matchingOAuth -> "Connected • OAuth 2.1"
                        mcpState.isRunning -> "Not Connected • MCP Bridge Ready"
                        else -> "Not Connected • Tap Setup"
                    }
                    val statusColor = when {
                        isActuallyConnected -> OrionStatusVerified
                        mcpState.isRunning -> OrionPrimaryCyan
                        else -> colors.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .testTag("connections_assistant_${target.name.lowercase()}")
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrionAssistantBadge(name = target.displayName, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isActuallyConnected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "${target.displayName} connected",
                                tint = OrionStatusVerified,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { onOpenConnectorSheet(target) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.outline),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Setup", style = MaterialTheme.typography.labelSmall, color = OrionPrimaryCyan)
                        }
                    }
                    if (idx < AiConnectorTarget.entries.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.outline.copy(alpha = 0.25f))
                        )
                    }
                }
                if (mcpState.connectedClients.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.outline.copy(alpha = 0.25f))
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Active MCP Sessions (${mcpState.connectedClients.size})",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = OrionPrimaryCyan
                        )
                        mcpState.connectedClients.take(4).forEach { sess ->
                            Text(
                                text = "• ${sess.clientName} (${sess.authMode} • ${sess.protocolVersion} • ${sess.requestCount} req)",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 2. MCP Server & Public Bridge Endpoints
            Text(
                text = "MCP Server",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurfaceVariant
            )

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = mcpState.isRunning || mcpState.isPublicBridgeLive,
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(OrionElectricBlue.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MCP Bridge",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = when {
                                    mcpState.isPublicBridgeLive -> "Running • Public HTTPS Live"
                                    mcpState.isRunning -> "Running • Port ${mcpState.port}"
                                    else -> "Stopped"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mcpState.isRunning || mcpState.isPublicBridgeLive) OrionStatusVerified else OrionStatusWarning
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenMcpSettingsSheet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("connections_open_mcp_settings")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = "MCP Server settings",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Website: ${mcpState.effectiveWebsiteUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionPrimaryCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "MCP: ${mcpState.effectiveConnectorUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionStatusVerified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.toggleMcpServer() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (mcpState.isRunning) OrionStatusError else OrionElectricBlue
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("connections_toggle_mcp_button")
                    ) {
                        Text(if (mcpState.isRunning) "Stop Server" else "Start Server", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showUrlEditor = !showUrlEditor },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("connections_edit_public_url_button")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Public URL", maxLines = 1)
                    }
                }

                AnimatedVisibility(visible = showUrlEditor) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = endpointDraft,
                            onValueChange = { endpointDraft = it },
                            label = { Text("Public HTTPS Gateway URL") },
                            placeholder = { Text("https://orion-mcp.yourname.workers.dev") },
                            isError = endpointError != null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = bridgeSecretDraft,
                            onValueChange = { bridgeSecretDraft = it },
                            label = {
                                Text(
                                    if (hasBridgeSecret) "Bridge Secret (Saved in Keystore)"
                                    else "ORION Bridge Secret"
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    endpointDraft = ""
                                    bridgeSecretDraft = ""
                                    viewModel.resetMcpLinkToLocalIp()
                                    showUrlEditor = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) { Text("Local Only") }
                            Button(
                                onClick = {
                                    val err = if (normalizedPublic != null) {
                                        viewModel.connectPublicWebsiteAndMcp(
                                            endpointDraft,
                                            bridgeSecretDraft.ifBlank { null }
                                        )
                                    } else {
                                        viewModel.updateMcpAddressAndLink(endpointDraft)
                                    }
                                    if (err == null) {
                                        bridgeSecretDraft = ""
                                        showUrlEditor = false
                                    }
                                },
                                enabled = endpointError == null,
                                colors = ButtonDefaults.buttonColors(containerColor = OrionElectricBlue),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(48.dp)
                            ) { Text("Connect") }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.openLiveWebsiteInBrowser() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Website", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { copyToClipboard("MCP URL", mcpState.effectiveConnectorUrl) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy URL", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onOpenInspectorSheet,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Inspect", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 3. Device Access Permissions
            Text(
                text = "Device Access",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurfaceVariant
            )

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                DeviceAccessRow(
                    icon = Icons.Rounded.Layers,
                    iconTint = OrionStatusVerified,
                    title = "Overlay Permission",
                    subtitle = if (hasOverlayPermission) "Granted" else "Tap to grant",
                    granted = hasOverlayPermission,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    testTag = "connections_overlay_row"
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.outline.copy(alpha = 0.25f)))
                DeviceAccessRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    iconTint = OrionPrimaryCyan,
                    title = "Accessibility Service",
                    subtitle = if (isAccessibilityReady) "Enabled" else "Tap to enable",
                    granted = isAccessibilityReady,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    testTag = "connections_accessibility_row"
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.outline.copy(alpha = 0.25f)))
                DeviceAccessRow(
                    icon = Icons.Rounded.ScreenShare,
                    iconTint = OrionElectricBlue,
                    title = "Screen Capture",
                    subtitle = if (visionState.isLiveMediaProjectionActive) "Allowed" else "Tap to allow",
                    granted = visionState.isLiveMediaProjectionActive,
                    onClick = {
                        if (visionState.isLiveMediaProjectionActive) {
                            viewModel.stopLiveMediaProjection()
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    testTag = "connections_screen_capture_row"
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DeviceAccessRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) OrionStatusVerified else OrionStatusWarning
            )
        }
        if (granted) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "$title granted",
                tint = OrionStatusVerified,
                modifier = Modifier.size(22.dp)
            )
        }
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, if (granted) colors.outline else OrionPrimaryCyan),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.height(48.dp)
        ) {
            Text(
                text = if (granted) "Manage" else "Grant",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) colors.onSurfaceVariant else OrionPrimaryCyan
            )
        }
    }
}
