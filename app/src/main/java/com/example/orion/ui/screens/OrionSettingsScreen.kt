package com.example.orion.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.ui.OrionAgentViewModel
import com.example.overlay.OrionOverlayService
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

/**
 * Tab 5 — Settings (AI Providers with OpenAI Primary, Conversation Ownership Mode,
 * Encrypted Credential Vault, Official Android Permission Manager & Session Termination).
 */
@Composable
fun OrionSettingsScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val accSnap by viewModel.accessibilitySnapshot.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val configuredProviders by viewModel.configuredProviders.collectAsStateWithLifecycle()

    var settingsAccEnabled by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }
    var canDrawOverlay by remember {
        mutableStateOf(OrionOverlayService.canDrawOverlays(context))
    }
    var hasNotificationPerm by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                settingsAccEnabled = OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
                canDrawOverlay = OrionOverlayService.canDrawOverlays(context)
                hasNotificationPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                viewModel.refreshScreenObservation(requestVisualFrame = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityEnabled = accSnap.isConnected || settingsAccEnabled

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPerm = granted
    }

    var selectedProviderId by remember(prefs.reasoningProviderId) { mutableStateOf(prefs.reasoningProviderId) }
    var modelIdInput by remember(prefs.reasoningModelId) { mutableStateOf(prefs.reasoningModelId) }
    var endpointUrlInput by remember(prefs.reasoningEndpointUrl) { mutableStateOf(prefs.reasoningEndpointUrl) }
    var ownershipMode by remember(prefs.conversationOwnershipMode) {
        mutableStateOf(
            runCatching { ConversationOwnershipMode.valueOf(prefs.conversationOwnershipMode) }
                .getOrDefault(ConversationOwnershipMode.PROVIDER_API_MANAGED)
        )
    }
    var enableStreaming by remember(prefs.enableStreamingResponses) { mutableStateOf(prefs.enableStreamingResponses) }
    var apiKeyInput by remember(selectedProviderId) { mutableStateOf("") }

    var colabUrlInput by remember(prefs.colabNotebookUrl) { mutableStateOf(prefs.colabNotebookUrl) }
    var spikeDriveInput by remember(prefs.spikeDriveRootPath) { mutableStateOf(prefs.spikeDriveRootPath) }
    var retryLimitSlider by remember(prefs.maxRetryLimit) { mutableFloatStateOf(prefs.maxRetryLimit.toFloat()) }
    var preserveWeightsLock by remember(prefs.preserveOriginalWeightsLock) {
        mutableStateOf(prefs.preserveOriginalWeightsLock)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Text(
                    text = "Provider, Permissions & Security",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = OrionTextPrimary
                )
                Text(
                    text = "ChatGPT/OpenAI primary adapter, official Android permission controls, and zero-plaintext Keystore security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
        }

        // 1. AI PROVIDER ADAPTER & CONVERSATION OWNERSHIP (Sections 2, 3, 4)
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
                        Icon(Icons.Default.Key, contentDescription = null, tint = OrionSecondaryViolet, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("AI Provider & Keystore Vault", style = MaterialTheme.typography.titleMedium, color = OrionTextPrimary)
                    }
                    OrionStatusBadge(
                        text = if (configuredProviders.contains(selectedProviderId)) "KEY ENCRYPTED" else "NO KEY",
                        color = if (configuredProviders.contains(selectedProviderId)) OrionStatusVerified else OrionStatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "ORION never silently switches providers and encrypts API keys with AndroidKeyStore AES-256-GCM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    viewModel.providerTypes.forEach { preset ->
                        FilterChip(
                            selected = selectedProviderId == preset.id,
                            onClick = {
                                selectedProviderId = preset.id
                                modelIdInput = preset.defaultModel
                                endpointUrlInput = preset.defaultEndpoint
                                apiKeyInput = ""
                            },
                            label = { Text(preset.displayName) },
                            modifier = Modifier.testTag("provider_chip_${preset.id}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Conversation History Ownership Mode",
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
                    ConversationOwnershipMode.entries.forEach { mode ->
                        FilterChip(
                            selected = ownershipMode == mode,
                            onClick = { ownershipMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("ownership_mode_${mode.name}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = ownershipMode.transparencyNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = modelIdInput,
                    onValueChange = { modelIdInput = it },
                    label = { Text("Model ID (e.g. gpt-4o, gemini-2.5-flash)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_model_id_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = endpointUrlInput,
                    onValueChange = { endpointUrlInput = it },
                    label = { Text("Provider Endpoint URL (OpenAI Responses API / Gemini / Local)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_endpoint_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = {
                        Text("API Key (Stored: ${viewModel.credentialVault.getMaskedApiKey(selectedProviderId)})")
                    },
                    placeholder = { Text("Enter API key (leave blank to keep existing)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_api_key_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Streaming Responses", style = MaterialTheme.typography.bodyMedium, color = OrionTextPrimary)
                        Text("Streams OpenAI Responses SSE deltas live on the Bridge screen.", style = MaterialTheme.typography.bodySmall, color = OrionTextSecondary)
                    }
                    Switch(checked = enableStreaming, onCheckedChange = { enableStreaming = it })
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            viewModel.saveProviderConfig(
                                providerId = selectedProviderId,
                                modelId = modelIdInput,
                                endpointUrl = endpointUrlInput,
                                apiKeyInput = apiKeyInput,
                                ownershipMode = ownershipMode,
                                enableStreaming = enableStreaming
                            )
                            apiKeyInput = ""
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_provider_config_button")
                    ) {
                        Text("Save Provider")
                    }

                    if (configuredProviders.contains(selectedProviderId)) {
                        OutlinedButton(
                            onClick = { viewModel.clearProviderApiKey(selectedProviderId) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OrionStatusError)
                        ) {
                            Text("Clear Key", color = OrionStatusError)
                        }
                    }
                }
            }
        }

        // 2. ANDROID PERMISSION MANAGER & SESSION TERMINATION (Section 13)
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Permissions & Session Controls", style = MaterialTheme.typography.titleMedium, color = OrionTextPrimary)
                }
                Spacer(modifier = Modifier.height(10.dp))

                PermissionRowItem(
                    icon = Icons.Default.AccessibilityNew,
                    title = "Accessibility Automation Service",
                    subtitle = "Inspect UI nodes and execute verified taps, long-press, scroll, and paste actions.",
                    granted = isAccessibilityEnabled,
                    actionLabel = if (isAccessibilityEnabled) "Revoke / Manage" else "Enable",
                    onAction = {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    testTag = "perm_accessibility_button"
                )

                Spacer(modifier = Modifier.height(8.dp))

                PermissionRowItem(
                    icon = Icons.Default.BubbleChart,
                    title = "Floating Overlay Emergency Stop",
                    subtitle = if (overlayState.isRunning) "Floating orb active over Colab." else "Quick Pause & Emergency Stop over other apps.",
                    granted = canDrawOverlay,
                    actionLabel = when {
                        !canDrawOverlay -> "Grant"
                        overlayState.isRunning -> "Stop Orb"
                        else -> "Launch Orb"
                    },
                    onAction = {
                        if (!canDrawOverlay) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            runCatching { context.startActivity(intent) }
                        } else if (overlayState.isRunning) {
                            OrionOverlayService.stopOverlay(context)
                        } else {
                            OrionOverlayService.startOverlay(context)
                        }
                    },
                    testTag = "perm_overlay_button"
                )

                Spacer(modifier = Modifier.height(8.dp))

                PermissionRowItem(
                    icon = Icons.Default.Notifications,
                    title = "Foreground Capture & Task Notifications",
                    subtitle = "Shows persistent indicator whenever screen capture or automation is active.",
                    granted = hasNotificationPerm,
                    actionLabel = if (hasNotificationPerm) "Granted" else "Allow",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPerm) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    testTag = "perm_notifications_button"
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.terminateActiveSession() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionStatusError),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminate_session_button")
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = null, tint = OrionStatusError, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Terminate Session", color = OrionStatusError, maxLines = 1)
                    }

                    if (visionState.isLiveMediaProjectionActive) {
                        OutlinedButton(
                            onClick = { viewModel.stopLiveMediaProjection() },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, OrionStatusWarning),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Stop Screen Share", color = OrionStatusWarning, maxLines = 1)
                        }
                    }
                }
            }
        }

        // 3. GOOGLE COLAB & SPIKE SAFETY CONFIGURATION
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Memory, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Google Colab & SPIKE Safety", style = MaterialTheme.typography.titleMedium, color = OrionTextPrimary)
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = colabUrlInput,
                    onValueChange = { colabUrlInput = it },
                    label = { Text("Google Colab Notebook URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spike_colab_url_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = spikeDriveInput,
                    onValueChange = { spikeDriveInput = it },
                    label = { Text("SPIKE Google Drive Root Path") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spike_drive_path_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Bounded Retry Limit: ${retryLimitSlider.toInt()} attempts per step",
                    style = MaterialTheme.typography.labelMedium,
                    color = OrionTextSecondary
                )
                Slider(
                    value = retryLimitSlider,
                    onValueChange = { retryLimitSlider = it },
                    valueRange = 1f..6f,
                    steps = 4,
                    colors = SliderDefaults.colors(
                        thumbColor = OrionPrimaryCyan,
                        activeTrackColor = OrionElectricBlue
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = OrionStatusVerified, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Protect Original SPIKE Weights", style = MaterialTheme.typography.bodyMedium, color = OrionTextPrimary)
                            Text("Refuse overwriting original teacher weights or existing checkpoints.", style = MaterialTheme.typography.bodySmall, color = OrionTextSecondary)
                        }
                    }
                    Switch(checked = preserveWeightsLock, onCheckedChange = { preserveWeightsLock = it })
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        viewModel.saveSpikeSettings(
                            colabUrl = colabUrlInput,
                            driveRoot = spikeDriveInput,
                            maxRetries = retryLimitSlider.toInt(),
                            preserveWeightsLock = preserveWeightsLock
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_spike_config_button")
                ) {
                    Text("Save Colab & Safety Settings")
                }
            }
        }
    }
}

@Composable
private fun PermissionRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OrionElevatedSurface,
        border = BorderStroke(1.dp, if (granted) OrionStatusVerified.copy(alpha = 0.35f) else OrionGlassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) OrionStatusVerified else OrionStatusWarning,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.labelLarge, color = OrionTextPrimary)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = OrionTextSecondary)
            }
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (granted) OrionStatusVerified else OrionPrimaryCyan),
                modifier = Modifier.testTag(testTag)
            ) {
                Text(
                    text = actionLabel,
                    color = if (granted) OrionStatusVerified else OrionPrimaryCyan,
                    maxLines = 1
                )
            }
        }
    }
}
