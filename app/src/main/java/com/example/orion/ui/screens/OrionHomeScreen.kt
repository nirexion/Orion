package com.example.orion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionAssistantBadge
import com.example.ui.components.OrionEmblemIcon
import com.example.ui.components.OrionEnergyOrb
import com.example.ui.components.OrionGlassDivider
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionIconGlassTile
import com.example.ui.components.OrionLiquidButton
import com.example.ui.components.OrionLiquidSecondaryButton
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning

@Composable
fun OrionHomeScreen(
    viewModel: OrionAgentViewModel,
    onOpenConnections: () -> Unit,
    onOpenConnectorSheet: (AiConnectorTarget) -> Unit,
    onOpenAgent: () -> Unit,
    onOpenVision: () -> Unit,
    onOpenAppPickerSheet: () -> Unit,
    onOpenInspectorSheet: () -> Unit,
    onOpenAuditSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = LocalOrionIsDark.current
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val inAppUpdate by viewModel.inAppUpdateState.collectAsStateWithLifecycle()
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var showScopeDrawer by remember { mutableStateOf(false) }

    val toolCount = remember { OrionMcpProtocolEngine.buildToolDefinitions().size }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun copyEndpointUrl() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Orion MCP Endpoint", mcpState.effectiveConnectorUrl))
        viewModel.showToast("Endpoint URL copied.")
    }

    fun openOverlaySettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openAccessibilitySettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val colors = MaterialTheme.colorScheme
    val connectedClientCount = mcpState.connectedClients.size +
        mcpState.oauthActiveClients.count { oauth ->
            mcpState.connectedClients.none { it.clientName.equals(oauth.clientName, ignoreCase = true) }
        }
    val hasActiveAiClient = connectedClientCount > 0
    val isServerListening = mcpState.isRunning || mcpState.isPublicBridgeLive

    val statusText = when {
        mcpState.emergencyStopped -> "Stopped"
        mcpState.isPaused -> "Paused"
        hasActiveAiClient -> "$connectedClientCount live"
        mcpState.isPublicBridgeLive -> "Live"
        mcpState.isRunning -> "Listening"
        else -> "Offline"
    }
    val statusColor = when {
        mcpState.emergencyStopped -> OrionStatusError
        mcpState.isPaused -> OrionStatusWarning
        hasActiveAiClient || isServerListening -> OrionStatusVerified
        else -> colors.onSurfaceVariant
    }

    val subtleBorder = if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.08f)
    val hairlineDivider = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // 1. Minimal editorial header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenConnections)
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .testTag("home_header_status_button")
                ) {
                    OrionEmblemIcon(
                        size = 34.dp,
                        glowColor = when {
                            mcpState.emergencyStopped -> OrionStatusError
                            mcpState.isPaused -> OrionStatusWarning
                            hasActiveAiClient || isServerListening -> OrionStatusVerified
                            else -> Color(0xFF9AA2B1)
                        }
                    )
                    Text(
                        text = "Orion",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = colors.onBackground
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrionStatusBadge(text = statusText, color = statusColor)
                    IconButton(
                        onClick = onOpenConnections,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("home_open_connections_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isDark) Color.White.copy(alpha = 0.07f)
                                    else Color.Black.copy(alpha = 0.05f)
                                )
                                .border(0.75.dp, subtleBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = "Connections",
                                tint = colors.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Optional Play Update banner
            AnimatedVisibility(visible = inAppUpdate.showHomeRecoveryBanner) {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrionIconGlassTile(icon = Icons.Rounded.SystemUpdate, size = 36.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update available",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface
                            )
                            Text(
                                text = inAppUpdate.statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OrionLiquidButton(
                            onClick = { viewModel.launchImmediateAppUpdateNow() },
                            cornerRadius = 12.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("home_update_now_button")
                        ) {
                            Text("Update", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // 2. Machined Power Dial stage
            Spacer(modifier = Modifier.height(18.dp))
            OrionEnergyOrb(
                state = orbState,
                size = 116.dp,
                onClick = { viewModel.toggleMcpServer() },
                modifier = Modifier.testTag("home_hero_orb")
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = when {
                    mcpState.emergencyStopped -> "Bridge stopped"
                    mcpState.isPaused -> "Bridge paused"
                    hasActiveAiClient -> "Bridge is active"
                    isServerListening -> "Ready to connect"
                    else -> "Bridge is offline"
                },
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp
                ),
                color = colors.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when {
                    hasActiveAiClient -> "$connectedClientCount assistant${if (connectedClientCount == 1) "" else "s"} connected"
                    isServerListening -> "Point ChatGPT, Claude, or Gemini to this address"
                    else -> "Tap the dial or Start Bridge to listen on this device"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(22.dp))

            // 3. Smoked-glass control deck
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = isServerListening || hasActiveAiClient,
                accentColor = if (hasActiveAiClient) OrionStatusVerified else Color(0xFFE4E7EE),
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                // Monospace endpoint row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isDark) Color.Black.copy(alpha = 0.28f)
                            else Color.Black.copy(alpha = 0.04f)
                        )
                        .border(0.75.dp, subtleBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = ::copyEndpointUrl)
                        .padding(horizontal = 14.dp)
                        .testTag("home_copy_endpoint_chip"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    mcpState.emergencyStopped -> OrionStatusError
                                    mcpState.isPaused -> OrionStatusWarning
                                    isServerListening -> OrionStatusVerified
                                    else -> colors.onSurfaceVariant.copy(alpha = 0.55f)
                                }
                            )
                    )
                    Text(
                        text = mcpState.effectiveConnectorUrl,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy endpoint URL",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Hairline 3-column stat strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CleanMetricCell(value = "$toolCount", label = "Tools", modifier = Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.75.dp).height(26.dp).background(hairlineDivider))
                    CleanMetricCell(value = "$connectedClientCount", label = "Clients", modifier = Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.75.dp).height(26.dp).background(hairlineDivider))
                    CleanMetricCell(value = "${mcpState.totalToolCalls}", label = "Calls", modifier = Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Monochrome primary controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!mcpState.isRunning) {
                        OrionLiquidButton(
                            onClick = { viewModel.startMcpServer(dockFloatingOrb = true) },
                            cornerRadius = 16.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_start_mcp_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Start Bridge",
                                maxLines = 1,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    } else {
                        OrionLiquidSecondaryButton(
                            onClick = { viewModel.toggleMcpPauseResume() },
                            cornerRadius = 16.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_pause_mcp_button")
                        ) {
                            Icon(
                                imageVector = if (mcpState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (mcpState.isPaused) "Resume" else "Pause",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        OrionLiquidButton(
                            onClick = { viewModel.triggerMcpEmergencyStop() },
                            accentStart = Color(0xFFE11D48),
                            accentEnd = OrionStatusError,
                            cornerRadius = 16.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_emergency_stop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }

                    OrionLiquidSecondaryButton(
                        onClick = { showScopeDrawer = !showScopeDrawer },
                        accentColor = if (showScopeDrawer) colors.onBackground else colors.outline,
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_toggle_scope_controls")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = "Work scope",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = showScopeDrawer) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                    ) {
                        OrionGlassDivider()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Work scope",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OrionLiquidSecondaryButton(
                                onClick = { viewModel.setWorkScopeEntireScreen() },
                                cornerRadius = 12.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = null,
                                    tint = if (!mcpState.isAppScoped) colors.onSurface else colors.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Full device",
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (!mcpState.isAppScoped) colors.onSurface else colors.onSurfaceVariant
                                )
                            }
                            OrionLiquidSecondaryButton(
                                onClick = {
                                    viewModel.refreshInstalledAppsList()
                                    onOpenAppPickerSheet()
                                },
                                cornerRadius = 12.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = null,
                                    tint = if (mcpState.isAppScoped) colors.onSurface else colors.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (mcpState.isAppScoped) mcpState.targetAppLabel else "Pin app",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mcpState.isAppScoped) colors.onSurface else colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Pending approval alert banner
            AnimatedVisibility(visible = mcpState.pendingApproval != null) {
                val pending = mcpState.pendingApproval
                if (pending != null) {
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp),
                        isHighlighted = true,
                        accentColor = OrionStatusWarning,
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Approval needed · ${pending.clientName}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = OrionStatusWarning
                            )
                            Text(
                                text = "${pending.toolName}: ${pending.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OrionLiquidButton(
                                    onClick = { viewModel.resolvePendingApproval(true) },
                                    accentStart = Color(0xFF16A34A),
                                    accentEnd = OrionStatusVerified,
                                    cornerRadius = 14.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("home_approve_mcp_button")
                                ) { Text("Approve", style = MaterialTheme.typography.labelLarge) }
                                OrionLiquidSecondaryButton(
                                    onClick = { viewModel.resolvePendingApproval(false) },
                                    accentColor = OrionStatusError,
                                    cornerRadius = 14.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_deny_mcp_button")
                                ) { Text("Deny", color = OrionStatusError, style = MaterialTheme.typography.labelLarge) }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 4. Assistants grouped smoked-glass list
            SectionHeader("Assistants")
            Spacer(modifier = Modifier.height(8.dp))
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                AiConnectorTarget.entries.forEachIndexed { index, target ->
                    val providerKey = when (target) {
                        AiConnectorTarget.CHATGPT -> "OPENAI"
                        AiConnectorTarget.CLAUDE -> "ANTHROPIC"
                        AiConnectorTarget.GEMINI -> "GEMINI"
                    }
                    val isConnected = mcpState.oauthActiveClients.any {
                        it.clientName.contains(target.displayName, ignoreCase = true)
                    } || mcpState.connectedClients.any {
                        it.clientName.contains(target.displayName, ignoreCase = true) ||
                            it.clientName.contains(providerKey, ignoreCase = true)
                    }
                    val rowStatus = when {
                        isConnected -> "Connected"
                        mcpState.isRunning -> "Ready"
                        else -> "Setup"
                    }
                    val rowStatusColor = when {
                        isConnected -> OrionStatusVerified
                        else -> colors.onSurfaceVariant
                    }

                    if (index > 0) {
                        OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenConnectorSheet(target) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("home_connector_${target.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrionAssistantBadge(name = target.displayName, size = 36.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.onSurface
                            )
                            Text(
                                text = if (isConnected) "Authorized for tool calls" else "Configure MCP connector",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isConnected) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(OrionStatusVerified)
                                )
                            }
                            Text(
                                text = rowStatus,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isConnected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = rowStatusColor
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 5. Device Access grouped strip
            SectionHeader("Device access")
            Spacer(modifier = Modifier.height(8.dp))
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AccessSegment(
                        icon = Icons.Rounded.AccessibilityNew,
                        label = "Access",
                        isReady = accSnap.isConnected,
                        onClick = ::openAccessibilitySettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_readiness_accessibility")
                    )
                    Box(modifier = Modifier.width(0.75.dp).height(34.dp).background(hairlineDivider))
                    AccessSegment(
                        icon = Icons.Rounded.Layers,
                        label = "Overlay",
                        isReady = hasOverlayPermission,
                        onClick = ::openOverlaySettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_readiness_overlay")
                    )
                    Box(modifier = Modifier.width(0.75.dp).height(34.dp).background(hairlineDivider))
                    AccessSegment(
                        icon = Icons.Rounded.Visibility,
                        label = "Screen",
                        isReady = visionState.isLiveMediaProjectionActive,
                        onClick = onOpenVision,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_readiness_vision")
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 6. Controls & Tools grouped list
            SectionHeader("Controls")
            Spacer(modifier = Modifier.height(8.dp))
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                ControlListRow(
                    icon = Icons.Rounded.Security,
                    title = "Activity monitor",
                    subtitle = when {
                        mcpState.activeToolName != null -> "Running ${mcpState.activeToolName}"
                        mcpState.isRunning -> "Autonomy L${mcpState.autonomyLevel} · ${mcpState.scopeDisplayLabel}"
                        else -> "Autonomy L${mcpState.autonomyLevel} · $toolCount tools"
                    },
                    onClick = onOpenAgent,
                    modifier = Modifier.testTag("home_agent_active_banner")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ControlListRow(
                    icon = Icons.Rounded.Terminal,
                    title = "MCP inspector",
                    subtitle = "Browse schema and test tool calls",
                    onClick = onOpenInspectorSheet,
                    modifier = Modifier.testTag("home_open_inspector_button")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ControlListRow(
                    icon = Icons.Rounded.Description,
                    title = "Audit logs",
                    subtitle = "${mcpState.recentCalls.size} recorded events",
                    onClick = onOpenAuditSheet,
                    modifier = Modifier.testTag("home_open_audit_button")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ControlListRow(
                    icon = Icons.Rounded.Speed,
                    title = "Run device check",
                    subtitle = "Verify battery, network, and OS state",
                    onClick = { viewModel.runLiveDeviceStatusCheck() },
                    modifier = Modifier.testTag("quick_action_device_check")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ControlListRow(
                    icon = Icons.Rounded.Tune,
                    title = "Check system controls",
                    subtitle = "Read volume, brightness, and toggles",
                    onClick = { viewModel.runDeviceControlsCheck() },
                    modifier = Modifier.testTag("quick_action_device_controls")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ControlListRow(
                    icon = Icons.Rounded.Visibility,
                    title = "Inspect current screen",
                    subtitle = "Refresh accessibility snapshot",
                    onClick = {
                        viewModel.refreshScreenObservation(requestVisualFrame = true)
                        onOpenVision()
                    },
                    modifier = Modifier.testTag("quick_action_summarize_screen")
                )
                OrionGlassDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!hasOverlayPermission) openOverlaySettings()
                            else viewModel.toggleFloatingOverlay()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("home_floating_mini_orb"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OrionIconGlassTile(
                        icon = Icons.Rounded.RadioButtonChecked,
                        tint = if (overlayState.isRunning) OrionStatusVerified else Color(0xFFE4E7EE),
                        size = 36.dp,
                        cornerRadius = 11.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Floating stop control",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface
                        )
                        Text(
                            text = if (!hasOverlayPermission) "Requires overlay permission"
                            else if (overlayState.isRunning) "Docked over other apps"
                            else "Quick emergency stop over any app",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OrionStatusBadge(
                        text = if (overlayState.isRunning) "ON" else "OFF",
                        color = if (overlayState.isRunning) OrionStatusVerified else colors.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
    )
}

@Composable
private fun CleanMetricCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = JetBrainsMonoFontFamily
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun AccessSegment(
    icon: ImageVector,
    label: String,
    isReady: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor = if (isReady) OrionStatusVerified else OrionStatusWarning
    Column(
        modifier = modifier
            .height(68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "$label ${if (isReady) "granted" else "setup needed"}",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ControlListRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OrionIconGlassTile(icon = icon, size = 36.dp, cornerRadius = 11.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(13.dp)
        )
    }
}
