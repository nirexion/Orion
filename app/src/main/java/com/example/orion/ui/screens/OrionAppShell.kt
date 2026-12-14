package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel

private enum class OrionHubDestination(
    val label: String,
    val icon: ImageVector,
    val tag: String
) {
    DASHBOARD("Dashboard", Icons.Rounded.Hub, "nav_dashboard"),
    PROVIDERS("AI & SPIKE", Icons.Rounded.Memory, "nav_providers"),
    WORKFLOWS("Workflows", Icons.Rounded.AccountTree, "nav_workflows"),
    SECURITY("Security", Icons.Rounded.Shield, "nav_security")
}

/**
 * Universal ORION Platform App Shell.
 * Adaptive navigation (NavigationBar on compact phones, NavigationRail on tablets/foldables)
 * hosting Dashboard (MCP Server + Connectors), AI & SPIKE, Workflows, and Security & Diagnostics.
 */
@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel
) {
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeDestination by rememberSaveable { mutableStateOf(OrionHubDestination.DASHBOARD) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAuditSheet by remember { mutableStateOf(false) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var activeConnectorSheet by remember { mutableStateOf<AiConnectorTarget?>(null) }

    val anySheetOpen = showSettingsSheet || showAuditSheet || showAppPickerSheet || showInspectorSheet || activeConnectorSheet != null

    BackHandler(enabled = anySheetOpen || activeDestination != OrionHubDestination.DASHBOARD) {
        if (anySheetOpen) {
            showSettingsSheet = false
            showAuditSheet = false
            showAppPickerSheet = false
            showInspectorSheet = false
            activeConnectorSheet = null
        } else {
            activeDestination = OrionHubDestination.DASHBOARD
        }
    }

    LaunchedEffect(toastBanner) {
        val msg = toastBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToast()
        }
    }

    val bgColor = MaterialTheme.colorScheme.background

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val useNavigationRail = maxWidth >= 680.dp

        Scaffold(
            containerColor = bgColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        OrionHubDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = activeDestination == dest,
                                onClick = { activeDestination = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.tag)
                            )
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
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        OrionHubDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = activeDestination == dest,
                                onClick = { activeDestination = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (activeDestination) {
                        OrionHubDestination.DASHBOARD -> OrionMinimalLauncherScreen(
                            viewModel = viewModel,
                            onOpenSettingsSheet = { showSettingsSheet = true },
                            onOpenAuditSheet = { showAuditSheet = true },
                            onOpenAppPickerSheet = { showAppPickerSheet = true },
                            onOpenInspectorSheet = { showInspectorSheet = true },
                            onOpenConnectorSheet = { target -> activeConnectorSheet = target }
                        )
                        OrionHubDestination.PROVIDERS -> OrionProvidersAndSpikeScreen(viewModel = viewModel)
                        OrionHubDestination.WORKFLOWS -> OrionWorkflowsScreen(viewModel = viewModel)
                        OrionHubDestination.SECURITY -> OrionSecurityAndDiagnosticsScreen(viewModel = viewModel)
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
