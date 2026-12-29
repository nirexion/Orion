package com.example.orion.frontend.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.frontend.screens.OrionAiConnectionsScreen
import com.example.orion.frontend.screens.OrionAutomationActivityScreen
import com.example.orion.frontend.screens.OrionDashboardScreen
import com.example.orion.frontend.screens.OrionDeviceControlScreen
import com.example.orion.frontend.screens.OrionOnboardingScreen
import com.example.orion.frontend.screens.OrionSecurityCenterScreen
import com.example.orion.frontend.screens.OrionSettingsScreenV2
import com.example.orion.frontend.state.OrionDeviceTelemetry
import com.example.orion.frontend.state.OrionOnboardingStore
import com.example.orion.frontend.state.deriveAssistantConnections
import com.example.orion.frontend.state.mapLocalActivityEntries
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.orion.ui.screens.AiConnectorSetupBottomSheet
import com.example.orion.ui.screens.InstalledAppPickerBottomSheet
import com.example.orion.ui.screens.McpServerSettingsBottomSheet
import com.example.orion.ui.screens.OrionMcpInspectorBottomSheet
import com.example.ui.components.OrionCosmicBackdrop
import com.example.ui.components.neumorphicInset
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusVerifiedLight
import com.example.ui.theme.SoraFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class OrionDestination(
    val label: String,
    val icon: ImageVector,
    val tag: String,
) {
    HOME("Home", Icons.Rounded.Home, "nav_home"),
    CONNECTIONS("Connect", Icons.Rounded.Hub, "nav_connections"),
    CONTROL("Control", Icons.Rounded.Tune, "nav_control"),
    ACTIVITY("Activity", Icons.Rounded.History, "nav_activity"),
    SECURITY("Security", Icons.Rounded.Security, "nav_security"),
}

