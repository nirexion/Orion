package com.example.orion.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.OrionPublicRelayBridge
import com.example.orion.mcp.PublicBridgeStatus
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionEnergyOrb
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionBackground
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

@Composable
fun OrionMinimalLauncherScreen(
    viewModel: OrionAgentViewModel,
    onOpenSettingsSheet: () -> Unit,
    onOpenAuditSheet: () -> Unit,
    onOpenAppPickerSheet: () -> Unit,
    onOpenInspectorSheet: () -> Unit = {},
    onOpenConnectorSheet: (AiConnectorTarget) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val pairingToken by viewModel.mcpPairingToken.collectAsStateWithLifecycle()
    val accessibility by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val inAppUpdateState by viewModel.inAppUpdateState.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val hasBridgeSecret by viewModel.hasPublicBridgeSecret.collectAsStateWithLifecycle()

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        hasOverlayPermission = Settings.canDrawOverlays(context)
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startLiveMediaProjection(result.resultCode, result.data!!)
        }
    }

    fun copyToClipboard(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        viewModel.showToast("Copied $label to clipboard.")
    }

    val maskedToken = remember(pairingToken) {
        if (pairingToken.length > 16) "${pairingToken.take(14)}••••${pairingToken.takeLast(4)}" else "••••••••"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OrionBackground)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            OrionAmbientGlowBlue.copy(alpha = 0.36f),
                            OrionBackground.copy(alpha = 0f)
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.18f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.5f, size.height * 0.18f)
                )
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Minimal Top Bar: ORION MCP Identity (Zero AI API Key Guarantee)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ORION",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OrionTextPrimary
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (mcpState.isRunning) {
                                OrionStatusVerified.copy(alpha = 0.18f)
                            } else {
                                OrionElectricBlue.copy(alpha = 0.16f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (mcpState.isRunning) OrionStatusVerified.copy(alpha = 0.55f)
                                else OrionPrimaryCyan.copy(alpha = 0.4f)
                            )
                        ) {
                            Text(
                                text = if (mcpState.isRunning) "MCP LIVE :${mcpState.port}" else "MCP SERVER",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mcpState.isRunning) OrionStatusVerified else OrionPrimaryCyan,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "No API keys needed • Chat history stays in your AI app",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onOpenAuditSheet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("open_audit_sheet_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "MCP Tool Audit Log",
                            tint = OrionTextSecondary
                        )
                    }
                    IconButton(
                        onClick = onOpenSettingsSheet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("open_mcp_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "MCP Server & Tunnel Settings",
                            tint = OrionPrimaryCyan
                        )
                    }
                }
            }

            // Contextual Google Play Immediate Update Recovery Banner (shown if update available/deferred)
            AnimatedVisibility(visible = inAppUpdateState.showHomeRecoveryBanner) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OrionElectricBlue.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("in_app_update_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = "App Update Available",
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "New ORION Update Ready",
                                style = MaterialTheme.typography.labelLarge,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = inAppUpdateState.statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionTextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { viewModel.launchImmediateAppUpdateNow() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionElectricBlue,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("home_update_now_button")
                        ) {
                            Text("Update Now", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // 2. Central MCP Status Orb + Primary Start/Stop & Instant STOP Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OrionEnergyOrb(
                    state = orbState,
                    size = 128.dp,
                    onClick = { viewModel.toggleMcpServer() },
                    modifier = Modifier.testTag("mcp_status_orb")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when {
                        mcpState.emergencyStopped -> "EMERGENCY STOPPED"
                        mcpState.isPaused -> "MCP Server Paused"
                        mcpState.activeToolName != null -> "Executing: ${mcpState.activeToolName}"
                        mcpState.isRunning -> "Listening for AI Connectors"
                        else -> "MCP Server Ready"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = when {
                        mcpState.emergencyStopped -> OrionStatusError
                        mcpState.isPaused -> OrionStatusWarning
                        mcpState.isRunning -> OrionStatusVerified
                        else -> OrionTextPrimary
                    }
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = mcpState.lastStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))

                if (!mcpState.isRunning) {
                    Button(
                        onClick = { viewModel.startMcpServer(dockFloatingOrb = true) },
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 15.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_mcp_server_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Start MCP Server & Floating STOP Orb", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.toggleMcpPauseResume() },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OrionStatusWarning),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusWarning),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pause_mcp_button")
                        ) {
                            Icon(
                                imageVector = if (mcpState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (mcpState.isPaused) "Resume" else "Pause")
                        }
                        Button(
                            onClick = { viewModel.triggerMcpEmergencyStop() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusError,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1.1f)
                                .height(48.dp)
                                .testTag("emergency_stop_mcp_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("EMERGENCY STOP")
                        }
                    }
                }
            }

            // Optional Contextual Approval Gate (if user opted into confirm-sensitive mode)
            AnimatedVisibility(visible = mcpState.pendingApproval != null) {
                val pending = mcpState.pendingApproval
                if (pending != null) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = OrionStatusWarning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = OrionStatusWarning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${pending.clientName} wants to run ${pending.toolName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OrionStatusWarning
                                )
                            }
                            Text(
                                text = pending.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { viewModel.resolvePendingApproval(true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OrionStatusVerified,
                                        contentColor = Color(0xFF032117)
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) { Text("Approve") }
                                OutlinedButton(
                                    onClick = { viewModel.resolvePendingApproval(false) },
                                    border = BorderStroke(1.dp, OrionStatusError),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusError),
                                    modifier = Modifier.weight(1f)
                                ) { Text("Deny") }
                            }
                        }
                    }
                }
            }

            // 3. Work Scope Switcher: Entire Screen (Any Work) vs Select Specific App
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = OrionSecondaryBackground,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Autonomous Work Scope",
                        style = MaterialTheme.typography.titleSmall,
                        color = OrionTextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScopeOptionChip(
                            label = "Entire Screen",
                            subtitle = "Any app or task",
                            selected = !mcpState.isAppScoped,
                            icon = Icons.Default.Fullscreen,
                            onClick = { viewModel.setWorkScopeEntireScreen() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scope_entire_screen_chip")
                        )
                        ScopeOptionChip(
                            label = if (mcpState.isAppScoped) mcpState.targetAppLabel else "Select App",
                            subtitle = if (mcpState.isAppScoped) "Pinned app scope" else "Pin specific work",
                            selected = mcpState.isAppScoped,
                            icon = Icons.Default.Apps,
                            onClick = {
                                viewModel.refreshInstalledAppsList()
                                onOpenAppPickerSheet()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scope_select_app_chip")
                        )
                    }
                    if (mcpState.isAppScoped) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Locked to: ${mcpState.targetAppPackage}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    viewModel.openInstalledApp(mcpState.targetAppPackage, mcpState.targetAppLabel)
                                }
                            ) {
                                Text("Open App", color = OrionStatusVerified)
                            }
                        }
                    }
                }
            }

            // 4. Three 1-Tap Android Permission Readiness Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PermissionReadinessChip(
                    label = "Accessibility",
                    isReady = accessibility.isConnected,
                    icon = Icons.Default.AccessibilityNew,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("perm_accessibility_chip")
                )
                PermissionReadinessChip(
                    label = "Vision",
                    isReady = visionState.isLiveMediaProjectionActive,
                    icon = Icons.AutoMirrored.Filled.ScreenShare,
                    onClick = {
                        if (visionState.isLiveMediaProjectionActive) {
                            viewModel.stopLiveMediaProjection()
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("perm_vision_chip")
                )
                PermissionReadinessChip(
                    label = "STOP Orb",
                    isReady = hasOverlayPermission && overlayState.isRunning,
                    isPartial = hasOverlayPermission && !overlayState.isRunning,
                    icon = Icons.Default.Layers,
                    onClick = {
                        if (!hasOverlayPermission) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        } else {
                            viewModel.toggleFloatingOverlay()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("perm_overlay_chip")
                )
            }

            // 5. Connect Your AI Chats (ChatGPT • Claude • Gemini)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Connect in Your AI Chat (Zero API Keys)",
                    style = MaterialTheme.typography.titleSmall,
                    color = OrionTextPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiConnectorTarget.entries.forEach { target ->
                        ConnectorPresetCard(
                            target = target,
                            onClick = { onOpenConnectorSheet(target) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("connector_card_${target.name.lowercase()}")
                        )
                    }
                }
            }

            // 6. Active Public Website & MCP Endpoint + Cloud Bridge Connector + Live Self-Test
            var isEditingEndpoint by remember { mutableStateOf(false) }
            var endpointDraft by remember(mcpState.activeCustomAddressInput) {
                mutableStateOf(mcpState.activeCustomAddressInput)
            }
            var bridgeSecretDraft by remember { mutableStateOf("") }
            val endpointValidationError = remember(endpointDraft) {
                McpServerRuntimeState.validateAddressInput(endpointDraft)
            }
            val normalizedPublicPreview = remember(endpointDraft) {
                OrionPublicRelayBridge.normalizePublicGatewayBaseUrl(endpointDraft)
            }
            val liveFormattedPreview = remember(endpointDraft, mcpState.localLanIp, mcpState.port) {
                McpServerRuntimeState.buildEffectiveConnectorUrl(
                    customAddressOrUrl = endpointDraft,
                    localLanIp = mcpState.localLanIp,
                    port = mcpState.port
                )
            }

            val bridgeBadgeText = when {
                mcpState.isPublicBridgeLive -> "PUBLIC HTTPS LIVE"
                mcpState.publicBridgeStatus == PublicBridgeStatus.CONNECTING -> "CONNECTING…"
                mcpState.publicBridgeStatus == PublicBridgeStatus.ERROR -> "BRIDGE RETRYING"
                mcpState.isPublicHttpsTunnel -> "PUBLIC HTTPS"
                else -> "LOCAL ONLY"
            }
            val bridgeBadgeColor = when {
                mcpState.isPublicBridgeLive -> OrionStatusVerified
                mcpState.publicBridgeStatus == PublicBridgeStatus.CONNECTING -> OrionPrimaryCyan
                mcpState.publicBridgeStatus == PublicBridgeStatus.ERROR -> OrionStatusError
                mcpState.isPublicHttpsTunnel -> OrionStatusVerified
                else -> OrionStatusWarning
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = OrionSecondaryBackground,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier.fillMaxWidth()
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Hub,
                                contentDescription = null,
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Website & MCP Server",
                                style = MaterialTheme.typography.titleSmall,
                                color = OrionTextPrimary
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = bridgeBadgeColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, bridgeBadgeColor.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = bridgeBadgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = bridgeBadgeColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                if (!isEditingEndpoint) {
                                    endpointDraft = mcpState.activeCustomAddressInput
                                }
                                isEditingEndpoint = !isEditingEndpoint
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("toggle_inline_mcp_link_editor")
                        ) {
                            Icon(
                                imageVector = if (isEditingEndpoint) Icons.Default.Close else Icons.Default.Edit,
                                contentDescription = if (isEditingEndpoint) "Close Public URL Editor" else "Configure Public URL",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isEditingEndpoint) "Cancel" else "Public URL",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrionElevatedSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Website: ${mcpState.effectiveWebsiteUrl}",
                                style = MaterialTheme.typography.labelMedium,
                                color = OrionPrimaryCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("active_mcp_website_url")
                            )
                            Text(
                                text = "MCP: ${mcpState.effectiveConnectorUrl}",
                                style = MaterialTheme.typography.labelMedium,
                                color = OrionStatusVerified,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("active_mcp_endpoint_url")
                            )
                            Text(
                                text = "Auth: OAuth 2.1 (PKCE S256) + Bearer ($maskedToken)",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (mcpState.publicBridgeEnabled) {
                                    mcpState.publicBridgeMessage
                                } else {
                                    "Tap 'Public URL' to connect your non-local HTTPS Website & MCP Cloud Gateway (Cloudflare Workers / Cloud Run)."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mcpState.isPublicBridgeLive) OrionStatusVerified else OrionTextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    AnimatedVisibility(visible = isEditingEndpoint) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = endpointDraft,
                                onValueChange = { endpointDraft = it },
                                label = { Text("Public HTTPS Website & Gateway URL") },
                                placeholder = { Text("https://orion-mcp.yourname.workers.dev or https://orion.open") },
                                singleLine = true,
                                isError = endpointValidationError != null,
                                supportingText = {
                                    Text(
                                        text = endpointValidationError
                                            ?: "Website: ${liveFormattedPreview.removeSuffix("/mcp")}/ • MCP: $liveFormattedPreview",
                                        color = if (endpointValidationError != null) {
                                            OrionStatusError
                                        } else {
                                            OrionPrimaryCyan
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionPrimaryCyan,
                                    unfocusedBorderColor = OrionGlassBorder,
                                    focusedTextColor = OrionTextPrimary,
                                    unfocusedTextColor = OrionTextPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("inline_mcp_address_input")
                            )
                            OutlinedTextField(
                                value = bridgeSecretDraft,
                                onValueChange = { bridgeSecretDraft = it },
                                label = {
                                    Text(
                                        if (hasBridgeSecret) "ORION Bridge Secret (saved in Keystore — enter to replace)"
                                        else "ORION Bridge Secret (matches ORION_BRIDGE_SECRET on gateway)"
                                    )
                                },
                                placeholder = { Text("Optional if gateway allows open registration") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionPrimaryCyan,
                                    unfocusedBorderColor = OrionGlassBorder,
                                    focusedTextColor = OrionTextPrimary,
                                    unfocusedTextColor = OrionTextPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("inline_bridge_secret_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        endpointDraft = ""
                                        bridgeSecretDraft = ""
                                        viewModel.resetMcpLinkToLocalIp()
                                        isEditingEndpoint = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, OrionGlassBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("reset_mcp_lan_button")
                                ) {
                                    Text("Local Only", style = MaterialTheme.typography.labelSmall)
                                }
                                Button(
                                    onClick = {
                                        val err = if (normalizedPublicPreview != null) {
                                            viewModel.connectPublicWebsiteAndMcp(
                                                gatewayUrlInput = endpointDraft,
                                                bridgeSecretInput = bridgeSecretDraft.ifBlank { null }
                                            )
                                        } else {
                                            viewModel.updateMcpAddressAndLink(endpointDraft)
                                        }
                                        if (err == null) {
                                            bridgeSecretDraft = ""
                                            isEditingEndpoint = false
                                        }
                                    },
                                    enabled = endpointValidationError == null,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OrionElectricBlue,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1.35f)
                                        .height(48.dp)
                                        .testTag("save_inline_mcp_link_button")
                                ) {
                                    Text(
                                        text = if (normalizedPublicPreview != null) "Connect Public URL" else "Save Address",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.openLiveWebsiteInBrowser() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_live_website_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Website", style = MaterialTheme.typography.labelSmall, color = OrionPrimaryCyan)
                        }
                        OutlinedButton(
                            onClick = { copyToClipboard("MCP URL", mcpState.effectiveConnectorUrl) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_mcp_url_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("MCP URL", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(
                            onClick = { viewModel.runLiveMcpSelfTest(usePublicUrlWhenLive = mcpState.isPublicBridgeLive) },
                            enabled = !isRunningSelfTest,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionElectricBlue.copy(alpha = 0.24f),
                                contentColor = OrionPrimaryCyan
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_mcp_live_button")
                        ) {
                            if (isRunningSelfTest) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = OrionPrimaryCyan
                                )
                            } else {
                                Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (mcpState.isPublicBridgeLive) "Test Public" else "Test Live", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { copyToClipboard("MCP Bearer Token", pairingToken) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_mcp_token_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Copy Token", style = MaterialTheme.typography.labelSmall)
                        }
                        if (mcpState.publicBridgeEnabled) {
                            OutlinedButton(
                                onClick = { viewModel.disconnectPublicWebsiteAndMcp() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("disconnect_public_bridge_button")
                            ) {
                                Text("Disconnect Public", style = MaterialTheme.typography.labelSmall, color = OrionStatusWarning)
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenInspectorSheet,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_mcp_inspector_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Open Live MCP Inspector & Wire Console",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrionPrimaryCyan
                        )
                    }

                    if (!selfTestResult.isNullOrBlank()) {
                        Text(
                            text = selfTestResult.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selfTestResult.orEmpty().startsWith("All ") ||
                                selfTestResult.orEmpty().startsWith("Local Loopback OK")
                            ) {
                                OrionStatusVerified
                            } else {
                                OrionStatusWarning
                            }
                        )
                    }
                }
            }

            // 7. Recent Live MCP Commands Strip (Zero Local Chat History)
            if (mcpState.recentCalls.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OrionSecondaryBackground,
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent AI Connector Commands",
                                style = MaterialTheme.typography.titleSmall,
                                color = OrionTextPrimary
                            )
                            TextButton(
                                onClick = onOpenAuditSheet,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("All Logs", style = MaterialTheme.typography.labelSmall, color = OrionPrimaryCyan)
                            }
                        }
                        mcpState.recentCalls.take(3).forEach { call ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${call.clientName} -> ${call.toolName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OrionTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = call.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OrionTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = call.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (call.status == "VERIFIED") OrionStatusVerified else OrionStatusError
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ScopeOptionChip(
    label: String,
    subtitle: String,
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) OrionElectricBlue.copy(alpha = 0.2f) else OrionElevatedSurface,
        border = BorderStroke(
            1.dp,
            if (selected) OrionPrimaryCyan else OrionGlassBorder
        ),
        modifier = modifier.height(62.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) OrionPrimaryCyan else OrionTextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = OrionTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) OrionPrimaryCyan else OrionTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ConnectorPresetCard(
    target: AiConnectorTarget,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = OrionSecondaryBackground,
        border = BorderStroke(1.dp, OrionGlassBorder),
        modifier = modifier.height(86.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = target.displayName,
                    tint = OrionPrimaryCyan,
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = OrionTextMuted,
                    modifier = Modifier.size(13.dp)
                )
            }
            Column {
                Text(
                    text = target.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = OrionTextPrimary,
                    maxLines = 1
                )
                Text(
                    text = "MCP Setup",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionPrimaryCyan,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PermissionReadinessChip(
    label: String,
    isReady: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPartial: Boolean = false
) {
    val accent = when {
        isReady -> OrionStatusVerified
        isPartial -> OrionPrimaryCyan
        else -> OrionTextMuted
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isReady) OrionStatusVerified.copy(alpha = 0.12f) else OrionSecondaryBackground,
        border = BorderStroke(
            1.dp,
            if (isReady) OrionStatusVerified.copy(alpha = 0.55f) else OrionGlassBorder
        ),
        modifier = modifier.height(58.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Default.CheckCircle else icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isReady) OrionTextPrimary else OrionTextSecondary,
                    maxLines = 1
                )
            }
            Text(
                text = when {
                    isReady -> "Active"
                    isPartial -> "Dock Orb"
                    else -> "Grant"
                },
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
