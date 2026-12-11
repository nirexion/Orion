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
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.theme.OrionBackground

/**
 * Minimal Single-Screen Floating Bridge App Root.
 * Hosts the single distraction-free ORION Launcher plus on-demand modal sheets
 * for the encrypted OpenAI Vault and the operational execution audit log.
 */
@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel
) {
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showVaultSheet by remember { mutableStateOf(false) }
    var showAuditSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = showVaultSheet || showAuditSheet) {
        showVaultSheet = false
        showAuditSheet = false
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
                    onOpenVaultSheet = { showVaultSheet = true },
                    onOpenAuditSheet = { showAuditSheet = true }
                )
            }
        }

        if (showVaultSheet) {
            OpenAiVaultBottomSheet(
                viewModel = viewModel,
                onDismiss = { showVaultSheet = false }
            )
        }

        if (showAuditSheet) {
            OperationalAuditBottomSheet(
                viewModel = viewModel,
                onDismiss = { showAuditSheet = false }
            )
        }
    }
}
