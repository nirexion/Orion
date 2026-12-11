package com.example.orion.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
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
 * Tab 2 — Vision (Live Authorized Screen Observation, Capture Modes, Retention Policies & UI Node Tree)
 */
@Composable
fun OrionVisionScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    var settingsAccEnabled by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settingsAccEnabled = OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
                viewModel.refreshScreenObservation(requestVisualFrame = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityEnabled = accSnap.isConnected || settingsAccEnabled
    val previewBitmap = remember(visionState.latestPreviewJpegBytes) {
        visionState.latestPreviewJpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startLiveMediaProjection(result.resultCode, data)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeImportedScreenshot(uri)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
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
                        text = "Live Screen Vision",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = OrionTextPrimary
                    )
                    Text(
                        text = "Explicit MediaProjection + Accessibility UI Tree + ML Kit OCR",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshScreenObservation(requestVisualFrame = true) },
                    modifier = Modifier.testTag("vision_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Capture screen frame", tint = OrionPrimaryCyan)
                }
            }
        }

        // 1. LIVE AUTHORIZED SCREEN CAPTURE & PREVIEW
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = visionState.isLiveMediaProjectionActive,
                cornerRadius = 20.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MediaProjection Screen Observer",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                    OrionStatusBadge(
                        text = if (visionState.isLiveMediaProjectionActive) "AUTHORIZED" else "STANDBY",
                        color = if (visionState.isLiveMediaProjectionActive) OrionStatusVerified else OrionPrimaryCyan
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = visionState.statusNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                if (previewBitmap != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "Authorized live screen preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(OrionBackground)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!visionState.isLiveMediaProjectionActive) {
                        Button(
                            onClick = {
                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                projectionLauncher.launch(mgr.createScreenCaptureIntent())
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionElectricBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vision_start_projection_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Authorize Capture", maxLines = 1)
                        }
                    } else {
                        Button(
                            onClick = { viewModel.stopLiveMediaProjection() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusError,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vision_stop_projection_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.StopScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Capture", maxLines = 1)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vision_import_screenshot_button")
                    ) {
                        Icon(Icons.Default.ImageSearch, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import Frame", color = OrionTextPrimary, maxLines = 1)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.observeAndSendToSelectedAi() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionSecondaryViolet,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vision_send_to_ai_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Frame to AI", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { viewModel.purgeTemporaryScreenshots() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vision_purge_temp_button")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = OrionStatusWarning, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Purge Temp", color = OrionTextPrimary, maxLines = 1)
                    }
                }

                if (visionState.latestOcrText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrionBackground,
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "OCR Excerpt • Hash ${visionState.screenStateSignature}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = visionState.latestOcrText.take(650),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = OrionTextPrimary
                            )
                        }
                    }
                }
            }
        }

        // 2. OBSERVATION MODE & TEMPORARY RETENTION CONTROLS (Section 5)
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Text(
                    text = "Observation Mode & Privacy Retention",
                    style = MaterialTheme.typography.titleMedium,
                    color = OrionTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = visionState.observationMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObservationCaptureMode.entries.forEach { mode ->
                        FilterChip(
                            selected = visionState.observationMode == mode,
                            onClick = { viewModel.updateObservationPolicies(mode, visionState.retentionPolicy) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("obs_mode_${mode.code}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Temporary Screenshot Retention Policy:",
                    style = MaterialTheme.typography.labelMedium,
                    color = OrionTextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScreenshotRetentionPolicy.entries.forEach { policy ->
                        FilterChip(
                            selected = visionState.retentionPolicy == policy,
                            onClick = { viewModel.updateObservationPolicies(visionState.observationMode, policy) },
                            label = { Text(policy.label) },
                            modifier = Modifier.testTag("ret_policy_${policy.code}")
                        )
                    }
                }
            }
        }

        // 3. ACCESSIBILITY UI HIERARCHY INSPECTOR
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
                            imageVector = Icons.Default.AccessibilityNew,
                            contentDescription = null,
                            tint = if (isAccessibilityEnabled) OrionStatusVerified else OrionStatusWarning,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Accessibility UI Hierarchy",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                    }
                    OrionStatusBadge(
                        text = if (accSnap.isConnected) "BOUND" else "OFFLINE",
                        color = if (accSnap.isConnected) OrionStatusVerified else OrionStatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (accSnap.isConnected) {
                        "Package: ${accSnap.activePackageName.ifBlank { "Idle" }} • ${accSnap.nodes.size} nodes (${accSnap.interactiveNodesCount} controls) • Hash ${accSnap.hierarchyHash}"
                    } else {
                        "Enable ORION Accessibility Service in Android Settings to inspect live UI hierarchies across Colab, Drive, and other apps."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                if (!isAccessibilityEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("vision_enable_accessibility_button")
                    ) {
                        Text("Open Accessibility Settings")
                    }
                }
            }
        }

        if (accSnap.nodes.isNotEmpty()) {
            items(accSnap.nodes.take(30), key = { "${it.index}_${it.boundsLeft}_${it.boundsTop}" }) { node ->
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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = node.primaryLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = OrionTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            val flags = buildList {
                                if (node.isClickable) add("CLICK")
                                if (node.isEditable) add("EDIT")
                                if (node.isScrollable) add("SCROLL")
                                if (node.isPassword) add("REDACTED")
                            }.joinToString(" • ").ifBlank { "TEXT" }
                            Text(
                                text = flags,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (node.isPassword) OrionStatusWarning else OrionPrimaryCyan
                            )
                        }
                        Text(
                            text = "${node.className.substringAfterLast('.')} • [${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}] ${node.viewIdResourceName}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = OrionTextMuted
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tab 4 — Activity (Operational Logs, Recovery Checkpoints & Zero Local Chat History Policy)
 */
@Composable
fun OrionActivityScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val logs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val filter by viewModel.activityFilter.collectAsStateWithLifecycle()
    val memories by viewModel.memoryFacts.collectAsStateWithLifecycle()

    var showAddMemory by remember { mutableStateOf(false) }
    var memTitle by remember { mutableStateOf("") }
    var memContent by remember { mutableStateOf("") }

    val filters = listOf("ALL", "AI", "OBSERVE", "ACT", "VERIFIED", "UNSUPPORTED", "RECOVERY")
    val filteredLogs = remember(logs, filter) {
        if (filter == "ALL") logs else logs.filter {
            it.eventType.contains(filter, ignoreCase = true) ||
                it.componentName.contains(filter, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Text(
                    text = "Operational Logs & Recovery",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = OrionTextPrimary
                )
                Text(
                    text = "Audit trail of screen observations, validated actions, verification diffs, and recovery checkpoints.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
        }

        // Zero Local Chat History Policy Badge (Section 2)
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionElevatedSurface,
                border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = OrionStatusVerified, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Provider-Owned History Enforced: Room stores ONLY operational task checkpoints & audit logs — zero local chatbot transcripts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { viewModel.setActivityFilter(f) },
                        label = { Text(f) },
                        modifier = Modifier.testTag("activity_filter_$f")
                    )
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 18.dp
                ) {
                    Text(
                        text = "No operational events match filter '$filter'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
            }
        } else {
            items(filteredLogs.take(60), key = { it.id }) { log ->
                val timeFmt = SimpleDateFormat("MMM dd HH:mm:ss", Locale.US).format(Date(log.timestamp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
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
                                text = "Step ${log.stepOrder} • ${log.componentName} (${log.eventType})",
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    log.eventType.contains("UNSUPPORTED") || log.eventType.contains("ERROR") -> OrionStatusError
                                    log.eventType.contains("VERIFIED") -> OrionStatusVerified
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
                        if (log.evidencePayload.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = log.evidencePayload,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = OrionTextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Operational Guardrails & Recovery Rules
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = OrionSecondaryViolet, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "OPERATIONAL GUARDRAILS (${memories.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionTextSecondary
                    )
                }
                OutlinedButton(
                    onClick = { showAddMemory = !showAddMemory },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.testTag("toggle_add_memory_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Rule", color = OrionTextPrimary)
                }
            }
        }

        if (showAddMemory) {
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 18.dp
                ) {
                    OutlinedTextField(
                        value = memTitle,
                        onValueChange = { memTitle = it },
                        label = { Text("Rule Title") },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrionPrimaryCyan,
                            unfocusedBorderColor = OrionGlassBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = memContent,
                        onValueChange = { memContent = it },
                        label = { Text("Safety or Recovery Instruction") },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrionPrimaryCyan,
                            unfocusedBorderColor = OrionGlassBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            viewModel.addManualMemoryNote(memTitle, memContent)
                            memTitle = ""
                            memContent = ""
                            showAddMemory = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Operational Rule")
                    }
                }
            }
        }

        items(memories, key = { it.id }) { fact ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionElevatedSurface,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = fact.title, style = MaterialTheme.typography.labelLarge, color = OrionTextPrimary)
                        Text(text = fact.content, style = MaterialTheme.typography.bodySmall, color = OrionTextSecondary)
                    }
                    IconButton(onClick = { viewModel.deleteMemoryFact(fact.id) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete rule", tint = OrionTextMuted)
                    }
                }
            }
        }
    }
}
