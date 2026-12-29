package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.orion.ui.OrionAgentViewModel
import com.example.orion.ui.screens.OrionAgentAppRoot
import com.example.orion.update.OrionInAppUpdateBus
import com.example.orion.update.OrionInAppUpdateCoordinator
import com.example.ui.theme.OrionTheme

class MainActivity : ComponentActivity() {

    private lateinit var inAppUpdateCoordinator: OrionInAppUpdateCoordinator

    private val inAppUpdateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (::inAppUpdateCoordinator.isInitialized) {
            inAppUpdateCoordinator.handleActivityResult(result.resultCode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        inAppUpdateCoordinator = OrionInAppUpdateCoordinator(
            context = this,
            updateResultLauncher = inAppUpdateLauncher
        )
        OrionInAppUpdateBus.onManualCheckRequested = {
            inAppUpdateCoordinator.checkForImmediateUpdate(isManualTrigger = true)
        }
        OrionInAppUpdateBus.onLaunchImmediateUpdateRequested = {
            inAppUpdateCoordinator.launchDeferredUpdateNow()
        }

        // Check Google Play for Immediate In-App Updates at launch
        inAppUpdateCoordinator.checkForImmediateUpdate(isManualTrigger = false)

        setContent {
            val agentViewModel: OrionAgentViewModel = viewModel()
            val prefs by agentViewModel.userPreferences.collectAsStateWithLifecycle()

            OrionTheme(themeMode = prefs.themeMode) {
                OrionAgentAppRoot(viewModel = agentViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::inAppUpdateCoordinator.isInitialized) {
            inAppUpdateCoordinator.resumeStalledUpdateIfNeeded()
        }
    }

    override fun onDestroy() {
        OrionInAppUpdateBus.onManualCheckRequested = null
        OrionInAppUpdateBus.onLaunchImmediateUpdateRequested = null
        super.onDestroy()
    }
}