@Composable
fun OrionFrontendShell(
    viewModel: OrionAgentViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val isProbingExternal by viewModel.isProbingExternalConnectivity.collectAsStateWithLifecycle()
    val externalProbeResult by viewModel.externalConnectivityResult.collectAsStateWithLifecycle()

    val onboardingCompleted by remember(context) {
        OrionOnboardingStore.observeCompleted(context)
    }.collectAsStateWithLifecycle(initialValue = null)
    var forceShowOnboarding by rememberSaveable { mutableStateOf(false) }

    var activeDestination by rememberSaveable { mutableStateOf(OrionDestination.HOME) }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }
    var showMcpSettingsSheet by remember { mutableStateOf(false) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var activeConnectorSheet by remember { mutableStateOf<AiConnectorTarget?>(null) }

    var telemetryTick by remember { mutableIntStateOf(0) }
    var hardwareKeystoreBacked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        hardwareKeystoreBacked = withContext(Dispatchers.IO) {
            runCatching { viewModel.credentialVault.isHardwareBackedKeystore() }.getOrDefault(false)
        }
    }

    // Refresh real Android telemetry when returning from system Settings screens
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                telemetryTick++
                viewModel.refreshInstalledAppsList()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val telemetry = remember(telemetryTick, mcpState.isRunning, hardwareKeystoreBacked) {
        OrionDeviceTelemetry.read(context, hardwareKeystoreBacked)
    }
    val assistants = remember(mcpState) { deriveAssistantConnections(mcpState) }
    val activityEntries = remember(mcpState.recentCalls) { mapLocalActivityEntries(mcpState.recentCalls) }

    val anySheetOpen = showMcpSettingsSheet || showAppPickerSheet ||
        showInspectorSheet || activeConnectorSheet != null
    val showingOnboarding = forceShowOnboarding || onboardingCompleted == false

    BackHandler(
        enabled = anySheetOpen || showSettingsScreen || forceShowOnboarding ||
            activeDestination != OrionDestination.HOME
    ) {
        when {
            anySheetOpen -> {
                showMcpSettingsSheet = false
                showAppPickerSheet = false
                showInspectorSheet = false
                activeConnectorSheet = null
            }
            forceShowOnboarding -> forceShowOnboarding = false
            showSettingsScreen -> showSettingsScreen = false
            else -> activeDestination = OrionDestination.HOME
        }
    }

    LaunchedEffect(toastBanner) {
        val msg = toastBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToast()
        }
    }

    // Always-on public MCP posture: auto-arm the outbound bridge whenever onboarding is complete
    // and Emergency Stop is not engaged (no manual "Start Server" button required).
    LaunchedEffect(onboardingCompleted, mcpState.emergencyStopped) {
        if (onboardingCompleted == true && !mcpState.emergencyStopped) {
            viewModel.ensureBridgeAutoStarted()
        }
    }

    val neo = LocalOrionNeoColors.current
    val colors = MaterialTheme.colorScheme

    OrionCosmicBackdrop {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val useNavigationRail = maxWidth >= 680.dp

            if (onboardingCompleted == null && !forceShowOnboarding) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = neo.accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp)
                    )
                }
            } else if (showingOnboarding) {
                OrionOnboardingScreen(
                    mcpEndpointUrl = mcpState.publicMcpEndpoint,
                    onStartPairing = {
                        scope.launch {
                            OrionOnboardingStore.setCompleted(context, true)
                            forceShowOnboarding = false
                            showSettingsScreen = false
                            activeDestination = OrionDestination.HOME
                            showMcpSettingsSheet = true
                        }
                    },
                    onCopyMessage = { viewModel.showToast(it) },
                    onComplete = {
                        scope.launch {
                            OrionOnboardingStore.setCompleted(context, true)
                            forceShowOnboarding = false
                        }
                    }
                )
            } else {
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) { data ->
                            Snackbar(
                                snackbarData = data,
                                shape = RoundedCornerShape(16.dp),
                                containerColor = neo.surface,
                                contentColor = colors.onSurface,
                                actionColor = if (neo.isDark) OrionStatusVerified else OrionStatusVerifiedLight,
                                modifier = Modifier.neumorphicRaised(
                                    cornerRadius = 16.dp,
                                    elevation = 7.dp
                                )
                            )
                        }
                    },
                    bottomBar = {
                        if (!useNavigationRail && !showSettingsScreen) {
                            OrionBottomDock(
                                activeDestination = activeDestination,
                                onSelect = { dest ->
                                    showSettingsScreen = false
                                    activeDestination = dest
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            OrionSideRail(
                                activeDestination = if (showSettingsScreen) null else activeDestination,
                                settingsSelected = showSettingsScreen,
                                onSelectDestination = { dest ->
                                    showSettingsScreen = false
                                    activeDestination = dest
                                },
                                onSelectSettings = { showSettingsScreen = true }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            AnimatedContent(
                                targetState = if (showSettingsScreen) "SETTINGS" else activeDestination.name,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "orion_screen_transition"
                            ) { screenKey ->
                                when (screenKey) {
                                    "SETTINGS" -> OrionSettingsScreenV2(
                                        themeMode = prefs.themeMode,
                                        mcpState = mcpState,
                                        telemetry = telemetry,
                                        isRunningSelfTest = isRunningSelfTest,
                                        selfTestResult = selfTestResult,
                                        onSelectTheme = { viewModel.setThemeMode(it) },
                                        onOpenMcpSettings = { showMcpSettingsSheet = true },
                                        onOpenInspector = { showInspectorSheet = true },
                                        onRunConformanceTest = { viewModel.runLiveMcpSelfTest() },
                                        onClearLocalLogs = { viewModel.clearMcpWireLogs() },
                                        onDeleteAllLocalData = { viewModel.clearAllLocalOperationalData() },
                                        onCheckUpdates = { viewModel.checkForAppUpdates() },
                                        onReplayOnboarding = { forceShowOnboarding = true },
                                        onBack = if (!useNavigationRail) {
                                            { showSettingsScreen = false }
                                        } else null
                                    )

                                    OrionDestination.HOME.name -> OrionDashboardScreen(
                                        mcpState = mcpState,
                                        telemetry = telemetry,
                                        killSwitchActive = mcpState.emergencyStopped,
                                        assistants = assistants,
                                        recentOperations = activityEntries,
                                        onTogglePause = { viewModel.toggleMcpPauseResume() },
                                        onConfigurePublicGateway = { showMcpSettingsSheet = true },
                                        onReconnectPublicBridge = { viewModel.ensureBridgeAutoStarted() },
                                        onOpenConnections = { activeDestination = OrionDestination.CONNECTIONS },
                                        onOpenDeviceControl = { activeDestination = OrionDestination.CONTROL },
                                        onOpenActivity = { activeDestination = OrionDestination.ACTIVITY },
                                        onOpenSecurity = { activeDestination = OrionDestination.SECURITY },
                                        onOpenSettings = { showSettingsScreen = true },
                                        onOpenInspector = { showInspectorSheet = true },
                                        onOpenAppPicker = { showAppPickerSheet = true }
                                    )

                                    OrionDestination.CONNECTIONS.name -> OrionAiConnectionsScreen(
                                        mcpState = mcpState,
                                        assistants = assistants,
                                        isRunningSelfTest = isRunningSelfTest,
                                        selfTestResult = selfTestResult,
                                        isProbingExternal = isProbingExternal,
                                        externalProbeResult = externalProbeResult,
                                        onRunSelfTest = { viewModel.runLiveMcpSelfTest() },
                                        onOpenConnectorSetup = { activeConnectorSheet = it },
                                        onOpenMcpSettings = { showMcpSettingsSheet = true },
                                        onOpenInspector = { showInspectorSheet = true },
                                        onRevokeSession = { viewModel.revokeMcpClientSession(it) },
                                        onRevokeLocalSessions = { viewModel.revokeAllMcpOAuthSessions() },
                                        onRotatePairingToken = { viewModel.rotateMcpPairingToken() },
                                        onCopyMessage = { viewModel.showToast(it) }
                                    )

                                    OrionDestination.CONTROL.name -> OrionDeviceControlScreen(
                                        telemetry = telemetry,
                                        mcpState = mcpState,
                                        launchableAppsCount = installedApps.size,
                                        onRefreshTelemetry = { telemetryTick++ },
                                        onOpenAppPicker = { showAppPickerSheet = true },
                                        onToggleOverlayHud = {
                                            viewModel.toggleFloatingOverlay()
                                            telemetryTick++
                                        },
                                        onShowMessage = { viewModel.showToast(it) }
                                    )

                                    OrionDestination.ACTIVITY.name -> OrionAutomationActivityScreen(
                                        entries = activityEntries,
                                        wireLogs = mcpState.recentWireLogs,
                                        onClearLocalLogs = { viewModel.clearMcpWireLogs() },
                                        onOpenInspector = { showInspectorSheet = true }
                                    )

                                    OrionDestination.SECURITY.name -> OrionSecurityCenterScreen(
                                        mcpState = mcpState,
                                        telemetry = telemetry,
                                        requireApprovalForSensitive = prefs.mcpRequireApprovalForSensitive,
                                        onToggleMasterAutomation = { viewModel.setMasterAutomationEnabled(it) },
                                        onToggleRequireApproval = { viewModel.setRequireApprovalForSensitive(it) },
                                        onToggleToolPermission = { tool, allowed ->
                                            viewModel.setToolPermissionAllowed(tool, allowed)
                                        },
                                        onEmergencyStop = { viewModel.triggerMcpEmergencyStop() },
                                        onReleaseEmergencyStop = {
                                            viewModel.startMcpServer(dockFloatingOrb = false)
                                        },
                                        onRevokeSession = { viewModel.revokeMcpClientSession(it) },
                                        onRevokeAllLocalSessions = { viewModel.revokeAllMcpOAuthSessions() },
                                        onRotatePairingToken = { viewModel.rotateMcpPairingToken() },
                                        onDecideLocalApproval = { viewModel.resolvePendingApproval(it) },
                                        onDeleteAllLocalData = { viewModel.clearAllLocalOperationalData() },
                                        onOpenDeviceControl = { activeDestination = OrionDestination.CONTROL }
                                    )
                                }
                            }
                        }
                    }
                }

                if (showMcpSettingsSheet) {
                    McpServerSettingsBottomSheet(
                        viewModel = viewModel,
                        onDismiss = { showMcpSettingsSheet = false }
                    )
                }

                if (showAppPickerSheet) {
                    InstalledAppPickerBottomSheet(
                        viewModel = viewModel,
                        onDismiss = { showAppPickerSheet = false }
                    )
                }

                if (showInspectorSheet) {
                    OrionMcpInspectorBottomSheet(
                        viewModel = viewModel,
                        onDismiss = { showInspectorSheet = false }
                    )
                }

                activeConnectorSheet?.let { connector ->
                    AiConnectorSetupBottomSheet(
                        target = connector,
                        viewModel = viewModel,
                        onDismiss = { activeConnectorSheet = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun OrionBottomDock(
    activeDestination: OrionDestination,
    onSelect: (OrionDestination) -> Unit,
) {
    val neo = LocalOrionNeoColors.current
    val colors = MaterialTheme.colorScheme
    val entries = OrionDestination.entries
    val selectedIndex = entries.indexOf(activeDestination).coerceAtLeast(0)
    val activeAccent = neo.accent

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .neumorphicInset(
                    cornerRadius = 26.dp,
                    depth = 3.5.dp
                )
                .padding(5.dp)
        ) {
            val slotWidth = maxWidth / entries.size
            val lensOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.78f),
                label = "nav_lens_offset"
            )

            // Raised futuristic sliding active keycap with subtle cyan edge & glow
            Box(
                modifier = Modifier
                    .offset(x = lensOffset)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .neumorphicRaised(
                        cornerRadius = 21.dp,
                        elevation = 4.5.dp,
                        accentBorder = activeAccent.copy(alpha = 0.45f),
                        glowColor = activeAccent
                    )
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                entries.forEach { dest ->
                    val selected = dest == activeDestination
                    val tint by animateColorAsState(
                        targetValue = if (selected) colors.onBackground else colors.onSurfaceVariant.copy(alpha = 0.78f),
                        label = "nav_item_tint"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) activeAccent else colors.onSurfaceVariant.copy(alpha = 0.78f),
                        label = "nav_icon_tint"
                    )
                    val interactionSource = remember { MutableInteractionSource() }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(21.dp))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(
                                    color = if (neo.isDark) activeAccent.copy(alpha = 0.14f)
                                    else Color.Black.copy(alpha = 0.06f)
                                ),
                                role = Role.Tab,
                                onClick = { onSelect(dest) }
                            )
                            .testTag(dest.tag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = dest.icon,
                            contentDescription = dest.label,
                            tint = iconTint,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontSize = 9.5.sp,
                                letterSpacing = 0.1.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .size(width = if (selected) 10.dp else 0.dp, height = 2.dp)
                                .clip(CircleShape)
                                .background(activeAccent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrionSideRail(
    activeDestination: OrionDestination?,
    settingsSelected: Boolean,
    onSelectDestination: (OrionDestination) -> Unit,
    onSelectSettings: () -> Unit,
) {
    val neo = LocalOrionNeoColors.current
    val colors = MaterialTheme.colorScheme
    val activeAccent = neo.accent
    val railColors = NavigationRailItemDefaults.colors(
        selectedIconColor = activeAccent,
        selectedTextColor = colors.onBackground,
        unselectedIconColor = colors.onSurfaceVariant,
        unselectedTextColor = colors.onSurfaceVariant,
        indicatorColor = neo.insetBg
    )

    Box(
        modifier = Modifier
            .padding(start = 12.dp, top = 14.dp, bottom = 14.dp)
            .neumorphicRaised(
                cornerRadius = 26.dp,
                elevation = 8.dp
            )
            .clip(RoundedCornerShape(26.dp))
    ) {
        NavigationRail(containerColor = Color.Transparent) {
            OrionDestination.entries.forEach { dest ->
                NavigationRailItem(
                    selected = !settingsSelected && activeDestination == dest,
                    onClick = { onSelectDestination(dest) },
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = {
                        Text(
                            dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SoraFontFamily)
                        )
                    },
                    colors = railColors,
                    modifier = Modifier.testTag(dest.tag)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            NavigationRailItem(
                selected = settingsSelected,
                onClick = onSelectSettings,
                icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                label = {
                    Text(
                        "Settings",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = SoraFontFamily)
                    )
                },
                colors = railColors,
                modifier = Modifier.testTag("nav_settings")
            )
        }
    }
}
