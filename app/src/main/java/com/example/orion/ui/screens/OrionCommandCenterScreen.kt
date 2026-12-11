package com.example.orion.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.core.AgentLoopPhase
import com.example.orion.core.PendingApprovalRequest
import com.example.orion.ui.OrionAgentViewModel
import com.example.orion.ui.OrionTab
import com.example.ui.components.OrionEnergyOrb
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Main Screen — ORION Command Center
 * Displays operational status, active mission, observed app & screen state,
 * AI reasoning summary, planned next action, progress, live logs,
 * approval gates, and Pause / Resume / Emergency Stop controls.
 */
@Composable
fun OrionCommandCenterScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cmd by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val recentLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    var settingsAccessibilityEnabled by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settingsAccessibilityEnabled =
                    OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
                viewModel.refreshScreenObservation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityEnabled = accSnap.isConnected || settingsAccessibilityEnabled

    val phaseColor = when (cmd.phase) {
        AgentLoopPhase.COMPLETED -> OrionStatusVerified
        AgentLoopPhase.AWAITING_APPROVAL,
        AgentLoopPhase.AWAITING_USER_INTERVENTION,
        AgentLoopPhase.RECOVERING,
        AgentLoopPhase.PAUSED -> OrionStatusWarning
        AgentLoopPhase.EMERGENCY_STOPPED,
        AgentLoopPhase.FAILED -> OrionStatusError
        AgentLoopPhase.IDLE -> OrionPrimaryCyan
        else -> OrionElectricBlue
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        OrionAmbientGlowBlue.copy(alpha = 0.28f),
                        Color.Transparent
                    ),
                    center = Offset(540f, 160f),
                    radius = 860f
                )
            )
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
        ) {
            // 1. TOP COMMAND HEADER
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "ORION COMMAND CENTER",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Observe → Understand → Plan → Act → Verify",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OrionStatusBadge(
                            text = cmd.phase.label.uppercase(),
                            color = phaseColor
                        )
                        IconButton(
                            onClick = { viewModel.refreshScreenObservation() },
                            modifier = Modifier.testTag("refresh_observation_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh screen observation",
                                tint = OrionPrimaryCyan
                            )
                        }
                    }
                }
            }

            // 2. ACCESSIBILITY PERMISSION ONBOARDING BANNER (Honest, never bypassed)
            if (!isAccessibilityEnabled) {
                item {
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        isHighlighted = true,
                        cornerRadius = 18.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccessibilityNew,
                                contentDescription = null,
                                tint = OrionStatusWarning,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable Android Accessibility Service",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OrionTextPrimary
                                )
                                Text(
                                    text = "Required for ORION to inspect active app UI trees and perform verified tap, scroll, and text actions.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OrionTextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionElectricBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_accessibility_settings_banner")
                        ) {
                            Text("Open Android Accessibility Settings")
                        }
                    }
                }
            }

            // 3. PENDING USER APPROVAL / HUMAN INTERVENTION GATE
            val pending = cmd.pendingApproval
            if (pending != null) {
                item {
                    ApprovalGateCard(
                        request = pending,
                        onApprove = { viewModel.respondToApproval(true) },
                        onDeny = { viewModel.respondToApproval(false) }
                    )
                }
            }

            // 4. ORION CORE VISUALIZER + ACTIVE MISSION PROGRESS & CONTROLS
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    isHighlighted = cmd.phase != AgentLoopPhase.IDLE,
                    cornerRadius = 22.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OrionEnergyOrb(
                            state = orbState,
                            size = 86.dp,
                            onClick = { viewModel.refreshScreenObservation() }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ACTIVE MISSION",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan
                            )
                            Text(
                                text = cmd.currentMissionTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (cmd.totalSteps > 0) {
                                    "Step ${cmd.completedSteps}/${cmd.totalSteps} verified • Retries ${cmd.activeRetryCount}/${cmd.maxRetries}"
                                } else {
                                    cmd.activeReasoningProviderLabel
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }

                    if (cmd.totalSteps > 0) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { cmd.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = OrionElectricBlue,
                            trackColor = OrionElevatedSurface,
                            strokeCap = StrokeCap.Round
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Pause / Resume & Emergency Stop Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.togglePauseResume() },
                            enabled = cmd.activeMissionId != null &&
                                cmd.phase != AgentLoopPhase.COMPLETED &&
                                cmd.phase != AgentLoopPhase.EMERGENCY_STOPPED,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("command_pause_resume_button")
                        ) {
                            Icon(
                                imageVector = if (cmd.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (cmd.isPaused) "Resume" else "Pause",
                                color = OrionTextPrimary
                            )
                        }

                        Button(
                            onClick = { viewModel.triggerEmergencyStop() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusError,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("command_emergency_stop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Emergency Stop")
                        }
                    }
                }
            }

            // 5. LIVE TELEMETRY GRID (Current App, Observed State, AI Reasoning, Next Action)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMiniCard(
                        label = "CURRENT APP",
                        value = cmd.currentAppLabel,
                        detail = accSnap.activePackageName.ifBlank { "Awaiting observation" },
                        icon = Icons.Default.Visibility,
                        accent = OrionPrimaryCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniCard(
                        label = "NEXT ACTION",
                        value = cmd.plannedNextAction,
                        detail = "${accSnap.nodes.size} UI nodes • ${accSnap.interactiveNodesCount} controls",
                        icon = Icons.Default.RocketLaunch,
                        accent = OrionSecondaryViolet,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 18.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "AI REASONING & OBSERVED SCREEN STATE",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrionPrimaryCyan
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = cmd.aiReasoningSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OrionTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = cmd.observedScreenSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
            }

            // 6. QUICK MISSION LAUNCHERS (SPIKE LLM & Custom Mission)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.planSpikeAutonomousMission() },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("launch_spike_mission_quick_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("SPIKE LLM Mission", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { viewModel.selectTab(OrionTab.MISSIONS) },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_mission_planner_button")
                    ) {
                        Text("New Mission", color = OrionTextPrimary)
                    }
                }
            }

            // 7. LIVE ACTIVITY LOGS FEED
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LIVE ACTIVITY LOGS",
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionTextSecondary
                    )
                    Text(
                        text = "${recentLogs.size} events",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionTextMuted
                    )
                }
            }

            if (recentLogs.isEmpty()) {
                item {
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        cornerRadius = 16.dp
                    ) {
                        Text(
                            text = "No execution logs yet. Plan and authorize a mission to observe live step verification telemetry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                }
            } else {
                items(recentLogs.take(8), key = { it.id }) { log ->
                    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(log.timestamp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OrionSecondaryBackground,
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${log.componentName} • ${log.eventType}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        log.eventType.contains("FAIL") || log.eventType.contains("EMERGENCY") -> OrionStatusError
                                        log.eventType.contains("VERIFIED") || log.eventType.contains("COMPLETED") -> OrionStatusVerified
                                        log.eventType.contains("RECOVERY") -> OrionStatusWarning
                                        else -> OrionPrimaryCyan
                                    }
                                )
                                Text(
                                    text = timeFmt,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionTextMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = log.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalGateCard(
    request: PendingApprovalRequest,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF1A1610),
        border = BorderStroke(1.2.dp, OrionStatusWarning),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = OrionStatusWarning,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (request.isHumanIntervention) {
                        "HUMAN INTERVENTION REQUIRED"
                    } else {
                        "USER APPROVAL GATE"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = OrionStatusWarning
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Step ${request.stepOrder}: ${request.stepTitle}",
                style = MaterialTheme.typography.titleSmall,
                color = OrionTextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = request.reason,
                style = MaterialTheme.typography.bodySmall,
                color = OrionTextSecondary
            )

            if (!request.proposedCodeSnippet.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OrionBackground,
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = request.proposedCodeSnippet,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = OrionPrimaryCyan,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onApprove,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrionStatusVerified,
                        contentColor = Color(0xFF031710)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("approve_gate_button")
                ) {
                    Text(if (request.isHumanIntervention) "Completed — Continue" else "Approve Step")
                }
                OutlinedButton(
                    onClick = onDeny,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OrionStatusError),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("deny_gate_button")
                ) {
                    Text("Deny & Pause", color = OrionStatusError)
                }
            }
        }
    }
}

@Composable
private fun TelemetryMiniCard(
    label: String,
    value: String,
    detail: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = OrionSecondaryBackground,
        border = BorderStroke(1.dp, OrionGlassBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionTextMuted
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = OrionTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = OrionTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
