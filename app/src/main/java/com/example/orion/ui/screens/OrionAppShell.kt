package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PrecisionManufacturing
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.OrionAgentViewModel
import com.example.orion.ui.OrionTab
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary

@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel
) {
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = currentTab != OrionTab.BRIDGE) {
        viewModel.selectTab(OrionTab.BRIDGE)
    }

    LaunchedEffect(toastBanner) {
        val msg = toastBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToast()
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
                    OrionFiveTabBottomBar(
                        currentTab = currentTab,
                        onSelectTab = { viewModel.selectTab(it) }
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
                    OrionFiveTabNavigationRail(
                        currentTab = currentTab,
                        onSelectTab = { viewModel.selectTab(it) }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    when (currentTab) {
                        OrionTab.BRIDGE -> OrionCommandCenterScreen(viewModel = viewModel)
                        OrionTab.VISION -> OrionVisionScreen(viewModel = viewModel)
                        OrionTab.AUTOMATION -> OrionMissionsScreen(viewModel = viewModel)
                        OrionTab.ACTIVITY -> OrionActivityScreen(viewModel = viewModel)
                        OrionTab.SETTINGS -> OrionSettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: OrionTab): ImageVector = when (tab) {
    OrionTab.BRIDGE -> Icons.Default.Hub
    OrionTab.VISION -> Icons.Default.Visibility
    OrionTab.AUTOMATION -> Icons.Default.PrecisionManufacturing
    OrionTab.ACTIVITY -> Icons.Default.History
    OrionTab.SETTINGS -> Icons.Default.Settings
}

@Composable
private fun OrionFiveTabBottomBar(
    currentTab: OrionTab,
    onSelectTab: (OrionTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OrionBackground)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 1.dp, color = OrionGlassBorder)
        NavigationBar(
            containerColor = OrionBackground,
            contentColor = OrionTextPrimary,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            OrionTab.entries.forEach { tab ->
                val selected = tab == currentTab
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = tabIcon(tab),
                            contentDescription = tab.label
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = OrionPrimaryCyan,
                        selectedTextColor = OrionTextPrimary,
                        indicatorColor = OrionElectricBlue.copy(alpha = 0.22f),
                        unselectedIconColor = OrionTextMuted,
                        unselectedTextColor = OrionTextMuted
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.route}")
                )
            }
        }
    }
}

@Composable
private fun OrionFiveTabNavigationRail(
    currentTab: OrionTab,
    onSelectTab: (OrionTab) -> Unit
) {
    NavigationRail(
        containerColor = OrionBackground,
        contentColor = OrionTextPrimary,
        header = {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = "ORION Bridge",
                tint = OrionPrimaryCyan,
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(26.dp)
            )
        }
    ) {
        OrionTab.entries.forEach { tab ->
            val selected = tab == currentTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Icon(
                        imageVector = tabIcon(tab),
                        contentDescription = tab.label
                    )
                },
                label = {
                    Text(
                        text = tab.label,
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
                modifier = Modifier.testTag("nav_rail_${tab.route}")
            )
        }
    }
}
