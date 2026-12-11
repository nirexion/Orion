package com.example.orion.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PrecisionManufacturing
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
import com.example.orion.bridge.BridgeConnectionStatus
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
 * Tab 1 — Bridge (AI Connection, Provider-Owned Session, Live Authorized Screen Preview,
 * Active Automation Action, Pause & Emergency Stop).
 */
@Composable
fun OrionCommandCenterScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val bridge by viewModel.bridgeSessionState.collectAsStateWithLifecycle()
    val cmd by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val vision by viewModel.visionState.collectAsStateWithLifecycle()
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
                viewModel.refreshScreenObservation(requestVisualFrame = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityEnabled = accSnap.isConnected || settingsAccessibilityEnabled

    val previewBitmap = remember(vision.latestPreviewJpegBytes) {
        vision.latestPreviewJpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val bridgeStatusColor = when (bridge.connectionStatus) {
        BridgeConnectionStatus.READY -> OrionStatusVerified
        BridgeConnectionStatus.STREAMING -> OrionElectricBlue
        BridgeConnectionStatus.HANDOFF_MODE -> OrionSecondaryViolet
        BridgeConnectionStatus.RATE_LIMITED,
        BridgeConnectionStatus.DISCONNECTED -> OrionStatusWarning
        BridgeConnectionStatus.AUTH_ERROR -> OrionStatusError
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
                    center = Offset(520f, 150f),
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
            // 1. TOP BRIDGE HEADER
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
                            text = "ORION BRIDGE",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "AI-to-Android-to-Google-Colab Control Link",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OrionStatusBadge(
                            text = bridge.connectionStatus.label.uppercase(),
                            color = bridgeStatusColor
                        )
                        IconButton(
                            onClick = { viewModel.refreshScreenObservation(requestVisualFrame = true) },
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

            // 2. ACCESSIBILITY PERMISSION PROMPT (Official Android Settings)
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
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Authorize Accessibility Service",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OrionTextPrimary
                                )
                                Text(
                                    text = "Required for ORION to inspect Android UI hierarchies and execute verified actions on Google Colab.",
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

            // 4. SELECTED AI PROVIDER & PROVIDER-OWNED CONVERSATION STATUS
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
                            size = 80.dp,
                            onClick = { viewModel.refreshScreenObservation(requestVisualFrame = true) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Hub,
                                    contentDescription = null,
                                    tint = OrionPrimaryCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = bridge.providerType.displayName.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionPrimaryCyan
                                )
                            }
                            Text(
                                text = bridge.modelId,
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Mode: ${bridge.ownershipMode.label} • Turns: ${bridge.turnCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                            Text(
                                text = if (bridge.providerConversationId.isNotBlank()) {
                                    "Provider Thread ID: ${bridge.providerConversationId.take(26)}"
                                } else {
                                    "Provider Thread ID: Ready (Zero local chat DB)"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = OrionTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Explicit 3-State Transparency Note (Section 3)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrionBackground,
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = bridge.ownershipMode.transparencyNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Primary Bridge Actions: Send Screen to AI + ChatGPT App Handoff
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.observeAndSendToSelectedAi() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionElectricBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bridge_send_observation_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Screen to AI", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = { viewModel.handoffCurrentScreenToChatGptApp() },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OrionSecondaryViolet),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bridge_chatgpt_handoff_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = OrionSecondaryViolet,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ChatGPT Handoff", color = OrionTextPrimary, maxLines = 1)
                        }
                    }
                }
            }

            // 5. LIVE AUTHORIZED SCREEN PREVIEW
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 20.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = null,
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "LIVE SCREEN PREVIEW",
                                style = MaterialTheme.typography.labelLarge,
                                color = OrionPrimaryCyan
                            )
                        }
                        OrionStatusBadge(
                            text = if (vision.isLiveMediaProjectionActive) "AUTHORIZED" else "STANDBY",
                            color = if (vision.isLiveMediaProjectionActive) OrionStatusVerified else OrionTextMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Authorized Android screen preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(OrionBackground)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${vision.lastCaptureSource} • Mode: ${vision.observationMode.label} • Retention: ${vision.retentionPolicy.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = OrionBackground,
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (vision.lastScreenshotSuppressedForPrivacy) {
                                        "Screen preview paused automatically on protected password/auth screen."
                                    } else {
                                        "No active screen frame cached. Authorize MediaProjection or import a screenshot in Vision."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OrionTextSecondary
                                )
                                OutlinedButton(
                                    onClick = { viewModel.selectTab(OrionTab.VISION) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, OrionPrimaryCyan),
                                    modifier = Modifier.testTag("bridge_open_vision_button")
                                ) {
                                    Text("Open Vision Authorization", color = OrionPrimaryCyan)
                                }
                            }
                        }
                    }
                }
            }

            // 6. ACTIVE AUTOMATION STATUS + PAUSE / EMERGENCY STOP
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 20.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "EXECUTION ENGINE",
                            style = MaterialTheme.typography.labelLarge,
                            color = OrionSecondaryViolet
                        )
                        OrionStatusBadge(
                            text = cmd.phase.label.uppercase(),
                            color = when (cmd.phase) {
                                AgentLoopPhase.COMPLETED -> OrionStatusVerified
                                AgentLoopPhase.EMERGENCY_STOPPED,
                                AgentLoopPhase.UNSUPPORTED_BLOCKED,
                                AgentLoopPhase.FAILED -> OrionStatusError
                                AgentLoopPhase.PAUSED,
                                AgentLoopPhase.AWAITING_APPROVAL,
                                AgentLoopPhase.AWAITING_USER_INTERVENTION -> OrionStatusWarning
                                else -> OrionPrimaryCyan
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = cmd.currentMissionTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = OrionTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Step ${cmd.completedSteps}/${cmd.totalSteps} • Next: ${cmd.plannedNextAction}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )

                    if (cmd.totalSteps > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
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

                    Spacer(modifier = Modifier.height(12.dp))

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
                            Text(if (cmd.isPaused) "Resume" else "Pause", color = OrionTextPrimary)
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

            // 7. CURRENT APP & LATEST AI SCREEN INTERPRETATION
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
                        detail = accSnap.activePackageName.ifBlank { "Awaiting Accessibility" },
                        icon = Icons.Default.Visibility,
                        accent = OrionPrimaryCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniCard(
                        label = "AUTOMATION",
                        value = "${accSnap.nodes.size} UI Nodes",
                        detail = "${accSnap.interactiveNodesCount} controls mapped",
                        icon = Icons.Default.PrecisionManufacturing,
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
                            text = "SELECTED AI INTERPRETATION & STREAM",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrionPrimaryCyan
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = bridge.lastStreamingPreview.ifBlank {
                            bridge.lastScreenInterpretation.ifBlank { cmd.aiReasoningSummary }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = OrionTextPrimary
                    )
                    if (bridge.lastStructuredActionJson.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = bridge.lastStructuredActionJson,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = OrionPrimaryCyan
                        )
                    }
                    if (!bridge.lastErrorNotice.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = bridge.lastErrorNotice!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionStatusWarning
                        )
                    }
                }
            }

            // 8. OBSERVATION & ACTION HISTORY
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
                        text = "OBSERVATION & ACTION HISTORY",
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
                            text = "No operational events yet. Tap 'Send Screen to AI' or launch SPIKE / Colab automation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                }
            } else {
                items(recentLogs.take(6), key = { it.id }) { log ->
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
                                        log.eventType.contains("UNSUPPORTED") ||
                                            log.eventType.contains("FAIL") ||
                                            log.eventType.contains("EMERGENCY") ||
                                            log.eventType.contains("ERROR") -> OrionStatusError
                                        log.eventType.contains("VERIFIED") ||
                                            log.eventType.contains("COMPLETED") -> OrionStatusVerified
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
                        "EXPLICIT USER APPROVAL GATE"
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
                    Text(if (request.isHumanIntervention) "Completed — Continue" else "Approve Action")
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
