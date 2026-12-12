package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.theme.OrionBackground

/**
 * Zero-API-Key Android MCP Server App Shell.
 * Hosts the single-screen ORION MCP Control Deck plus on-demand modal sheets for
 * ChatGPT/Claude/Gemini connector setup, Installed App Scope picker, MCP Server/Tunnel
 * settings, and the operational MCP tool audit log.
 */
@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel
) {
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAuditSheet by remember { mutableStateOf(false) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var activeConnectorSheet by remember { mutableStateOf<AiConnectorTarget?>(null) }

    val anySheetOpen = showSettingsSheet || showAuditSheet || showAppPickerSheet || activeConnectorSheet != null

    BackHandler(enabled = anySheetOpen) {
        showSettingsSheet = false
        showAuditSheet = false
        showAppPickerSheet = false
        activeConnectorSheet = null
    }

    LaunchedEffect(toastBanner) {
        val msg = toastBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissToast()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OrionBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Scaffold(
            containerColor = OrionBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                OrionMinimalLauncherScreen(
                    viewModel = viewModel,
                    onOpenSettingsSheet = { showSettingsSheet = true },
                    onOpenAuditSheet = { showAuditSheet = true },
                    onOpenAppPickerSheet = { showAppPickerSheet = true },
                    onOpenConnectorSheet = { target -> activeConnectorSheet = target }
                )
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

        activeConnectorSheet?.let { connector ->
            AiConnectorSetupBottomSheet(
                target = connector,
                viewModel = viewModel,
                onDismiss = { activeConnectorSheet = null }
            )
        }
    }
}
