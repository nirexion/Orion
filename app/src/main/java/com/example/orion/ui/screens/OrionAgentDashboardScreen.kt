package com.example.orion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.AutonomyLevel
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpProtocolEngine.Companion.McpToolRiskTier
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionCircularProgressRing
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrionAgentDashboardScreen(
    viewModel: OrionAgentViewModel,
    onOpenConnections: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val cmdState by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val persistedMissions by viewModel.persistedMissions.collectAsStateWithLifecycle()
    val inspectedSteps by viewModel.inspectedMissionSteps.collectAsStateWithLifecycle()

    var showHistory by remember { mutableStateOf(false) }
    var showRegistry by remember { mutableStateOf(true) }
    var toolQuery by remember { mutableStateOf("") }
    var selectedRiskFilter by remember { mutableStateOf<McpToolRiskTier?>(null) }

    val autonomy = AutonomyLevel.fromLevel(prefs.autonomyLevel)
    val colors = MaterialTheme.colorScheme
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val fullCatalog = remember { OrionMcpProtocolEngine.getToolCatalog() }

    val filteredCatalog = remember(fullCatalog, toolQuery, selectedRiskFilter) {
        val q = toolQuery.trim().lowercase()
        fullCatalog.filter { entry ->
            val matchesRisk = selectedRiskFilter == null || entry.riskTier == selectedRiskFilter
            val matchesQuery = q.isEmpty() ||
                entry.name.lowercase().contains(q) ||
                entry.category.lowercase().contains(q) ||
                entry.description.lowercase().contains(q)
            matchesRisk && matchesQuery
        }
    }

    val connectedCount = mcpState.connectedClients.size +
        mcpState.oauthActiveClients.count { oauth ->
            mcpState.connectedClients.none { it.clientName.equals(oauth.clientName, ignoreCase = true) }
        }

    val verifiedCount = remember(mcpState.recentCalls) {
        mcpState.recentCalls.count { it.status == "VERIFIED" }
    }
    val blockedCount = remember(mcpState.recentCalls) {
        mcpState.recentCalls.count { it.status == "BLOCKED" }
    }
    val errorCount = remember(mcpState.recentCalls) {
        mcpState.recentCalls.count { it.status == "ERROR" }
    }
    val hasRecordedCalls = mcpState.recentCalls.isNotEmpty()
    val realSuccessRatio = remember(verifiedCount, mcpState.recentCalls.size) {
        if (mcpState.recentCalls.isEmpty()) 0f
        else verifiedCount.toFloat() / mcpState.recentCalls.size.toFloat()
    }

    val badgeText = when {
        mcpState.emergencyStopped -> "Stopped"
        mcpState.pendingApproval != null || cmdState.pendingApproval != null -> "Approval"
        mcpState.isPaused -> "Paused"
        mcpState.activeToolName != null -> "Running"
        connectedCount > 0 -> "$connectedCount live"
        mcpState.isRunning -> "Listening"
        else -> "Standby"
    }
    val haloLabel = when {
        mcpState.emergencyStopped -> "STOP"
        mcpState.isPaused -> "PAUSE"
        mcpState.activeToolName != null -> "RUN"
        connectedCount > 0 -> "LIVE"
        mcpState.isRunning -> "READY"
        else -> "OFF"
    }
    val badgeColor = when {
        mcpState.emergencyStopped -> OrionStatusError
        mcpState.pendingApproval != null || cmdState.pendingApproval != null || mcpState.isPaused -> OrionStatusWarning
        mcpState.activeToolName != null || connectedCount > 0 || mcpState.isRunning -> OrionStatusVerified
        else -> colors.onSurfaceVariant
    }

    val hairlineDivider = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)
    val subtleBorder = if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.09f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Activity",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = colors.onBackground
                    )
                    Text(
                        text = "${autonomy.shortLabel} · ${mcpState.totalToolCalls} calls · ${fullCatalog.size} tools",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                OrionStatusBadge(text = badgeText, color = badgeColor)
            }

            // 1. Execution Monitor card
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("executions_live_monitor_card"),
                isHighlighted = mcpState.activeToolName != null || connectedCount > 0,
                accentColor = badgeColor,
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (hasRecordedCalls) {
                            OrionCircularProgressRing(
                                progress = realSuccessRatio,
                                size = 72.dp,
                                strokeWidth = 5.dp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isDark) Color.White.copy(alpha = 0.05f)
                                        else Color.Black.copy(alpha = 0.04f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (mcpState.isRunning || connectedCount > 0) {
                                            badgeColor.copy(alpha = 0.6f)
                                        } else subtleBorder,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = haloLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        letterSpacing = 0.6.sp
                                    ),
                                    color = if (mcpState.isRunning || mcpState.emergencyStopped || mcpState.isPaused) {
                                        badgeColor
                                    } else colors.onSurfaceVariant
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = when {
                                    mcpState.activeToolName != null -> "Running ${mcpState.activeToolName}"
                                    connectedCount > 0 -> mcpState.lastConnectedClient
                                    mcpState.isRunning -> "Listening on :${mcpState.port}/mcp"
                                    else -> "Bridge offline"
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
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!mcpState.isRunning) {
                                    OrionLiquidButton(
                                        onClick = { viewModel.startMcpServer(dockFloatingOrb = true) },
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("executions_start_bridge_button")
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Start", style = MaterialTheme.typography.labelSmall)
                                    }
                                    OrionLiquidSecondaryButton(
                                        onClick = onOpenConnections,
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text("Connect", style = MaterialTheme.typography.labelSmall, color = colors.onSurface)
                                    }
                                } else {
                                    OrionLiquidSecondaryButton(
                                        onClick = { viewModel.toggleMcpPauseResume() },
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("agent_pause_button")
                                    ) {
                                        Icon(
                                            imageVector = if (mcpState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (mcpState.isPaused) "Resume" else "Pause",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    OrionLiquidButton(
                                        onClick = { viewModel.triggerMcpEmergencyStop() },
                                        accentStart = Color(0xFFE11D48),
                                        accentEnd = OrionStatusError,
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("agent_cancel_button")
                                    ) {
                                        Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Stop", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    OrionGlassDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatCountCell("Verified", verifiedCount, OrionStatusVerified, Modifier.weight(1f))
                        Box(modifier = Modifier.width(0.75.dp).height(24.dp).background(hairlineDivider))
                        StatCountCell("Blocked", blockedCount, OrionStatusWarning, Modifier.weight(1f))
                        Box(modifier = Modifier.width(0.75.dp).height(24.dp).background(hairlineDivider))
                        StatCountCell("Errors", errorCount, OrionStatusError, Modifier.weight(1f))
                    }
                }
            }

            // 2. Pending approval gates
            mcpState.pendingApproval?.let { req ->
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    isHighlighted = true,
                    accentColor = OrionStatusWarning,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Approval needed · ${req.clientName} → ${req.toolName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = OrionStatusWarning
                        )
                        Text(text = req.reason, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OrionLiquidButton(
                                onClick = { viewModel.resolvePendingApproval(true) },
                                accentStart = Color(0xFF16A34A),
                                accentEnd = OrionStatusVerified,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("executions_approve_button")
                            ) { Text("Approve", style = MaterialTheme.typography.labelLarge) }
                            OrionLiquidSecondaryButton(
                                onClick = { viewModel.resolvePendingApproval(false) },
                                accentColor = OrionStatusError,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("executions_deny_button")
                            ) { Text("Deny", color = OrionStatusError, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
            }

            cmdState.pendingApproval?.let { approval ->
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    isHighlighted = true,
                    accentColor = OrionStatusWarning,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Approval needed · ${approval.stepTitle}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = OrionStatusWarning
                        )
                        Text(text = approval.reason, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OrionLiquidButton(
                                onClick = { viewModel.respondToApproval(true) },
                                accentStart = Color(0xFF16A34A),
                                accentEnd = OrionStatusVerified,
                                cornerRadius = 12.dp,
                                modifier = Modifier.weight(1f)
                            ) { Text("Approve", style = MaterialTheme.typography.labelLarge) }
                            OrionLiquidSecondaryButton(
                                onClick = { viewModel.respondToApproval(false) },
                                accentColor = OrionStatusError,
                                cornerRadius = 12.dp,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Deny", color = OrionStatusError, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
            }

            // 3. Autonomy policy
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionIconGlassTile(icon = Icons.Rounded.Security, size = 34.dp, cornerRadius = 10.dp)
                    Column {
                        Text(
                            text = "Autonomy policy",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface
                        )
                        Text(
                            text = autonomy.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AutonomyLevel.entries.forEach { level ->
                        LiquidSelectablePill(
                            label = "L${level.level} ${level.shortLabel}",
                            selected = prefs.autonomyLevel == level.level,
                            accent = colors.onBackground,
                            onClick = { viewModel.setAutonomyLevel(level.level) },
                            modifier = Modifier.testTag("autonomy_level_${level.level}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OrionGlassDivider()
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Approve sensitive actions",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface
                        )
                        Text(
                            text = "Pause for confirmation before clipboard, drafts, or system changes",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.mcpRequireApprovalForSensitive,
                        onCheckedChange = { viewModel.setRequireApprovalForSensitive(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = if (isDark) Color(0xFF0A0B0E) else Color.White,
                            checkedTrackColor = if (isDark) Color(0xFFF4F5F7) else Color(0xFF111318),
                            uncheckedThumbColor = colors.onSurfaceVariant,
                            uncheckedTrackColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f),
                            uncheckedBorderColor = subtleBorder
                        ),
                        modifier = Modifier.testTag("executions_require_approval_switch")
                    )
                }
            }

            // 4. Live tool stream
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionIconGlassTile(icon = Icons.Rounded.Terminal, size = 34.dp, cornerRadius = 10.dp)
                    Text(
                        text = "Live stream (${mcpState.recentCalls.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (mcpState.recentCalls.isEmpty()) {
                    Text(
                        text = "No calls yet. Device actions from connected assistants appear here in real time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    Column {
                        mcpState.recentCalls.take(15).forEachIndexed { index, call ->
                            if (index > 0) OrionGlassDivider()
                            val (statusIcon, statusColor) = when (call.status) {
                                "VERIFIED" -> Icons.Rounded.CheckCircle to OrionStatusVerified
                                "APPROVAL_REQUIRED" -> Icons.Rounded.Warning to OrionStatusWarning
                                "BLOCKED" -> Icons.Rounded.Block to OrionStatusError
                                else -> Icons.Rounded.ErrorOutline to OrionStatusError
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = call.status,
                                    tint = statusColor,
                                    modifier = Modifier.padding(top = 2.dp).size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = call.toolName,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontFamily = JetBrainsMonoFontFamily
                                            ),
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = timeFmt.format(Date(call.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "${call.clientName} · ${call.status.lowercase().replaceFirstChar { it.uppercase() }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                    if (call.summary.isNotBlank()) {
                                        Text(
                                            text = call.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Tool registry browser
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("executions_tool_registry_card"),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showRegistry = !showRegistry }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OrionIconGlassTile(icon = Icons.Rounded.Build, size = 34.dp, cornerRadius = 10.dp)
                        Text(
                            text = "Tool registry (${filteredCatalog.size}/${fullCatalog.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface
                        )
                    }
                    Icon(
                        imageVector = if (showRegistry) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showRegistry) "Collapse tool registry" else "Expand tool registry",
                        tint = colors.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showRegistry) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = toolQuery,
                            onValueChange = { toolQuery = it },
                            placeholder = { Text("Filter tools…", style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.onSurfaceVariant) },
                            trailingIcon = {
                                if (toolQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { toolQuery = "" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.onBackground.copy(alpha = 0.45f),
                                unfocusedBorderColor = subtleBorder,
                                focusedContainerColor = if (isDark) Color.Black.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.03f),
                                unfocusedContainerColor = if (isDark) Color.Black.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.025f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("executions_tool_search_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidSelectablePill(
                                label = "All (${fullCatalog.size})",
                                selected = selectedRiskFilter == null,
                                accent = colors.onBackground,
                                onClick = { selectedRiskFilter = null },
                                modifier = Modifier.testTag("tool_filter_all")
                            )
                            McpToolRiskTier.entries.forEach { tier ->
                                val count = fullCatalog.count { it.riskTier == tier }
                                val accent = if (tier == McpToolRiskTier.SENSITIVE) OrionStatusWarning else colors.onBackground
                                LiquidSelectablePill(
                                    label = "${tier.label} ($count)",
                                    selected = selectedRiskFilter == tier,
                                    accent = accent,
                                    onClick = {
                                        selectedRiskFilter = if (selectedRiskFilter == tier) null else tier
                                    },
                                    modifier = Modifier.testTag("tool_filter_${tier.name.lowercase()}")
                                )
                            }
                        }

                        if (filteredCatalog.isEmpty()) {
                            Text(
                                text = "No tools match \"$toolQuery\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        } else {
                            Column {
                                filteredCatalog.forEachIndexed { index, entry ->
                                    if (index > 0) OrionGlassDivider()
                                    val isSensitive = entry.riskTier == McpToolRiskTier.SENSITIVE
                                    val tierColor = if (isSensitive) OrionStatusWarning else colors.onSurfaceVariant
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Medium
                                                ),
                                                color = colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(
                                                        if (isSensitive) OrionStatusWarning.copy(alpha = 0.12f)
                                                        else if (isDark) Color.White.copy(alpha = 0.06f)
                                                        else Color.Black.copy(alpha = 0.05f)
                                                    )
                                                    .border(
                                                        0.75.dp,
                                                        if (isSensitive) OrionStatusWarning.copy(alpha = 0.35f) else subtleBorder,
                                                        RoundedCornerShape(999.dp)
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = entry.riskTier.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = tierColor
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${entry.category} · ${entry.description}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. Persisted execution history
            OrionLiquidSecondaryButton(
                onClick = { showHistory = !showHistory },
                cornerRadius = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("agent_task_history_button")
            ) {
                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Execution history (${persistedMissions.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
            }

            AnimatedVisibility(visible = showHistory) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    if (persistedMissions.isEmpty()) {
                        Text(
                            text = "No persisted multi-step logs yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            persistedMissions.take(10).forEach { mission ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = mission.goal,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${mission.status} · ${mission.currentStepIndex}/${mission.totalSteps} steps · ${mission.profile}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    OrionLiquidSecondaryButton(
                                        onClick = { viewModel.selectMissionForInspection(mission.id) },
                                        cornerRadius = 10.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text("Inspect", style = MaterialTheme.typography.labelSmall, color = colors.onSurface)
                                    }
                                }
                            }
                            if (inspectedSteps.isNotEmpty()) {
                                OrionGlassDivider()
                                Text(
                                    text = "Run steps (${inspectedSteps.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurface
                                )
                                inspectedSteps.take(8).forEach { step ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (step.status == "VERIFIED" || step.status == "COMPLETED") {
                                                        OrionStatusVerified
                                                    } else colors.onSurfaceVariant
                                                )
                                        )
                                        Text(
                                            text = "${step.stepOrder}. ${step.title} (${step.status})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatCountCell(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = JetBrainsMonoFontFamily
            ),
            color = if (count > 0) color else MaterialTheme.colorScheme.onSurface,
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
fun LiquidSelectablePill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val shape = RoundedCornerShape(999.dp)
    val isSemantic = accent == OrionStatusWarning || accent == OrionStatusVerified || accent == OrionStatusError
    val bgColor = when {
        selected && isSemantic -> accent.copy(alpha = if (isDark) 0.22f else 0.14f)
        selected && isDark -> Color(0xFFF4F5F7)
        selected -> Color(0xFF111318)
        isDark -> Color.White.copy(alpha = 0.06f)
        else -> Color.Black.copy(alpha = 0.045f)
    }
    val borderColor = when {
        selected && isSemantic -> accent.copy(alpha = 0.45f)
        selected -> Color.Transparent
        isDark -> Color.White.copy(alpha = 0.12f)
        else -> Color.Black.copy(alpha = 0.08f)
    }
    val textColor = when {
        selected && isSemantic -> accent
        selected && isDark -> Color(0xFF0A0B0E)
        selected -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(bgColor)
            .border(width = 0.75.dp, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
    }
}
