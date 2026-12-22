package com.example.orion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.example.ui.components.OrionGlassPanel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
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
        viewModel.showToast("Copied MCP URL.")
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
        mcpState.emergencyStopped -> "Emergency Stopped"
        mcpState.isPaused -> "Paused"
        hasActiveAiClient -> "$connectedClientCount AI connected • Live"
        mcpState.isPublicBridgeLive -> "MCP Ready • Public HTTPS"
        mcpState.isRunning -> "MCP Ready • Port ${mcpState.port}"
        accSnap.isConnected -> "Accessibility ready • Bridge off"
        else -> "Standby • Tap orb to start"
    }
    val statusColor = when {
        mcpState.emergencyStopped -> OrionStatusError
        mcpState.isPaused -> OrionStatusWarning
        hasActiveAiClient -> OrionStatusVerified
        isServerListening || accSnap.isConnected -> OrionPrimaryCyan
        else -> colors.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // 1. TOP BAR
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenConnections)
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .testTag("home_header_status_button")
                ) {
                    OrionEmblemIcon(
                        size = 42.dp,
                        glowColor = when {
                            hasActiveAiClient -> OrionStatusVerified
                            isServerListening -> OrionPrimaryCyan
                            else -> colors.outline
                        }
                    )
                    Column {
                        Text(
                            text = "Orion Bridge",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.onBackground
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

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
                            .background(OrionSecondaryViolet.copy(alpha = 0.22f))
                            .border(1.dp, OrionSecondaryViolet.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = "Manage AI Connections",
                            tint = colors.onBackground,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Optional Play Immediate Update banner
            AnimatedVisibility(visible = inAppUpdate.showHomeRecoveryBanner) {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    isHighlighted = true,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Update ready",
                            tint = OrionPrimaryCyan
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update Ready",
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
                        Button(
                            onClick = { viewModel.launchImmediateAppUpdateNow() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = OrionElectricBlue),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_update_now_button")
                        ) {
                            Text("Update", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 2. HERO COMMAND CARD (Orb + Live Endpoint Copy + Real Counters + Controls)
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = isServerListening || hasActiveAiClient,
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    OrionEnergyOrb(
                        state = orbState,
                        size = 142.dp,
                        onClick = { viewModel.toggleMcpServer() },
                        modifier = Modifier.testTag("home_hero_orb")
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = when {
                            mcpState.emergencyStopped -> "Bridge Halted"
                            hasActiveAiClient -> "Autonomous Bridge Live"
                            isServerListening -> "Listening for Official AI"
                            else -> "MCP Device Bridge"
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = when {
                            hasActiveAiClient -> "Official AI executing live device operations"
                            isServerListening -> "Zero in-app chat • Direct MCP 2025-06-18 bridge"
                            else -> "Connect ChatGPT, Claude, or Gemini to Android"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // 1-tap Monospace Endpoint Copy Chip
                    Surface(
                        onClick = ::copyEndpointUrl,
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(
                            1.dp,
                            (if (isServerListening) OrionPrimaryCyan else colors.outline).copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("home_copy_endpoint_chip")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isServerListening) OrionStatusVerified else colors.onSurfaceVariant)
                            )
                            Text(
                                text = mcpState.effectiveConnectorUrl,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = if (isServerListening) OrionStatusVerified else colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy MCP Endpoint URL",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Live Metric Strip (100% real runtime values)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HeroMetricCell(
                            label = "TOOLS",
                            value = "$toolCount",
                            accent = OrionPrimaryCyan,
                            modifier = Modifier.weight(1f)
                        )
                        HeroMetricCell(
                            label = "AI LIVE",
                            value = "$connectedClientCount",
                            accent = if (hasActiveAiClient) OrionStatusVerified else colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        HeroMetricCell(
                            label = "CALLS",
                            value = "${mcpState.totalToolCalls}",
                            accent = if (mcpState.totalToolCalls > 0) OrionSecondaryViolet else colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Primary Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!mcpState.isRunning) {
                            Button(
                                onClick = { viewModel.startMcpServer(dockFloatingOrb = true) },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = OrionElectricBlue),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("home_start_mcp_button")
                            ) {
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Start MCP Bridge", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { viewModel.toggleMcpPauseResume() },
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, OrionStatusWarning),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("home_pause_mcp_button")
                            ) {
                                Icon(
                                    imageVector = if (mcpState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    tint = OrionStatusWarning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (mcpState.isPaused) "Resume" else "Pause", color = OrionStatusWarning)
                            }
                            Button(
                                onClick = { viewModel.triggerMcpEmergencyStop() },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = OrionStatusError),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .height(48.dp)
                                    .testTag("home_emergency_stop_button")
                            ) {
                                Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("STOP", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = { showScopeDrawer = !showScopeDrawer },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, if (showScopeDrawer) OrionPrimaryCyan else colors.outline),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_toggle_scope_controls")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = "Work Scope",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    AnimatedVisibility(visible = showScopeDrawer) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            Text(
                                text = "Autonomous Work Scope",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.setWorkScopeEntireScreen() },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (!mcpState.isAppScoped) OrionPrimaryCyan else colors.outline
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Fullscreen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Entire Device", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.refreshInstalledAppsList()
                                        onOpenAppPickerSheet()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (mcpState.isAppScoped) OrionPrimaryCyan else colors.outline
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (mcpState.isAppScoped) mcpState.targetAppLabel else "Pin App",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3. DEVICE READINESS STRIP (Real OS Permission/Capability Checks)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReadinessPill(
                    icon = Icons.Rounded.AccessibilityNew,
                    label = "Access",
                    isReady = accSnap.isConnected,
                    onClick = ::openAccessibilitySettings,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_readiness_accessibility")
                )
                ReadinessPill(
                    icon = Icons.Rounded.Layers,
                    label = "Overlay",
                    isReady = hasOverlayPermission,
                    onClick = ::openOverlaySettings,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_readiness_overlay")
                )
                ReadinessPill(
                    icon = Icons.Rounded.Visibility,
                    label = "Vision",
                    isReady = visionState.isLiveMediaProjectionActive,
                    onClick = onOpenVision,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_readiness_vision")
                )
            }

            // Pending approval alert banner (real safety gate)
            AnimatedVisibility(visible = mcpState.pendingApproval != null) {
                val pending = mcpState.pendingApproval
                if (pending != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OrionStatusWarning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${pending.clientName} requested ${pending.toolName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = OrionStatusWarning
                            )
                            Text(
                                text = pending.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { viewModel.resolvePendingApproval(true) },
                                    colors = ButtonDefaults.buttonColors(containerColor = OrionStatusVerified),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_approve_mcp_button")
                                ) { Text("Approve") }
                                OutlinedButton(
                                    onClick = { viewModel.resolvePendingApproval(false) },
                                    border = BorderStroke(1.dp, OrionStatusError),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_deny_mcp_button")
                                ) { Text("Deny", color = OrionStatusError) }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 4. OFFICIAL AI CONNECTORS (1-tap MCP Setup for ChatGPT, Claude, Gemini)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Official AI Connectors",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = "MCP 2025-06-18",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionPrimaryCyan
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiConnectorTarget.entries.forEach { target ->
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
                    val badgeText = when {
                        isConnected -> "Connected"
                        mcpState.isRunning -> "Ready"
                        else -> "Setup"
                    }
                    val badgeColor = when {
                        isConnected -> OrionStatusVerified
                        mcpState.isRunning -> OrionPrimaryCyan
                        else -> colors.onSurfaceVariant
                    }
                    OrionGlassPanel(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_connector_${target.name.lowercase()}"),
                        isHighlighted = isConnected,
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
                        onClick = { onOpenConnectorSheet(target) }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OrionAssistantBadge(name = target.displayName, size = 36.dp)
                            Text(
                                text = target.displayName,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 5. ACTIVE EXECUTION TELEMETRY BANNER (Taps into Executions tab)
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_agent_active_banner"),
                isHighlighted = mcpState.isRunning || mcpState.activeToolName != null,
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                onClick = onOpenAgent
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                (if (mcpState.isRunning) OrionStatusVerified else OrionPrimaryCyan)
                                    .copy(alpha = 0.16f)
                            )
                            .border(
                                1.dp,
                                (if (mcpState.isRunning) OrionStatusVerified else OrionPrimaryCyan)
                                    .copy(alpha = 0.5f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = if (mcpState.isRunning) OrionStatusVerified else OrionPrimaryCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                mcpState.emergencyStopped -> "Bridge Emergency Stopped"
                                mcpState.activeToolName != null -> "Executing ${mcpState.activeToolName}"
                                hasActiveAiClient -> "${mcpState.totalToolCalls} executions • $connectedClientCount AI live"
                                mcpState.isRunning -> "Autonomy L${mcpState.autonomyLevel} • ${mcpState.scopeDisplayLabel}"
                                else -> "Autonomy L${mcpState.autonomyLevel} • $toolCount tools ready"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = mcpState.lastStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                        contentDescription = "Open Executions Monitor",
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 6. QUICK DEVICE DIAGNOSTICS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickOpGlassCard(
                    icon = Icons.Rounded.Speed,
                    iconTint = OrionPrimaryCyan,
                    label = "Check\nDevice",
                    onClick = { viewModel.runLiveDeviceStatusCheck() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_action_device_check")
                )
                QuickOpGlassCard(
                    icon = Icons.Rounded.Tune,
                    iconTint = OrionStatusVerified,
                    label = "Device\nControls",
                    onClick = { viewModel.runDeviceControlsCheck() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_action_device_controls")
                )
                QuickOpGlassCard(
                    icon = Icons.Rounded.Visibility,
                    iconTint = OrionSecondaryViolet,
                    label = "Inspect\nScreen",
                    onClick = {
                        viewModel.refreshScreenObservation(requestVisualFrame = true)
                        onOpenVision()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_action_summarize_screen")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenInspectorSheet,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_open_inspector_button")
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("MCP Inspector", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenAuditSheet,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_open_audit_button")
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = OrionSecondaryViolet, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Audit Logs", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 7. FLOATING STOP ORB TOGGLE (Crisp vector icon — no duplicate hero art)
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_floating_mini_orb"),
                isHighlighted = overlayState.isRunning,
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                onClick = {
                    if (!hasOverlayPermission) {
                        openOverlaySettings()
                    } else {
                        viewModel.toggleFloatingOverlay()
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val accent = if (overlayState.isRunning) OrionStatusVerified else OrionPrimaryCyan
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.5.dp, accent.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RadioButtonChecked,
                            contentDescription = "Floating STOP orb",
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (overlayState.isRunning) "Floating STOP Orb Active" else "Enable Floating STOP Orb",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Text(
                            text = if (!hasOverlayPermission) {
                                "Tap to grant Display Over Other Apps permission"
                            } else if (overlayState.isRunning) {
                                "Shows live AI tool calls & Emergency STOP over any app"
                            } else {
                                "Dock a live execution monitor over other apps"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = (if (overlayState.isRunning) OrionStatusVerified else colors.outline).copy(alpha = 0.18f),
                        border = BorderStroke(
                            1.dp,
                            (if (overlayState.isRunning) OrionStatusVerified else colors.outline).copy(alpha = 0.55f)
                        )
                    ) {
                        Text(
                            text = if (overlayState.isRunning) "ON" else "OFF",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (overlayState.isRunning) OrionStatusVerified else colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun HeroMetricCell(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = accent,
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
}

@Composable
private fun ReadinessPill(
    icon: ImageVector,
    label: String,
    isReady: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (isReady) OrionStatusVerified else OrionStatusWarning
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "$label ${if (isReady) "ready" else "needs setup"}",
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isReady) OrionStatusVerified else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickOpGlassCard(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OrionGlassPanel(
        modifier = modifier.height(90.dp),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(8.dp),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label.replace("\n", " "),
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
