package com.example.orion.ui.screens

import androidx.compose.runtime.Composable
import com.example.orion.frontend.navigation.OrionFrontendShell
import com.example.orion.ui.OrionAgentViewModel

@Composable
fun OrionAgentAppRoot(
    viewModel: OrionAgentViewModel,
) {
    OrionFrontendShell(viewModel = viewModel)
}
