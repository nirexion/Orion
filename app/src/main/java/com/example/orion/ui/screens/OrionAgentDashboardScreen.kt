package com.example.orion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.AutonomyLevel
import com.example.orion.mcp.OrionMcpProtocolEngine
import com.example.orion.mcp.OrionMcpProtocolEngine.Companion.McpToolRiskTier
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionCircularProgressRing
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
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
        mcpState.emergencyStopped -> "STOPPED"
        mcpState.pendingApproval != null || cmdState.pendingApproval != null -> "APPROVAL"
        mcpState.isPaused -> "PAUSED"
        mcpState.activeToolName != null -> "EXECUTING"
        connectedCount > 0 -> "LIVE ($connectedCount)"
        mcpState.isRunning -> "LISTENING"
        else -> "STANDBY"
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
        mcpState.activeToolName != null || connectedCount > 0 -> OrionStatusVerified
        mcpState.isRunning -> OrionPrimaryCyan
        else -> colors.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MCP Executions",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.onBackground
                    )
                    Text(
                        text = "${autonomy.shortLabel} • ${mcpState.totalToolCalls} live tool calls • ${fullCatalog.size} tools",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                OrionStatusBadge(text = badgeText, color = badgeColor)
            }

            // 1. HONEST LIVE EXECUTION MONITOR CARD (Real ratio only when calls exist; status halo otherwise)
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("executions_live_monitor_card"),
                isHighlighted = mcpState.activeToolName != null || connectedCount > 0,
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (hasRecordedCalls) {
                            OrionCircularProgressRing(
                                progress = realSuccessRatio,
                                size = 78.dp,
                                strokeWidth = 7.dp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(78.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor.copy(alpha = 0.14f))
                                    .border(2.5.dp, badgeColor.copy(alpha = 0.65f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = haloLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = badgeColor
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = when {
                                    mcpState.activeToolName != null -> "Running: ${mcpState.activeToolName}"
                                    connectedCount > 0 -> mcpState.lastConnectedClient
                                    mcpState.isRunning -> "Waiting on :${mcpState.port}/mcp"
                                    else -> "MCP Bridge Offline"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = mcpState.lastStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!mcpState.isRunning) {
                                    Button(
                                        onClick = { viewModel.startMcpServer(dockFloatingOrb = true) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = OrionElectricBlue),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("executions_start_bridge_button")
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Start", style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = onOpenConnections,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, colors.outline),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("Connect AI", style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { viewModel.toggleMcpPauseResume() },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.7f)),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("agent_pause_button")
                                    ) {
                                        Icon(
                                            imageVector = if (mcpState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            tint = OrionStatusWarning,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (mcpState.isPaused) "Resume" else "Pause",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OrionStatusWarning
                                        )
                                    }
                                    Button(
                                        onClick = { viewModel.triggerMcpEmergencyStop() },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = OrionStatusError),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("agent_cancel_button")
                                    ) {
                                        Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("STOP", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    // Exact call breakdown (real counts only)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatCountChip("Verified", verifiedCount, OrionStatusVerified, Modifier.weight(1f))
                        StatCountChip("Blocked", blockedCount, OrionStatusWarning, Modifier.weight(1f))
                        StatCountChip("Errors", errorCount, OrionStatusError, Modifier.weight(1f))
                    }
                }
            }

            // 2. PENDING HUMAN APPROVAL GATE (MCP or Orchestrator)
            mcpState.pendingApproval?.let { req ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OrionStatusWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Approval Gate: ${req.clientName} → ${req.toolName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = OrionStatusWarning
                        )
                        Text(
                            text = req.reason,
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
                                    .testTag("executions_approve_button")
                            ) { Text("Approve") }
                            OutlinedButton(
                                onClick = { viewModel.resolvePendingApproval(false) },
                                border = BorderStroke(1.dp, OrionStatusError),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("executions_deny_button")
                            ) { Text("Deny", color = OrionStatusError) }
                        }
                    }
                }
            }

            cmdState.pendingApproval?.let { approval ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OrionStatusWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Approval Gate: ${approval.stepTitle}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = OrionStatusWarning
                        )
                        Text(
                            text = approval.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.respondToApproval(true) },
                                colors = ButtonDefaults.buttonColors(containerColor = OrionStatusVerified),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Approve") }
                            OutlinedButton(
                                onClick = { viewModel.respondToApproval(false) },
                                border = BorderStroke(1.dp, OrionStatusError),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Deny", color = OrionStatusError) }
                        }
                    }
                }
            }

            // 3. AUTONOMY LEVEL & SAFETY GUARDRAILS
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Autonomy & Safety Policy",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = autonomy.title,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = OrionPrimaryCyan
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutonomyLevel.entries.forEach { level ->
                        FilterChip(
                            selected = prefs.autonomyLevel == level.level,
                            onClick = { viewModel.setAutonomyLevel(level.level) },
                            label = { Text("L${level.level} ${level.shortLabel}", maxLines = 1) },
                            modifier = Modifier.testTag("autonomy_level_${level.level}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Require Approval for Sensitive",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface
                        )
                        Text(
                            text = "Pause for confirmation before clipboard reads, drafts, or high-impact changes",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.mcpRequireApprovalForSensitive,
                        onCheckedChange = { viewModel.setRequireApprovalForSensitive(it) },
                        modifier = Modifier.testTag("executions_require_approval_switch")
                    )
                }
            }

            // 4. LIVE MCP TOOL CALL STREAM
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Live Tool Stream (${mcpState.recentCalls.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface
                    )
                }
            }

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                if (mcpState.recentCalls.isEmpty()) {
                    Text(
                        text = "No autonomous MCP calls yet. Connect ChatGPT, Claude, or Gemini — every device execution appears here in real time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        mcpState.recentCalls.take(15).forEach { call ->
                            val (statusIcon, statusColor) = when (call.status) {
                                "VERIFIED" -> Icons.Rounded.CheckCircle to OrionStatusVerified
                                "APPROVAL_REQUIRED" -> Icons.Rounded.Warning to OrionStatusWarning
                                "BLOCKED" -> Icons.Rounded.Block to OrionStatusError
                                else -> Icons.Rounded.ErrorOutline to OrionStatusError
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.surfaceVariant.copy(alpha = 0.45f))
                                    .border(1.dp, statusColor.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = call.status,
                                    tint = statusColor,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = call.toolName,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.SemiBold,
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
                                        text = "${call.clientName} • ${call.status}",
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

            // 5. LIVE TOOL REGISTRY BROWSER (Single Source of Truth from OrionMcpProtocolEngine)
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("executions_tool_registry_card"),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showRegistry = !showRegistry }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, tint = OrionSecondaryViolet, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Live Tool Registry (${filteredCatalog.size}/${fullCatalog.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = toolQuery,
                            onValueChange = { toolQuery = it },
                            placeholder = { Text("Search tools, category, or capability…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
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
                                focusedBorderColor = OrionPrimaryCyan,
                                unfocusedBorderColor = colors.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("executions_tool_search_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedRiskFilter == null,
                                onClick = { selectedRiskFilter = null },
                                label = { Text("All (${fullCatalog.size})") },
                                modifier = Modifier.testTag("tool_filter_all")
                            )
                            McpToolRiskTier.entries.forEach { tier ->
                                val count = fullCatalog.count { it.riskTier == tier }
                                FilterChip(
                                    selected = selectedRiskFilter == tier,
                                    onClick = {
                                        selectedRiskFilter = if (selectedRiskFilter == tier) null else tier
                                    },
                                    label = { Text("${tier.label} ($count)") },
                                    modifier = Modifier.testTag("tool_filter_${tier.name.lowercase()}")
                                )
                            }
                        }

                        if (filteredCatalog.isEmpty()) {
                            Text(
                                text = "No MCP tools match \"$toolQuery\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredCatalog.forEach { entry ->
                                    val tierColor = when (entry.riskTier) {
                                        McpToolRiskTier.READ -> OrionPrimaryCyan
                                        McpToolRiskTier.ACTION -> OrionSecondaryViolet
                                        McpToolRiskTier.SENSITIVE -> OrionStatusWarning
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = colors.surfaceVariant.copy(alpha = 0.42f),
                                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.35f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = tierColor.copy(alpha = 0.14f),
                                                    border = BorderStroke(1.dp, tierColor.copy(alpha = 0.45f))
                                                ) {
                                                    Text(
                                                        text = entry.riskTier.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = tierColor,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = entry.category,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OrionPrimaryCyan
                                            )
                                            Text(
                                                text = entry.description,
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
            }

            // 6. PERSISTED EXECUTION HISTORY (Encrypted Room DB)
            OutlinedButton(
                onClick = { showHistory = !showHistory },
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    1.dp,
                    Brush.horizontalGradient(listOf(colors.outline, OrionPrimaryCyan.copy(alpha = 0.5f)))
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("agent_task_history_button")
            ) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Persisted Execution Logs (${persistedMissions.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
            }

            AnimatedVisibility(visible = showHistory) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    if (persistedMissions.isEmpty()) {
                        Text(
                            text = "No persisted multi-step execution logs stored yet.",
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
                                            text = "${mission.status} • ${mission.currentStepIndex}/${mission.totalSteps} steps • ${mission.profile}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.selectMissionForInspection(mission.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("Inspect", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (inspectedSteps.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(colors.outline.copy(alpha = 0.25f))
                                )
                                Text(
                                    text = "Selected Run Steps (${inspectedSteps.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OrionPrimaryCyan
                                )
                                inspectedSteps.take(8).forEach { step ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (step.status == "VERIFIED" || step.status == "COMPLETED") {
                                                        OrionStatusVerified
                                                    } else {
                                                        OrionPrimaryCyan
                                                    }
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
private fun StatCountChip(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = color,
                maxLines = 1
            )
        }
    }
}
