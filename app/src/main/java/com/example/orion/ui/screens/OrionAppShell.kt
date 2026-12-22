package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionCosmicBackdrop
import com.example.ui.theme.LocalOrionIsDark

private enum class OrionHubDestination(
    val label: String,
    val icon: ImageVector,
    val tag: String
) {
    HOME("Bridge", Icons.Rounded.Home, "nav_home"),
    AGENT("Activity", Icons.Rounded.Terminal, "nav_agent"),
    VISION("Screen", Icons.Rounded.Visibility, "nav_vision"),
    MEMORY("Logs", Icons.Rounded.Storage, "nav_memory"),
    SETTINGS("Settings", Icons.Rounded.Settings, "nav_settings")
}

private enum class OrionSubScreen {
    NONE,
    CONNECTIONS,
    MODELS
}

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
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(14.dp),
                            containerColor = if (isDark) Color(0xF01B1E26) else Color(0xF8FFFFFF),
                            contentColor = colors.onSurface,
                            actionColor = colors.primary
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail && activeSubScreen == OrionSubScreen.NONE) {
                        SmokedGlassTabDock(
                            activeDestination = activeDestination,
                            onSelect = { dest ->
                                activeSubScreen = OrionSubScreen.NONE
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
                        Box(
                            modifier = Modifier
                                .padding(start = 10.dp, top = 12.dp, bottom = 12.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    if (isDark) Color(0xCC14161D) else Color(0xEEFFFFFF)
                                )
                                .border(
                                    width = 0.75.dp,
                                    color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(24.dp)
                                )
                        ) {
                            NavigationRail(containerColor = Color.Transparent) {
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
                                            selectedIconColor = if (isDark) Color.White else Color(0xFF0A0B0E),
                                            selectedTextColor = if (isDark) Color.White else Color(0xFF0A0B0E),
                                            unselectedIconColor = colors.onSurfaceVariant,
                                            unselectedTextColor = colors.onSurfaceVariant,
                                            indicatorColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.07f)
                                        ),
                                        modifier = Modifier.testTag(dest.tag)
                                    )
                                }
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

/**
 * Quiet, architectural floating Liquid-Glass tab capsule.
 * Clean smoked frosted glass with smooth sliding neutral lens pill.
 */
@Composable
private fun SmokedGlassTabDock(
    activeDestination: OrionHubDestination,
    onSelect: (OrionHubDestination) -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val colors = MaterialTheme.colorScheme
    val entries = OrionHubDestination.entries
    val selectedIndex = entries.indexOf(activeDestination).coerceAtLeast(0)
    val capsuleShape = RoundedCornerShape(32.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .shadow(
                    elevation = if (isDark) 18.dp else 10.dp,
                    shape = capsuleShape,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.55f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.12f)
                )
                .clip(capsuleShape)
                .background(
                    Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color(0xD91A1D24), Color(0xCC111318))
                        } else {
                            listOf(Color(0xF5FFFFFF), Color(0xE8F7F8FA))
                        }
                    )
                )
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.07f))
                        } else {
                            listOf(Color.White, Color.Black.copy(alpha = 0.10f))
                        }
                    ),
                    shape = capsuleShape
                )
                .padding(4.dp)
        ) {
            val slotWidth = maxWidth / entries.size
            val lensOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.80f),
                label = "dock_lens_offset"
            )

            Box(
                modifier = Modifier
                    .offset(x = lensOffset)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        if (isDark) Color.White.copy(alpha = 0.11f)
                        else Color.Black.copy(alpha = 0.07f)
                    )
                    .border(
                        width = 0.5.dp,
                        color = if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.05f),
                        shape = RoundedCornerShape(28.dp)
                    )
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                entries.forEach { dest ->
                    val selected = dest == activeDestination
                    val tint by animateColorAsState(
                        targetValue = when {
                            selected && isDark -> Color.White
                            selected -> Color(0xFF0A0B0E)
                            else -> colors.onSurfaceVariant.copy(alpha = 0.78f)
                        },
                        label = "dock_tint"
                    )
                    val interactionSource = remember { MutableInteractionSource() }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(28.dp))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)),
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
                            tint = tint,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                letterSpacing = 0.1.sp
                            ),
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
