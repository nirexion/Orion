package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionCosmicBackdrop
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan

private enum class OrionHubDestination(
    val label: String,
    val icon: ImageVector,
    val tag: String
) {
    HOME("Bridge", Icons.Rounded.Home, "nav_home"),
    AGENT("Executions", Icons.Rounded.Terminal, "nav_agent"),
    VISION("Vision", Icons.Rounded.Visibility, "nav_vision"),
    MEMORY("Audit", Icons.Rounded.Storage, "nav_memory"),
    SETTINGS("Settings", Icons.Rounded.Settings, "nav_settings")
}

private enum class OrionSubScreen {
    NONE,
    CONNECTIONS,
    MODELS
}

/**
 * Universal ORION Cosmic App Shell.
 * 5-tab adaptive navigation (Home, Agent, Vision, Memory, Settings) with
 * NavigationBar on phones and NavigationRail on expanded tablets/foldables,
 * plus Connections and Models secondary views and all MCP/Audit modal sheets.
 */
@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel
) {
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeDestination by rememberSaveable { mutableStateOf(OrionHubDestination.HOME) }
    var activeSubScreen by rememberSaveable { mutableStateOf(OrionSubScreen.NONE) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAuditSheet by remember { mutableStateOf(false) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var activeConnectorSheet by remember { mutableStateOf<AiConnectorTarget?>(null) }

    val anySheetOpen = showSettingsSheet || showAuditSheet || showAppPickerSheet ||
        showInspectorSheet || activeConnectorSheet != null

    BackHandler(
        enabled = anySheetOpen || activeSubScreen != OrionSubScreen.NONE ||
            activeDestination != OrionHubDestination.HOME
    ) {
        when {
            anySheetOpen -> {
                showSettingsSheet = false
                showAuditSheet = false
                showAppPickerSheet = false
                showInspectorSheet = false
                activeConnectorSheet = null
            }
            activeSubScreen != OrionSubScreen.NONE -> {
                activeSubScreen = OrionSubScreen.NONE
            }
            else -> {
                activeDestination = OrionHubDestination.HOME
            }
        }
    }

    LaunchedEffect(toastBanner) {
        val msg = toastBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToast()
        }
    }

    val isDark = LocalOrionIsDark.current
    val colors = MaterialTheme.colorScheme
    val navSurfaceColor = if (isDark) {
        colors.surface.copy(alpha = 0.88f)
    } else {
        colors.surface.copy(alpha = 0.98f)
    }

    OrionCosmicBackdrop {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val useNavigationRail = maxWidth >= 680.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavigationRail && activeSubScreen == OrionSubScreen.NONE) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .border(
                                    width = 1.dp,
                                    color = colors.outline.copy(alpha = if (isDark) 0.45f else 0.7f),
                                    shape = RoundedCornerShape(24.dp)
                                )
                                .background(navSurfaceColor)
                        ) {
                            NavigationBar(
                                containerColor = Color.Transparent,
                                tonalElevation = 0.dp
                            ) {
                                OrionHubDestination.entries.forEach { dest ->
                                    val selected = activeDestination == dest
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            activeSubScreen = OrionSubScreen.NONE
                                            activeDestination = dest
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = dest.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = dest.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = OrionPrimaryCyan,
                                            selectedTextColor = OrionPrimaryCyan,
                                            unselectedIconColor = colors.onSurfaceVariant,
                                            unselectedTextColor = colors.onSurfaceVariant,
                                            indicatorColor = OrionElectricBlue.copy(alpha = 0.22f)
                                        ),
                                        modifier = Modifier.testTag(dest.tag)
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = navSurfaceColor
                        ) {
                            OrionHubDestination.entries.forEach { dest ->
                                NavigationRailItem(
                                    selected = activeSubScreen == OrionSubScreen.NONE && activeDestination == dest,
                                    onClick = {
                                        activeSubScreen = OrionSubScreen.NONE
                                        activeDestination = dest
                                    },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = OrionPrimaryCyan,
                                        selectedTextColor = OrionPrimaryCyan,
                                        unselectedIconColor = colors.onSurfaceVariant,
                                        unselectedTextColor = colors.onSurfaceVariant,
                                        indicatorColor = OrionElectricBlue.copy(alpha = 0.22f)
                                    ),
                                    modifier = Modifier.testTag(dest.tag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                    ) {
                        when (activeSubScreen) {
                            OrionSubScreen.CONNECTIONS -> OrionConnectionsScreen(
                                viewModel = viewModel,
                                onBack = { activeSubScreen = OrionSubScreen.NONE },
                                onOpenConnectorSheet = { activeConnectorSheet = it },
                                onOpenInspectorSheet = { showInspectorSheet = true },
                                onOpenMcpSettingsSheet = { showSettingsSheet = true }
                            )
                            OrionSubScreen.MODELS -> OrionModelsScreen(
                                viewModel = viewModel,
                                onBack = { activeSubScreen = OrionSubScreen.NONE },
                                onOpenConnectorSheet = { activeConnectorSheet = it }
                            )
                            OrionSubScreen.NONE -> when (activeDestination) {
                                OrionHubDestination.HOME -> OrionHomeScreen(
                                    viewModel = viewModel,
                                    onOpenConnections = { activeSubScreen = OrionSubScreen.CONNECTIONS },
                                    onOpenConnectorSheet = { activeConnectorSheet = it },
                                    onOpenAgent = { activeDestination = OrionHubDestination.AGENT },
                                    onOpenVision = { activeDestination = OrionHubDestination.VISION },
                                    onOpenAppPickerSheet = { showAppPickerSheet = true },
                                    onOpenInspectorSheet = { showInspectorSheet = true },
                                    onOpenAuditSheet = { showAuditSheet = true }
                                )
                                OrionHubDestination.AGENT -> OrionAgentDashboardScreen(
                                    viewModel = viewModel,
                                    onOpenConnections = { activeSubScreen = OrionSubScreen.CONNECTIONS }
                                )
                                OrionHubDestination.VISION -> OrionDeviceVisionScreen(viewModel = viewModel)
                                OrionHubDestination.MEMORY -> OrionMemoryScreen(viewModel = viewModel)
                                OrionHubDestination.SETTINGS -> OrionSettingsHubScreen(
                                    viewModel = viewModel,
                                    onOpenConnections = { activeSubScreen = OrionSubScreen.CONNECTIONS },
                                    onOpenModels = { activeSubScreen = OrionSubScreen.MODELS },
                                    onOpenMcpSettingsSheet = { showSettingsSheet = true }
                                )
                            }
                        }
                    }
                }
            }

            if (showSettingsSheet) {
                McpServerSettingsBottomSheet(
                    viewModel = viewModel,
                    onDismiss = { showSettingsSheet = false }
                )
            }

            if (showAuditSheet) {
                OperationalAuditBottomSheet(
                    viewModel = viewModel,
                    onDismiss = { showAuditSheet = false }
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
