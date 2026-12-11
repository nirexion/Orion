package com.example.orion.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.AgentLoopPhase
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrionMinimalLauncherScreen(
    viewModel: OrionAgentViewModel,
    onOpenVaultSheet: () -> Unit,
    onOpenAuditSheet: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val bridgeSession by viewModel.bridgeSessionState.collectAsStateWithLifecycle()
    val cmdState by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val accessibility by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val objectiveInput by viewModel.missionInputText.collectAsStateWithLifecycle()
    val configuredProviders by viewModel.configuredProviders.collectAsStateWithLifecycle()

    var colabUrlText by remember(prefs.colabNotebookUrl) {
        mutableStateOf(prefs.colabNotebookUrl)
    }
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

    val hasApiKey = configuredProviders.contains("OPENAI") || viewModel.hasOpenAiApiKey()
    val previewBitmap = remember(visionState.latestPreviewJpegBytes) {
        visionState.latestPreviewJpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    val isLoopActive = cmdState.phase in setOf(
        AgentLoopPhase.OBSERVING,
        AgentLoopPhase.UNDERSTANDING,
        AgentLoopPhase.PLANNING,
        AgentLoopPhase.ACTING,
        AgentLoopPhase.VERIFYING,
        AgentLoopPhase.RECOVERING
    )

    val serverPointer = bridgeSession.lastProviderResponseId?.ifBlank { null }
        ?: bridgeSession.providerConversationId?.ifBlank { null }
        ?: "New Thread"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OrionBackground)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            OrionAmbientGlowBlue.copy(alpha = 0.34f),
                            OrionBackground.copy(alpha = 0f)
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.5f, size.height * 0.22f)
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
            // 1. Minimal Top Bar: Brand Identity + OpenAI Server-History Pill + Audit & Vault Icons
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
                            color = OrionElectricBlue.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = prefs.reasoningModelId.ifBlank { "gpt-4o" },
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDone,
                            contentDescription = "OpenAI Server-Side History",
                            tint = OrionStatusVerified,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "OpenAI history only • $serverPointer",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                            contentDescription = "Operational Audit Log",
                            tint = OrionTextSecondary
                        )
                    }
                    IconButton(
                        onClick = onOpenVaultSheet,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("open_vault_sheet_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "OpenAI Vault and Settings",
                            tint = if (hasApiKey) OrionPrimaryCyan else OrionStatusWarning
                        )
                    }
                }
            }

            // 2. Hero Bridge Orb + Live Status Core
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OrionEnergyOrb(
                    state = orbState,
                    size = 136.dp,
                    onClick = {
                        if (hasApiKey) {
                            viewModel.observeAndSendToSelectedAi()
                        } else {
                            onOpenVaultSheet()
                        }
                    },
                    modifier = Modifier.testTag("launcher_status_orb")
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = cmdState.phase.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = when {
                        cmdState.pendingApproval != null -> OrionStatusWarning
                        isLoopActive -> OrionStatusVerified
                        cmdState.phase == AgentLoopPhase.FAILED ||
                            cmdState.phase == AgentLoopPhase.UNSUPPORTED_BLOCKED -> OrionStatusError
                        else -> OrionTextPrimary
                    }
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = cmdState.aiReasoningSummary.ifBlank {
                        "OpenAI sees your authorized screen and runs verified actions inside Google Colab."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }

            // 3. Contextual Safety Approval Gate (if paused awaiting approval)
            AnimatedVisibility(visible = cmdState.pendingApproval != null) {
                val pending = cmdState.pendingApproval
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
                                    contentDescription = "Approval Required",
                                    tint = OrionStatusWarning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Approve Action: ${pending.stepTitle}",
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
                                    onClick = { viewModel.respondToApproval(true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = OrionStatusVerified,
                                        contentColor = Color(0xFF032117)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("approve_pending_action_button")
                                ) {
                                    Text("Approve Step")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.respondToApproval(false) },
                                    border = BorderStroke(1.dp, OrionStatusError),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusError),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("deny_pending_action_button")
                                ) {
                                    Text("Deny")
                                }
                            }
                        }
                    }
                }
            }

            // 4. OpenAI Key Callout (only shown if API key is missing)
            AnimatedVisibility(visible = !hasApiKey) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OrionStatusWarning.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenVaultSheet() }
                        .testTag("configure_openai_key_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = "OpenAI Key Required",
                            tint = OrionStatusWarning,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connect OpenAI API Key",
                                style = MaterialTheme.typography.titleSmall,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = "Stored in Android Keystore. Conversations live on OpenAI only.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                        Text(
                            text = "Set",
                            style = MaterialTheme.typography.labelLarge,
                            color = OrionStatusWarning
                        )
                    }
                }
            }

            // 5. Three 1-Tap Android Permission Readiness Chips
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
                    label = "Overlay",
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

            // 6. Compact Live Vision Strip (Authorized Preview + Privacy Auto-Pause Status)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OrionSecondaryBackground,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 62.dp, height = 74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(OrionElevatedSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null && !visionState.lastScreenshotSuppressedForPrivacy) {
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "Live Authorized Screen Frame",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = if (visionState.lastScreenshotSuppressedForPrivacy) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.AutoMirrored.Filled.ScreenShare
                                },
                                contentDescription = "Vision Standby",
                                tint = if (visionState.lastScreenshotSuppressedForPrivacy) {
                                    OrionStatusWarning
                                } else {
                                    OrionTextMuted
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (visionState.lastScreenshotSuppressedForPrivacy) {
                                "Privacy Shield Active"
                            } else if (visionState.isLiveMediaProjectionActive) {
                                "Live Vision • ${visionState.observationMode.label}"
                            } else {
                                "Screen Vision Standby"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = visionState.statusNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Retention: ${visionState.retentionPolicy.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { viewModel.observeAndSendToSelectedAi() },
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("send_screen_to_openai_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send Screen to OpenAI",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (visionState.hasActiveTemporaryScreenshot) {
                            IconButton(
                                onClick = { viewModel.purgeTemporaryScreenshots() },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("purge_temp_vision_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = "Purge Temporary Screenshot",
                                    tint = OrionTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 7. Google Colab Notebook URL + Objective Composer + Primary Floating Bridge CTA
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = OrionSecondaryBackground,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = colabUrlText,
                        onValueChange = { colabUrlText = it },
                        label = { Text("Google Colab Notebook URL") },
                        placeholder = { Text("https://colab.research.google.com/") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrionPrimaryCyan,
                            unfocusedBorderColor = OrionGlassBorder,
                            focusedTextColor = OrionTextPrimary,
                            unfocusedTextColor = OrionTextPrimary,
                            focusedLabelColor = OrionPrimaryCyan,
                            unfocusedLabelColor = OrionTextSecondary,
                            cursorColor = OrionPrimaryCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("colab_url_input")
                    )

                    OutlinedTextField(
                        value = objectiveInput,
                        onValueChange = { viewModel.updateMissionInput(it) },
                        label = { Text("What should OpenAI do in Colab?") },
                        placeholder = { Text("e.g., Connect GPU runtime, inspect traceback, and fix the cell…") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrionPrimaryCyan,
                            unfocusedBorderColor = OrionGlassBorder,
                            focusedTextColor = OrionTextPrimary,
                            unfocusedTextColor = OrionTextPrimary,
                            focusedLabelColor = OrionPrimaryCyan,
                            unfocusedLabelColor = OrionTextSecondary,
                            cursorColor = OrionPrimaryCyan
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("objective_input")
                    )

                    // Quick Colab Starter Chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickStarterChip(
                            label = "Connect GPU & Inspect",
                            onClick = {
                                viewModel.updateMissionInput(
                                    "Connect the Google Colab runtime, verify GPU/RAM availability, and summarize the open notebook state."
                                )
                            }
                        )
                        QuickStarterChip(
                            label = "Run Test Cell",
                            onClick = {
                                viewModel.updateMissionInput(
                                    "Add a harmless Python cell printing ORION_COLAB_VERIFY_OK, run it, and verify the output."
                                )
                            }
                        )
                        QuickStarterChip(
                            label = "Fix Python Error",
                            onClick = {
                                viewModel.updateMissionInput(
                                    "Inspect the latest Python traceback on screen in Google Colab, diagnose the root cause, and fix it safely."
                                )
                            }
                        )
                    }

                    // Primary CTA: Launch Floating Bridge & Open Google Colab
                    Button(
                        onClick = {
                            viewModel.launchFloatingBridgeAndOpenColab(
                                colabUrlInput = colabUrlText,
                                objectiveInput = objectiveInput,
                                startLoopImmediately = objectiveInput.isNotBlank()
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 15.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("launch_floating_bridge_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RocketLaunch,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (objectiveInput.isNotBlank()) {
                                "Launch Floating Bridge & Run"
                            } else {
                                "Launch Floating Bridge Over Colab"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    // Active Loop Controls (Pause/Resume + Emergency Stop) or Secondary Dock-Only Control
                    if (isLoopActive || cmdState.isPaused) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.togglePauseResume() },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, OrionStatusWarning),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusWarning),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pause_resume_loop_button")
                            ) {
                                Icon(
                                    imageVector = if (cmdState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (cmdState.isPaused) "Resume" else "Pause")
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
                                    .testTag("emergency_stop_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.StopCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("STOP")
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { viewModel.toggleFloatingOverlay() },
                                modifier = Modifier.testTag("toggle_floating_orb_button")
                            ) {
                                Text(
                                    text = if (overlayState.isRunning) "Hide Floating Orb" else "Dock Floating Orb Only",
                                    color = OrionPrimaryCyan
                                )
                            }
                            TextButton(
                                onClick = { viewModel.startNewOpenAiServerThread() },
                                modifier = Modifier.testTag("new_openai_thread_button")
                            ) {
                                Text(
                                    text = "New OpenAI Thread",
                                    color = OrionTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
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
                    isPartial -> "Tap to dock"
                    else -> "Grant"
                },
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun QuickStarterChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = OrionElevatedSurface,
        border = BorderStroke(1.dp, OrionGlassBorder)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = OrionTextPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
