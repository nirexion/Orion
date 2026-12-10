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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overlay.OrionOverlayService
import com.example.ui.OrionSection
import com.example.ui.OrionViewModel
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

private val PrimaryNavigationSections = listOf(
    OrionSection.HOME,
    OrionSection.MODELS,
    OrionSection.VISION,
    OrionSection.SETTINGS
)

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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OrionBackground)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = OrionGlassBorder
        )
        NavigationBar(
            containerColor = OrionBackground,
            contentColor = OrionTextPrimary,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            PrimaryNavigationSections.forEach { section ->
                val selected = section == currentSection ||
                    (section == OrionSection.SETTINGS &&
                        (currentSection == OrionSection.AGENT || currentSection == OrionSection.MEMORY))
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
                        selectedTextColor = OrionTextPrimary,
                        indicatorColor = OrionElectricBlue.copy(alpha = 0.22f),
                        unselectedIconColor = OrionTextMuted,
                        unselectedTextColor = OrionTextMuted
                    ),
                    modifier = Modifier.testTag("nav_tab_${section.route}")
                )
            }
        }
    }
}

@Composable
private fun OrionSideNavigationRail(
    currentSection: OrionSection,
    onSelectSection: (OrionSection) -> Unit
) {
    NavigationRail(
        containerColor = OrionBackground,
        contentColor = OrionTextPrimary,
        header = {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = "Orion",
                tint = OrionPrimaryCyan,
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(26.dp)
            )
        }
    ) {
        PrimaryNavigationSections.forEach { section ->
            val selected = section == currentSection ||
                (section == OrionSection.SETTINGS &&
                    (currentSection == OrionSection.AGENT || currentSection == OrionSection.MEMORY))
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
                    selectedTextColor = OrionTextPrimary,
                    indicatorColor = OrionElectricBlue.copy(alpha = 0.22f),
                    unselectedIconColor = OrionTextMuted,
                    unselectedTextColor = OrionTextMuted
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
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // Minimalist Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = OrionTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                OrionStatusBadge(
                    text = if (overlayState.isRunning) "Bridge Live" else "Standby",
                    color = if (overlayState.isRunning) OrionStatusVerified else OrionPrimaryCyan
                )
            }
        }

        // Quick Workspace Links (Agent Runtime Trace & Memory Directives)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SettingsShortcutCard(
                    title = "Workflow Trace",
                    subtitle = "Local execution log",
                    icon = Icons.Default.Psychology,
                    onClick = { viewModel.navigateToSection(OrionSection.AGENT) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_agent_trace_button")
                )
                SettingsShortcutCard(
                    title = "Memory Vault",
                    subtitle = "Saved directives",
                    icon = Icons.Default.Storage,
                    onClick = { viewModel.navigateToSection(OrionSection.MEMORY) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_memory_vault_button")
                )
            }
        }

        // 1. Floating Overlay Bridge
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = overlayState.isRunning,
                cornerRadius = 20.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = OrionElectricBlue.copy(alpha = 0.16f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.BubbleChart,
                                    contentDescription = null,
                                    tint = OrionPrimaryCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Floating Bridge",
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = "Float over ChatGPT, Gemini, Claude & GitHub",
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                    OrionStatusBadge(
                        text = if (overlayState.isRunning) "Active" else if (canDrawOverlay) "Ready" else "Needed",
                        color = if (overlayState.isRunning || canDrawOverlay) OrionStatusVerified else OrionStatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (!canDrawOverlay) {
                    Button(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            runCatching { context.startActivity(intent) }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionStatusWarning,
                            contentColor = Color(0xFF05070E)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("request_overlay_permission_button")
                    ) {
                        Text("Grant Overlay Permission")
                    }
                } else if (!overlayState.isRunning) {
                    Button(
                        onClick = { OrionOverlayService.startOverlay(context) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_floating_overlay_button")
                    ) {
                        Text("Launch Floating Bridge")
                    }
                } else {
                    Button(
                        onClick = { OrionOverlayService.stopOverlay(context) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionStatusError,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stop_floating_overlay_button")
                    ) {
                        Text("Stop Floating Bridge")
                    }
                }
            }
        }

        // 2. Action Safety Policy
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = OrionStatusVerified,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Action Safety Policy",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                val policies = listOf(
                    Triple(
                        "AUTO_SAFE_CONFIRM_SENSITIVE",
                        "Auto-run safe actions (Recommended)",
                        "Runs local browser, code, and read actions automatically; confirms sensitive actions."
                    ),
                    Triple(
                        "CONFIRM_ALL",
                        "Confirm every step",
                        "Requires manual approval before executing any local workflow step."
                    ),
                    Triple(
                        "DRY_RUN",
                        "Dry-run only",
                        "Validates steps without launching apps or modifying device settings."
                    )
                )

                policies.forEach { (code, title, desc) ->
                    val selected = prefs.safetyPolicy == code
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) OrionElectricBlue.copy(alpha = 0.16f) else OrionElevatedSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) OrionPrimaryCyan else OrionGlassBorder
                        ),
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

        // 3. Voice System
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice Replies",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Speak responses with Android TTS",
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
                    text = "Speed ${"%.2f".format(speechRateSlider)}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionTextSecondary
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
                        activeTrackColor = OrionElectricBlue
                    )
                )

                Text(
                    text = "Pitch ${"%.2f".format(voicePitchSlider)}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionTextSecondary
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
                        viewModel.speakMessageContent("Orion voice ready.")
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OrionGlassBorder)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test Voice", color = OrionTextPrimary)
                }
            }
        }

        // 4. Connected AI Apps & Provider-Only History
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Connected AI Apps",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Chat history stays inside your AI accounts only — zero local chat storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    OrionStatusBadge(
                        text = "Provider Only",
                        color = OrionStatusVerified
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("OPENAI") },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("ChatGPT", color = OrionTextPrimary, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("GEMINI") },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Gemini", color = OrionTextPrimary, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("ANTHROPIC") },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Claude", color = OrionTextPrimary, maxLines = 1)
                    }
                }
            }
        }

        // 5. Gateway & Privacy
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CloudSync,
                        contentDescription = null,
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Custom Gateway & Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = { backendUrlInput = it },
                    label = { Text("Optional Gateway URL") },
                    placeholder = { Text("https://api.example.com/v1/chat/completions") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backend_gateway_url_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Save Directives",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Pin messages with 'remember' or 'always'",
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
                            text = "Optional Gateway Sync",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Works offline by default",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    Switch(
                        checked = cloudSyncToggle,
                        onCheckedChange = { cloudSyncToggle = it }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        viewModel.updateBackendGatewaySettings(backendUrlInput, cloudSyncToggle)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrionElectricBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_backend_settings_button")
                ) {
                    Text("Save Configuration")
                }
            }
        }
    }
}

@Composable
private fun SettingsShortcutCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = OrionSecondaryBackground,
        border = BorderStroke(1.dp, OrionGlassBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = CircleShape,
                    color = OrionElectricBlue.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = OrionTextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionTextSecondary,
                        maxLines = 1
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = OrionTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
