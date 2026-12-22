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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.StopScreenShare
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionIconGlassTile
import com.example.ui.components.OrionLiquidButton
import com.example.ui.components.OrionLiquidSecondaryButton
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrionDeviceVisionScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = LocalOrionIsDark.current
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()

    var settingsAccEnabled by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }
    var selectedElementDetail by remember { mutableStateOf<String?>(null) }
    var showPolicyControls by remember { mutableStateOf(false) }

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

    val colors = MaterialTheme.colorScheme
    val detectedElements = remember(accSnap.nodes, visionState.latestOcrText) {
        val nodeLabels = accSnap.nodes
            .filter { it.primaryLabel.isNotBlank() && !it.isPassword }
            .distinctBy { it.primaryLabel }
            .take(12)
        if (nodeLabels.isNotEmpty()) {
            nodeLabels.map { node ->
                val bounds = "[${node.boundsLeft},${node.boundsTop},${node.boundsRight},${node.boundsBottom}]"
                node.primaryLabel.take(26) to "${node.className.substringAfterLast('.')} • $bounds"
            }
        } else {
            visionState.latestOcrText
                .lineSequence()
                .map { it.trim() }
                .filter { it.length in 2..28 }
                .distinct()
                .take(8)
                .map { it to "OCR Text Region" }
                .toList()
        }
    }
    val hasAccessibilityNodes = accSnap.nodes.isNotEmpty()
    val elementCount = if (hasAccessibilityNodes) accSnap.nodes.size else detectedElements.size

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
                        text = "Screen",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onBackground
                    )
                    Text(
                        text = if (visionState.isLiveMediaProjectionActive) "Live capture active" else "Photo picker & accessibility",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshScreenObservation(requestVisualFrame = true) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("vision_refresh_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f))
                            .border(0.75.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh screen observation",
                            tint = colors.onBackground,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 1. LIVE SCREEN PREVIEW GLASS CARD
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = visionState.isLiveMediaProjectionActive,
                accentColor = OrionStatusVerified,
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "Live screen capture preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isDark) Color.Black.copy(alpha = 0.28f)
                                else Color.Black.copy(alpha = 0.04f)
                            )
                            .border(
                                0.75.dp,
                                if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f),
                                RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            OrionIconGlassTile(icon = Icons.Rounded.Visibility, size = 44.dp, cornerRadius = 14.dp)
                            Text(
                                text = if (visionState.lastScreenshotSuppressedForPrivacy) {
                                    "Preview paused on protected screen"
                                } else {
                                    "Authorize screen capture or import a screenshot"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!visionState.isLiveMediaProjectionActive) {
                        OrionLiquidButton(
                            onClick = {
                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                projectionLauncher.launch(mgr.createScreenCaptureIntent())
                            },
                            cornerRadius = 14.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vision_start_projection_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Authorize", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        OrionLiquidButton(
                            onClick = { viewModel.stopLiveMediaProjection() },
                            accentStart = Color(0xFFE11D48),
                            accentEnd = OrionStatusError,
                            cornerRadius = 14.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vision_stop_projection_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.StopScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    OrionLiquidSecondaryButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        cornerRadius = 14.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("vision_import_screenshot_button")
                    ) {
                        Icon(Icons.Rounded.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import", maxLines = 1, color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // 2. SCREEN ANALYSIS STATUS CARD
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = elementCount > 0,
                accentColor = OrionStatusVerified,
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val ready = elementCount > 0 || isAccessibilityEnabled
                    OrionIconGlassTile(
                        icon = if (elementCount > 0) Icons.Rounded.CheckCircle else Icons.Rounded.AccessibilityNew,
                        tint = if (ready) OrionStatusVerified else OrionStatusWarning,
                        size = 42.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                hasAccessibilityNodes -> "Accessibility Tree Ready"
                                elementCount > 0 -> "OCR Text Extracted"
                                isAccessibilityEnabled -> "Observer Ready"
                                else -> "Enable Accessibility Observer"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Text(
                            text = when {
                                hasAccessibilityNodes -> "$elementCount nodes • ${accSnap.activePackageName.substringAfterLast('.').ifBlank { "Current screen" }}"
                                elementCount > 0 -> "$elementCount OCR regions extracted"
                                else -> visionState.statusNotice.ifBlank { "Waiting for screen frame or UI hierarchy" }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (elementCount > 0) OrionStatusVerified else colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (elementCount > 0) {
                        OrionStatusBadge(text = "$elementCount", color = OrionStatusVerified)
                    }
                }
                if (!isAccessibilityEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OrionLiquidSecondaryButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        cornerRadius = 14.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vision_enable_accessibility_button")
                    ) {
                        Text("Open Accessibility Settings", color = OrionPrimaryCyan, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // 3. DETECTED ELEMENTS
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Text(
                    text = "Detected Elements",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (detectedElements.isEmpty()) {
                    Text(
                        text = "No UI elements detected yet. Tap Refresh or import a screenshot to extract on-screen controls and text.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        detectedElements.forEach { (label, detail) ->
                            val isSelected = selectedElementDetail == "$label\n$detail"
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when {
                                            isSelected && isDark -> Color(0xFFF4F5F7)
                                            isSelected -> Color(0xFF111318)
                                            isDark -> Color.White.copy(alpha = 0.06f)
                                            else -> Color.Black.copy(alpha = 0.045f)
                                        }
                                    )
                                    .border(
                                        0.75.dp,
                                        if (isSelected) Color.Transparent
                                        else if (isDark) Color.White.copy(alpha = 0.12f)
                                        else Color.Black.copy(alpha = 0.08f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        selectedElementDetail = if (isSelected) null else "$label\n$detail"
                                    }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) (if (isDark) Color(0xFF0A0B0E) else Color.White) else colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    selectedElementDetail?.let { info ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = info,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = colors.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = if (isDark) 0.28f else 0.05f))
                                .border(0.75.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        )
                    }
                }
            }

            // 4. COPY SANITIZED SCREEN CONTEXT
            OrionLiquidSecondaryButton(
                onClick = { viewModel.copyScreenContextToClipboard() },
                cornerRadius = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("vision_copy_context_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Copy screen context", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium), color = colors.onSurface)
            }

            // 5. Privacy & Retention Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OrionLiquidSecondaryButton(
                    onClick = { showPolicyControls = !showPolicyControls },
                    cornerRadius = 16.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Capture Policies", style = MaterialTheme.typography.labelSmall, color = colors.onSurface)
                }
                OrionLiquidSecondaryButton(
                    onClick = { viewModel.purgeTemporaryScreenshots() },
                    accentColor = OrionStatusWarning,
                    cornerRadius = 16.dp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vision_purge_temp_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = OrionStatusWarning, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Purge Temp", style = MaterialTheme.typography.labelSmall, color = OrionStatusWarning)
                }
            }

            AnimatedVisibility(visible = showPolicyControls) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Text(
                        text = "Capture Mode",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ObservationCaptureMode.entries.forEach { mode ->
                            LiquidSelectablePill(
                                label = mode.label,
                                selected = visionState.observationMode == mode,
                                accent = OrionPrimaryCyan,
                                onClick = { viewModel.updateObservationPolicies(mode, visionState.retentionPolicy) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Screenshot Retention",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScreenshotRetentionPolicy.entries.forEach { policy ->
                            LiquidSelectablePill(
                                label = policy.label,
                                selected = visionState.retentionPolicy == policy,
                                accent = OrionSecondaryViolet,
                                onClick = { viewModel.updateObservationPolicies(visionState.observationMode, policy) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
