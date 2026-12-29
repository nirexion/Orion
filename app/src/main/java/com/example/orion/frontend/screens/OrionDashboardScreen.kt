package com.example.orion.frontend.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionBrandWordmark
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionCompactEmptyStrip
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionIconContainer
import com.example.orion.frontend.components.OrionInlineStateBanner
import com.example.orion.frontend.components.OrionMetricTile
import com.example.orion.frontend.components.OrionPrimaryButton
import com.example.orion.frontend.components.OrionSecondaryButton
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.components.OrionStatusPill
import com.example.orion.frontend.components.statusToneColor
import com.example.orion.frontend.state.AssistantConnectionState
import com.example.orion.frontend.state.AssistantConnectionSummary
import com.example.orion.frontend.state.OrionDeviceTelemetry
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.frontend.state.UnifiedActivityEntry
import com.example.orion.frontend.state.formatRelativeTime
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.PublicBridgeStatus
import com.example.ui.components.OrionEmblemIcon
import com.example.ui.components.OrionEnergyOrb
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.components.OrionNeoQuickTile
import com.example.ui.components.OrionOrbState
import com.example.ui.components.neumorphicInset
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionMonoCaptionStyle

@Composable
fun OrionDashboardScreen(
    mcpState: McpServerRuntimeState,
    telemetry: OrionDeviceTelemetry,
    killSwitchActive: Boolean,
    assistants: List<AssistantConnectionSummary>,
    recentOperations: List<UnifiedActivityEntry>,
    onTogglePause: () -> Unit,
    onConfigurePublicGateway: () -> Unit,
    onReconnectPublicBridge: () -> Unit,
    onOpenConnections: () -> Unit,
    onOpenDeviceControl: () -> Unit,
    onOpenActivity: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenAppPicker: () -> Unit,
) {
    val neo = LocalOrionNeoColors.current
    val halted = killSwitchActive || mcpState.emergencyStopped
    val hasPublicUrl = mcpState.hasPublicGateway
    val publicLive = hasPublicUrl && mcpState.publicBridgeStatus == PublicBridgeStatus.LIVE_PUBLIC
    val publicConnecting = hasPublicUrl && mcpState.publicBridgeStatus == PublicBridgeStatus.CONNECTING

    val connectionTone = when {
        halted -> OrionStatusTone.ERROR
        !hasPublicUrl -> OrionStatusTone.WARNING
        mcpState.isPaused -> OrionStatusTone.WARNING
        publicLive -> OrionStatusTone.VERIFIED
        publicConnecting -> OrionStatusTone.WARNING
        else -> OrionStatusTone.WARNING
    }
    val connectionLabel = when {
        halted -> "Halted"
        !hasPublicUrl -> "Setup Needed"
        mcpState.isPaused -> "Paused"
        publicLive -> "Public Live"
        publicConnecting -> "Connecting"
        else -> "Reconnecting"
    }
    val serverHeadline = when {
        halted -> "Emergency stop engaged"
        !hasPublicUrl -> "Connect Public MCP"
        mcpState.isPaused -> "Requests paused"
        publicLive -> "Public MCP Live"
        publicConnecting -> "Linking Public MCP"
        else -> "Reconnecting Bridge"
    }
    val orbState = when {
        halted || mcpState.isPaused || !hasPublicUrl -> OrionOrbState.WARNING
        publicLive -> OrionOrbState.SPEAKING
        publicConnecting -> OrionOrbState.LISTENING
        else -> OrionOrbState.LISTENING
    }
    val connectedCount = assistants.sumOf { it.activeSessionCount }
    val mcpBridgeLabel = when {
        halted -> "Halted"
        !hasPublicUrl -> "Not Set"
        publicLive -> "HTTPS Live"
        publicConnecting -> "Connecting"
        else -> "Retrying"
    }
    val permissionsReady = telemetry.permissionsReadyCount == telemetry.permissionsTotalCount

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Minimal Futuristic Top Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    OrionEmblemIcon(
                        size = 34.dp,
                        glowColor = if (connectionTone == OrionStatusTone.NEUTRAL) neo.accent else statusToneColor(connectionTone)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        OrionBrandWordmark()
                        Text(
                            text = "MCP Device Bridge",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OrionNeoIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Open Settings",
                    onClick = onOpenSettings,
                    testTag = "dashboard_settings_button"
                )
            }
        }

        // Centerpiece Sculpted Power Dial Console Card
        item {
            OrionCard(
                accentBorder = if (connectionTone != OrionStatusTone.NEUTRAL) {
                    statusToneColor(connectionTone)
                } else null,
                contentPadding = PaddingValues(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrionStatusPill(
                        label = connectionLabel,
                        tone = connectionTone,
                        pulsing = mcpState.isRunning && !mcpState.isPaused && !halted
                    )
                    Text(
                        text = if (mcpState.isAppScoped) {
                            mcpState.targetAppLabel.ifBlank { "Scoped App" }
                        } else "Entire Screen",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OrionEnergyOrb(
                        state = orbState,
                        size = 96.dp,
                        accentOverride = if (halted) statusToneColor(OrionStatusTone.ERROR) else androidx.compose.ui.graphics.Color.Unspecified,
                        onClick = when {
                            halted -> onTogglePause
                            !hasPublicUrl -> onConfigurePublicGateway
                            else -> onTogglePause
                        }
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = serverHeadline,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                halted -> "Tap Resume to reconnect public HTTPS MCP"
                                !hasPublicUrl -> "AI clients use public HTTPS MCP — never local ports"
                                mcpState.isPaused -> "Public server stays active · actions held"
                                publicLive -> "${mcpState.totalToolCalls} tool calls · $connectedCount active client(s)"
                                publicConnecting -> "Opening encrypted outbound WSS bridge"
                                else -> "Auto-retrying outbound HTTPS tunnel"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicInset(cornerRadius = 11.dp, depth = 2.5.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = if (hasPublicUrl) mcpState.publicMcpEndpoint else "No public HTTPS URL configured",
                                style = OrionMonoCaptionStyle,
                                color = if (publicLive) neo.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        halted -> {
                            OrionPrimaryButton(
                                text = "Resume Bridge",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = onTogglePause,
                                modifier = Modifier.weight(1.25f),
                                testTag = "dashboard_resume_bridge_button"
                            )
                            OrionSecondaryButton(
                                text = "Security",
                                icon = Icons.Rounded.Security,
                                onClick = onOpenSecurity,
                                modifier = Modifier.weight(1f),
                                testTag = "dashboard_security_button"
                            )
                        }
                        !hasPublicUrl -> {
                            OrionPrimaryButton(
                                text = "Set Public URL",
                                icon = Icons.Rounded.Hub,
                                onClick = onConfigurePublicGateway,
                                modifier = Modifier.weight(1.25f),
                                testTag = "dashboard_configure_gateway_button"
                            )
                            OrionSecondaryButton(
                                text = "Pair AI",
                                icon = Icons.Rounded.Link,
                                onClick = onOpenConnections,
                                modifier = Modifier.weight(1f),
                                testTag = "dashboard_pair_ai_button"
                            )
                        }
                        else -> {
                            OrionPrimaryButton(
                                text = "Pair AI",
                                icon = Icons.Rounded.Link,
                                onClick = onOpenConnections,
                                modifier = Modifier.weight(1.1f),
                                testTag = "dashboard_pair_ai_button"
                            )
                            OrionSecondaryButton(
                                text = if (mcpState.isPaused) "Resume" else if (!publicLive && !publicConnecting) "Reconnect" else "Pause",
                                icon = if (mcpState.isPaused || (!publicLive && !publicConnecting)) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                onClick = if (!publicLive && !publicConnecting && !mcpState.isPaused) onReconnectPublicBridge else onTogglePause,
                                modifier = Modifier.weight(1f),
                                testTag = "dashboard_pause_button"
                            )
                        }
                    }
                }

                if (mcpState.publicBridgeStatus == PublicBridgeStatus.CONNECTING) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OrionInlineStateBanner(
                        message = "Connecting public HTTPS bridge…",
                        tone = OrionStatusTone.WARNING,
                        isLoading = true
                    )
                } else if (mcpState.publicBridgeStatus == PublicBridgeStatus.ERROR) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OrionInlineStateBanner(
                        message = mcpState.publicBridgeMessage.ifBlank { "Bridge interrupted — retrying." },
                        tone = OrionStatusTone.ERROR
                    )
                }
            }
        }

        // Symmetrical 2×2 Futuristic Quick Launch Grid
        item {
            OrionSectionHeader(title = "Quick Control")
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionNeoQuickTile(
                        label = "Permissions",
                        icon = Icons.Rounded.Tune,
                        badge = "${telemetry.permissionsReadyCount}/${telemetry.permissionsTotalCount}",
                        accentTint = statusToneColor(
                            if (permissionsReady) OrionStatusTone.VERIFIED else OrionStatusTone.WARNING
                        ),
                        onClick = onOpenDeviceControl,
                        modifier = Modifier.weight(1f),
                        testTag = "quick_permissions_chip"
                    )
                    OrionNeoQuickTile(
                        label = "Security",
                        icon = Icons.Rounded.Security,
                        badge = if (halted) "Halted" else null,
                        accentTint = if (halted) statusToneColor(OrionStatusTone.ERROR) else neo.accent,
                        onClick = onOpenSecurity,
                        modifier = Modifier.weight(1f),
                        testTag = "quick_security_chip"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionNeoQuickTile(
                        label = "Work Scope",
                        icon = Icons.Rounded.Bolt,
                        badge = if (mcpState.isAppScoped) "Scoped" else "All",
                        onClick = onOpenAppPicker,
                        modifier = Modifier.weight(1f),
                        testTag = "quick_scope_chip"
                    )
                    OrionNeoQuickTile(
                        label = "Inspector",
                        icon = Icons.Rounded.Terminal,
                        onClick = onOpenInspector,
                        modifier = Modifier.weight(1f),
                        testTag = "quick_inspector_chip"
                    )
                }
            }
        }

        // Hardware Telemetry Matrix (2×2)
        item {
            OrionSectionHeader(title = "System Telemetry")
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionMetricTile(
                        label = "Bridge",
                        value = mcpBridgeLabel,
                        sublabel = if (hasPublicUrl) "Outbound WSS" else "HTTPS required",
                        tone = if (publicLive) OrionStatusTone.VERIFIED else OrionStatusTone.WARNING,
                        icon = Icons.Rounded.Hub,
                        modifier = Modifier.weight(1f)
                    )
                    OrionMetricTile(
                        label = "Network",
                        value = telemetry.networkLabel,
                        sublabel = telemetry.androidVersion,
                        tone = if (telemetry.isOnline) OrionStatusTone.VERIFIED else OrionStatusTone.ERROR,
                        icon = if (telemetry.isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionMetricTile(
                        label = "Battery",
                        value = if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "—",
                        sublabel = if (telemetry.isCharging) "Charging" else "On battery",
                        tone = if (telemetry.batteryPercent in 0..15) OrionStatusTone.WARNING else OrionStatusTone.NEUTRAL,
                        icon = if (telemetry.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                        modifier = Modifier.weight(1f)
                    )
                    OrionMetricTile(
                        label = "Memory",
                        value = if (telemetry.totalRamMb > 0) "${telemetry.usedRamMb} MB" else "—",
                        sublabel = if (telemetry.totalRamMb > 0) "of ${telemetry.totalRamMb} MB" else "Unavailable",
                        icon = Icons.Rounded.Memory,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Connected AI Clients (Strictly Honest)
        item {
            OrionSectionHeader(
                title = "AI Clients ($connectedCount)",
                trailing = {
                    TextButton(
                        onClick = onOpenConnections,
                        modifier = Modifier.testTag("dashboard_manage_clients_button")
                    ) {
                        Text(
                            "Manage",
                            style = MaterialTheme.typography.labelLarge,
                            color = neo.accent
                        )
                    }
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            OrionCard(
                contentPadding = PaddingValues(16.dp),
                onClick = onOpenConnections
            ) {
                assistants.take(3).forEachIndexed { idx, item ->
                    val tone = when (item.state) {
                        AssistantConnectionState.CONNECTED -> OrionStatusTone.VERIFIED
                        AssistantConnectionState.GRANTED_STANDBY -> OrionStatusTone.WARNING
                        AssistantConnectionState.NOT_CONNECTED -> OrionStatusTone.NEUTRAL
                    }
                    val label = when (item.state) {
                        AssistantConnectionState.CONNECTED -> "Live (${item.activeSessionCount})"
                        AssistantConnectionState.GRANTED_STANDBY -> "Paired"
                        AssistantConnectionState.NOT_CONNECTED -> "Offline"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OrionStatusPill(
                            label = label,
                            tone = tone,
                            pulsing = item.state == AssistantConnectionState.CONNECTED
                        )
                    }
                    if (idx < 2) {
                        OrionHairlineDivider(modifier = Modifier.padding(vertical = 9.dp))
                    }
                }
            }
        }

        // Recent Operations
        item {
            OrionSectionHeader(
                title = "Recent Activity",
                trailing = {
                    TextButton(
                        onClick = onOpenActivity,
                        modifier = Modifier.testTag("dashboard_view_activity_button")
                    ) {
                        Text(
                            "View All",
                            style = MaterialTheme.typography.labelLarge,
                            color = neo.accent
                        )
                    }
                }
            )
        }

        if (recentOperations.isEmpty()) {
            item {
                OrionCompactEmptyStrip(
                    icon = Icons.Rounded.Hub,
                    message = if (hasPublicUrl) {
                        "No device operations yet. Calls from connected AI clients appear here."
                    } else {
                        "Set your public HTTPS MCP URL to receive authorized AI tool calls."
                    }
                )
            }
        } else {
            items(recentOperations.take(4), key = { it.id }) { entry ->
                val tone = when (entry.status) {
                    "VERIFIED" -> OrionStatusTone.VERIFIED
                    "APPROVAL" -> OrionStatusTone.WARNING
                    "BLOCKED", "ERROR" -> OrionStatusTone.ERROR
                    else -> OrionStatusTone.NEUTRAL
                }
                OrionCard(
                    onClick = onOpenActivity,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrionIconContainer(
                            icon = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = statusToneColor(tone),
                            size = 36.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.toolName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${entry.clientName} · ${formatRelativeTime(entry.timestampMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OrionStatusPill(label = entry.status, tone = tone)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}
