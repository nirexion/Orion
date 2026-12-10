package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overlay.OrionOverlayService
import com.example.ui.OrionSection
import com.example.ui.OrionViewModel
import com.example.ui.components.OrionCapabilityChip
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

@Composable
fun OrionRootWorkspace(
    viewModel: OrionViewModel
) {
    val currentSection by viewModel.currentSection.collectAsStateWithLifecycle()
    val toastMessage by viewModel.statusToastMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Mandatory BackHandler for secondary sections returning to HOME
    BackHandler(enabled = currentSection != OrionSection.HOME) {
        viewModel.navigateToSection(OrionSection.HOME)
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToastMessage()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OrionBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val isExpandedScreen = maxWidth >= 640.dp

        Scaffold(
            containerColor = OrionBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!isExpandedScreen) {
                    OrionBottomNavigationBar(
                        currentSection = currentSection,
                        onSelectSection = { viewModel.navigateToSection(it) }
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpandedScreen) {
                    OrionSideNavigationRail(
                        currentSection = currentSection,
                        onSelectSection = { viewModel.navigateToSection(it) }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    when (currentSection) {
                        OrionSection.HOME -> HomeWorkspaceScreen(viewModel = viewModel)
                        OrionSection.AGENT -> AgentRuntimeScreen(viewModel = viewModel)
                        OrionSection.MODELS -> ModelsCatalogScreen(viewModel = viewModel)
                        OrionSection.VISION -> VisionPerceptionScreen(viewModel = viewModel)
                        OrionSection.MEMORY -> MemoryVaultScreen(viewModel = viewModel)
                        OrionSection.SETTINGS -> SettingsAndSecurityScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

private fun sectionIcon(section: OrionSection): ImageVector = when (section) {
    OrionSection.HOME -> Icons.Default.Home
    OrionSection.AGENT -> Icons.Default.Psychology
    OrionSection.MODELS -> Icons.Default.Memory
    OrionSection.VISION -> Icons.Default.Visibility
    OrionSection.MEMORY -> Icons.Default.Storage
    OrionSection.SETTINGS -> Icons.Default.Settings
}

@Composable
private fun OrionBottomNavigationBar(
    currentSection: OrionSection,
    onSelectSection: (OrionSection) -> Unit
) {
    NavigationBar(
        containerColor = OrionSecondaryBackground.copy(alpha = 0.96f),
        contentColor = OrionTextPrimary,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        OrionSection.entries.forEach { section ->
            val selected = section == currentSection
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectSection(section) },
                icon = {
                    Icon(
                        imageVector = sectionIcon(section),
                        contentDescription = section.label
                    )
                },
                label = {
                    Text(
                        text = section.label,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = OrionPrimaryCyan,
                    selectedTextColor = OrionPrimaryCyan,
                    indicatorColor = OrionPrimaryCyan.copy(alpha = 0.16f),
                    unselectedIconColor = OrionTextSecondary,
                    unselectedTextColor = OrionTextSecondary
                ),
                modifier = Modifier.testTag("nav_tab_${section.route}")
            )
        }
    }
}

@Composable
private fun OrionSideNavigationRail(
    currentSection: OrionSection,
    onSelectSection: (OrionSection) -> Unit
) {
    NavigationRail(
        containerColor = OrionSecondaryBackground.copy(alpha = 0.96f),
        contentColor = OrionTextPrimary,
        header = {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = "Orion",
                tint = OrionPrimaryCyan,
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(28.dp)
            )
        }
    ) {
        OrionSection.entries.forEach { section ->
            val selected = section == currentSection
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectSection(section) },
                icon = {
                    Icon(
                        imageVector = sectionIcon(section),
                        contentDescription = section.label
                    )
                },
                label = {
                    Text(
                        text = section.label,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = OrionPrimaryCyan,
                    selectedTextColor = OrionPrimaryCyan,
                    indicatorColor = OrionPrimaryCyan.copy(alpha = 0.16f),
                    unselectedIconColor = OrionTextSecondary,
                    unselectedTextColor = OrionTextSecondary
                ),
                modifier = Modifier.testTag("nav_rail_${section.route}")
            )
        }
    }
}

@Composable
fun SettingsAndSecurityScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val canDrawOverlay = OrionOverlayService.canDrawOverlays(context)

    var backendUrlInput by remember(prefs.backendGatewayUrl) {
        mutableStateOf(prefs.backendGatewayUrl)
    }
    var cloudSyncToggle by remember(prefs.optionalCloudSyncEnabled) {
        mutableStateOf(prefs.optionalCloudSyncEnabled)
    }
    var speechRateSlider by remember(prefs.voiceSpeechRate) {
        mutableFloatStateOf(prefs.voiceSpeechRate)
    }
    var voicePitchSlider by remember(prefs.voicePitch) {
        mutableFloatStateOf(prefs.voicePitch)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 1. FLOATING ORION ASSISTANT (WindowManager TYPE_APPLICATION_OVERLAY)
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = overlayState.isRunning,
                cornerRadius = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.BubbleChart,
                            contentDescription = null,
                            tint = OrionPrimaryCyan
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "FLOATING ORION OVERLAY ASSISTANT",
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = "WindowManager • TYPE_APPLICATION_OVERLAY",
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                    OrionStatusBadge(
                        text = if (overlayState.isRunning) "ACTIVE" else if (canDrawOverlay) "PERMISSION GRANTED" else "PERMISSION REQUIRED",
                        color = if (overlayState.isRunning || canDrawOverlay) OrionStatusVerified else OrionStatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Provides a draggable collapsed Orion energy orb and expandable translucent mini-chat over other apps. Never records screen or interacts with third-party apps without explicit consent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!canDrawOverlay) {
                        Button(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                runCatching { context.startActivity(intent) }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusWarning,
                                contentColor = Color(0xFF031421)
                            ),
                            modifier = Modifier.testTag("request_overlay_permission_button")
                        ) {
                            Text("Grant Overlay Permission")
                        }
                    } else if (!overlayState.isRunning) {
                        Button(
                            onClick = { OrionOverlayService.startOverlay(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionPrimaryCyan,
                                contentColor = Color(0xFF031421)
                            ),
                            modifier = Modifier.testTag("start_floating_overlay_button")
                        ) {
                            Text("Launch Floating Orion Orb")
                        }
                    } else {
                        Button(
                            onClick = { OrionOverlayService.stopOverlay(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusError,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("stop_floating_overlay_button")
                        ) {
                            Text("Close Floating Orion Orb")
                        }
                    }
                }
            }
        }

        // 2. ARTEMIS ACTION SAFETY & PERMISSION POLICY
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = OrionStatusVerified
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "AGENT ACTION SAFETY & CONFIRMATION POLICY",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                val policies = listOf(
                    Triple(
                        "AUTO_SAFE_CONFIRM_SENSITIVE",
                        "Auto-Run Safe Intents & Confirm Sensitive Actions (Recommended)",
                        "Runs read-only/search/URL/clipboard intents automatically; pauses for user approval before sharing, timers, or settings."
                    ),
                    Triple(
                        "CONFIRM_ALL",
                        "Require Manual Approval Before Every Step",
                        "Gates every single agent action behind an inline confirmation card."
                    ),
                    Triple(
                        "DRY_RUN",
                        "Dry-Run Simulation & Schema Validation Only",
                        "Validates structured action payloads and intent resolution without launching external activities."
                    )
                )

                policies.forEach { (code, title, desc) ->
                    val selected = prefs.safetyPolicy == code
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) OrionPrimaryCyan.copy(alpha = 0.14f) else OrionSecondaryBackground,
                        border = BorderStroke(1.dp, if (selected) OrionPrimaryCyan else OrionGlassBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("safety_policy_$code")
                            .clickable { viewModel.updateSafetyPolicy(code) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) OrionPrimaryCyan else OrionTextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                }
            }
        }

        // 3. VOICE ENGINE & SPEECH SYNTHESIS SETTINGS
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VOICE SYSTEM (STT & INTERRUPTIBLE TTS)",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Automatically speak Orion responses using Android-native TextToSpeech.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    Switch(
                        checked = prefs.voiceAutoSpeak,
                        onCheckedChange = { enabled ->
                            viewModel.updateVoicePreferences(enabled, speechRateSlider, voicePitchSlider)
                        },
                        modifier = Modifier.testTag("voice_auto_speak_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Speech Rate: ${"%.2f".format(speechRateSlider)}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionPrimaryCyan
                )
                Slider(
                    value = speechRateSlider,
                    onValueChange = { speechRateSlider = it },
                    onValueChangeFinished = {
                        viewModel.updateVoicePreferences(prefs.voiceAutoSpeak, speechRateSlider, voicePitchSlider)
                    },
                    valueRange = 0.6f..1.6f,
                    colors = SliderDefaults.colors(
                        thumbColor = OrionPrimaryCyan,
                        activeTrackColor = OrionPrimaryCyan
                    )
                )

                Text(
                    text = "Voice Pitch: ${"%.2f".format(voicePitchSlider)}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionSecondaryViolet
                )
                Slider(
                    value = voicePitchSlider,
                    onValueChange = { voicePitchSlider = it },
                    onValueChangeFinished = {
                        viewModel.updateVoicePreferences(prefs.voiceAutoSpeak, speechRateSlider, voicePitchSlider)
                    },
                    valueRange = 0.7f..1.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = OrionSecondaryViolet,
                        activeTrackColor = OrionSecondaryViolet
                    )
                )

                OutlinedButton(
                    onClick = {
                        viewModel.speakMessageContent("Orion voice synthesis calibrated and ready.")
                    },
                    border = BorderStroke(1.dp, OrionPrimaryCyan)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = OrionPrimaryCyan
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test Voice Output", color = OrionPrimaryCyan)
                }
            }
        }

        // 4. SECURE BACKEND GATEWAY & PRIVACY ARCHITECTURE
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CloudSync,
                        contentDescription = null,
                        tint = OrionPrimaryCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SECURE BACKEND GATEWAY & PRIVACY CONTROLS",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrionCapabilityChip("Zero Embedded APK API Keys", true, OrionStatusVerified)
                    OrionCapabilityChip("No Unrestricted AccessibilityService", true, OrionStatusVerified)
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = { backendUrlInput = it },
                    label = { Text("Optional Secure Backend Gateway Base URL") },
                    placeholder = { Text("https://gateway.nirexion.example.com/v1/chat/completions") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backend_gateway_url_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Capture Directives to Local Room Vault",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Automatically pins messages containing 'remember', 'prefer', or 'always'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    Switch(
                        checked = prefs.memoryAutoCapture,
                        onCheckedChange = { viewModel.updateMemoryAutoCapture(it) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Optional Backend Memory Synchronization",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Orion remains 100% functional offline using local Room & DataStore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    Switch(
                        checked = cloudSyncToggle,
                        onCheckedChange = { cloudSyncToggle = it }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = {
                        viewModel.updateBackendGatewaySettings(backendUrlInput, cloudSyncToggle)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrionPrimaryCyan,
                        contentColor = Color(0xFF031421)
                    ),
                    modifier = Modifier.testTag("save_backend_settings_button")
                ) {
                    Text("Save Gateway & Sync Configuration")
                }
            }
        }

        // 5. GITHUB ACTIONS APK BUILD WORKFLOW & AI CONNECTION GUIDE
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GITHUB ACTIONS APK WORKFLOW & CONNECTION GUIDE",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = ".github/workflows/android-build.yml • Debug + Release APK Artifacts",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    OrionStatusBadge(
                        text = "CI/CD READY",
                        color = OrionStatusVerified
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "1. Connect AI Models (Provider-Only Chat History): Tap 'Gemini App + Overlay', 'Claude App + Overlay', or 'ChatGPT App + Overlay' on the Home screen or inside the Floating Overlay to use your native AI account history while Orion operates the phone, or configure custom REST/Ollama endpoints in the Models tab.\n" +
                        "2. Operate Mobile via Overlay: Expand the floating ORION OS orb to toggle Flashlight, Volume, Wi-Fi/BT panels, run copied AI commands from the clipboard, or trigger calls, SMS, alarms, timers, and Maps navigation.\n" +
                        "3. Build APKs on GitHub: Push to GitHub or trigger 'Orion Android APK Build (Debug & Release)' in the Actions tab to download 'orion-debug-apk' and 'orion-release-apk'.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("GEMINI") },
                        border = BorderStroke(1.dp, OrionPrimaryCyan)
                    ) {
                        Text("Connect Gemini", color = OrionPrimaryCyan)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("ANTHROPIC") },
                        border = BorderStroke(1.dp, OrionSecondaryViolet)
                    ) {
                        Text("Connect Claude", color = OrionSecondaryViolet)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("OPENAI") },
                        border = BorderStroke(1.dp, OrionStatusVerified)
                    ) {
                        Text("Connect ChatGPT", color = OrionStatusVerified)
                    }
                }
            }
        }
    }
}
