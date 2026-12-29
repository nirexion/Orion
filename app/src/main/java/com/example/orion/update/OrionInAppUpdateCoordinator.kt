package com.example.orion.update

import android.app.Activity
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.example.BuildConfig
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class InAppUpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    UPDATE_IN_PROGRESS,
    USER_DEFERRED,
    PLAY_UNAVAILABLE,
    ERROR
}

data class InAppUpdateUiState(
    val status: InAppUpdateStatus = InAppUpdateStatus.IDLE,
    val installedVersionName: String = BuildConfig.VERSION_NAME,
    val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    val availableVersionCode: Int? = null,
    val statusMessage: String = "Google Play Immediate In-App Updates ready.",
    val lastCheckedAtMs: Long = 0L
) {
    val canStartImmediateUpdate: Boolean
        get() = status == InAppUpdateStatus.UPDATE_AVAILABLE ||
            status == InAppUpdateStatus.USER_DEFERRED ||
            status == InAppUpdateStatus.UPDATE_IN_PROGRESS

    val showHomeRecoveryBanner: Boolean
        get() = status == InAppUpdateStatus.USER_DEFERRED ||
            status == InAppUpdateStatus.UPDATE_AVAILABLE
}

/**
 * Pure decision evaluation for Google Play In-App Update snapshots.
 * Unit-tested directly on JVM without needing Google Play Store installed.
 */
enum class ImmediateUpdateDecision {
    LAUNCH_IMMEDIATE,
    RESUME_IN_PROGRESS,
    SHOW_DEFERRED_BANNER,
    UP_TO_DATE
}

object OrionInAppUpdateBus {
    private val _state = MutableStateFlow(InAppUpdateUiState())
    val state: StateFlow<InAppUpdateUiState> = _state.asStateFlow()

    @Volatile
    var onManualCheckRequested: (() -> Unit)? = null

    @Volatile
    var onLaunchImmediateUpdateRequested: (() -> Unit)? = null

    fun publish(transform: (InAppUpdateUiState) -> InAppUpdateUiState) {
        _state.value = transform(_state.value)
    }

    fun resetForTest() {
        _state.value = InAppUpdateUiState()
    }

    fun evaluateUpdateDecision(
        updateAvailability: Int,
        immediateAllowed: Boolean,
        userDeferredThisSession: Boolean,
        isManualTrigger: Boolean
    ): ImmediateUpdateDecision {
        if (updateAvailability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
            return ImmediateUpdateDecision.RESUME_IN_PROGRESS
        }
        if (updateAvailability == UpdateAvailability.UPDATE_AVAILABLE && immediateAllowed) {
            return if (userDeferredThisSession && !isManualTrigger) {
                ImmediateUpdateDecision.SHOW_DEFERRED_BANNER
            } else {
                ImmediateUpdateDecision.LAUNCH_IMMEDIATE
            }
        }
        return ImmediateUpdateDecision.UP_TO_DATE
    }

    fun mapPlayErrorMessage(errorCode: Int?): Pair<InAppUpdateStatus, String> {
        return when (errorCode) {
            InstallErrorCode.ERROR_APP_NOT_OWNED ->
                InAppUpdateStatus.PLAY_UNAVAILABLE to
                    "In-App Updates activate automatically once installed from Google Play (sideloaded/debug APK detected)."
            InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND ->
                InAppUpdateStatus.PLAY_UNAVAILABLE to
                    "Google Play Store is unavailable on this device."
            InstallErrorCode.ERROR_API_NOT_AVAILABLE ->
                InAppUpdateStatus.PLAY_UNAVAILABLE to
                    "Google Play In-App Updates API is not available on this device."
            InstallErrorCode.ERROR_DOWNLOAD_NOT_PRESENT,
            InstallErrorCode.ERROR_INSTALL_NOT_ALLOWED ->
                InAppUpdateStatus.ERROR to
                    "Play Store cannot install an update right now (check battery, storage, or Play Store sign-in)."
            else ->
                InAppUpdateStatus.ERROR to
                    "Unable to reach Google Play right now. Try again when online."
        }
    }
}

/**
 * Official Google Play Core Immediate In-App Updates Coordinator.
 * - Checks Google Play on app launch & onResume()
 * - Launches full-screen Immediate Update prompt using ActivityResultLauncher<IntentSenderRequest>
 * - Automatically resumes stalled DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS flows
 * - Handles user cancellation cleanly without infinite prompt loops
 * - Handles sideloaded/debug builds gracefully without crashing
 */
class OrionInAppUpdateCoordinator(
    context: Context,
    private val updateResultLauncher: ActivityResultLauncher<IntentSenderRequest>
) {
    private val appUpdateManager: AppUpdateManager? = runCatching {
        AppUpdateManagerFactory.create(context.applicationContext)
    }.getOrNull()

    @Volatile
    private var cachedUpdateInfo: AppUpdateInfo? = null

    @Volatile
    private var userDeferredThisSession: Boolean = false

    fun checkForImmediateUpdate(isManualTrigger: Boolean = false) {
        if (isManualTrigger) {
            userDeferredThisSession = false
        }
        OrionInAppUpdateBus.publish {
            it.copy(
                status = InAppUpdateStatus.CHECKING,
                statusMessage = "Checking Google Play for ORION updates…"
            )
        }

        val manager = appUpdateManager
        if (manager == null) {
            OrionInAppUpdateBus.publish {
                it.copy(
                    status = InAppUpdateStatus.PLAY_UNAVAILABLE,
                    statusMessage = "Google Play Store is unavailable on this device.",
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            }
            return
        }

        runCatching {
            manager.appUpdateInfo
                .addOnSuccessListener { info ->
                cachedUpdateInfo = info
                val availability = info.updateAvailability()
                val immediateAllowed = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
                val availableCode = if (availability == UpdateAvailability.UPDATE_AVAILABLE ||
                    availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                ) {
                    info.availableVersionCode()
                } else {
                    null
                }

                val decision = OrionInAppUpdateBus.evaluateUpdateDecision(
                    updateAvailability = availability,
                    immediateAllowed = immediateAllowed,
                    userDeferredThisSession = userDeferredThisSession,
                    isManualTrigger = isManualTrigger
                )

                when (decision) {
                    ImmediateUpdateDecision.LAUNCH_IMMEDIATE,
                    ImmediateUpdateDecision.RESUME_IN_PROGRESS -> {
                        OrionInAppUpdateBus.publish {
                            it.copy(
                                status = InAppUpdateStatus.UPDATE_IN_PROGRESS,
                                availableVersionCode = availableCode,
                                statusMessage = "Update ready (build ${availableCode ?: "new"}) — launching Google Play full-screen update…",
                                lastCheckedAtMs = System.currentTimeMillis()
                            )
                        }
                        launchPlayImmediateFlow(info)
                    }
                    ImmediateUpdateDecision.SHOW_DEFERRED_BANNER -> {
                        OrionInAppUpdateBus.publish {
                            it.copy(
                                status = InAppUpdateStatus.USER_DEFERRED,
                                availableVersionCode = availableCode,
                                statusMessage = "ORION update (build ${availableCode ?: "new"}) is ready to install.",
                                lastCheckedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                    ImmediateUpdateDecision.UP_TO_DATE -> {
                        OrionInAppUpdateBus.publish {
                            it.copy(
                                status = InAppUpdateStatus.UP_TO_DATE,
                                availableVersionCode = null,
                                statusMessage = "ORION v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) is up to date.",
                                lastCheckedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                }
            }
                .addOnFailureListener { throwable ->
                    val errorCode = (throwable as? InstallException)?.errorCode
                    val (status, message) = OrionInAppUpdateBus.mapPlayErrorMessage(errorCode)
                    OrionInAppUpdateBus.publish {
                        it.copy(
                            status = status,
                            statusMessage = message,
                            lastCheckedAtMs = System.currentTimeMillis()
                        )
                    }
                }
        }.onFailure {
            OrionInAppUpdateBus.publish {
                it.copy(
                    status = InAppUpdateStatus.PLAY_UNAVAILABLE,
                    statusMessage = "Google Play In-App Updates API is unavailable on this device.",
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            }
        }
    }

    /**
     * Called from MainActivity.onResume() per official Android Play Core guidance
     * to resume any immediate update that stalled while the app was backgrounded.
     */
    fun resumeStalledUpdateIfNeeded() {
        val manager = appUpdateManager ?: return
        runCatching {
            manager.appUpdateInfo
                .addOnSuccessListener { info ->
                    cachedUpdateInfo = info
                    if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                        OrionInAppUpdateBus.publish {
                            it.copy(
                                status = InAppUpdateStatus.UPDATE_IN_PROGRESS,
                                availableVersionCode = info.availableVersionCode(),
                                statusMessage = "Resuming Google Play immediate update…"
                            )
                        }
                        launchPlayImmediateFlow(info)
                    }
                }
                .addOnFailureListener {
                    // Ignore silently on sideloaded/debug builds without Play Store
                }
        }
    }

    fun launchDeferredUpdateNow() {
        val info = cachedUpdateInfo
        if (info != null && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) {
            userDeferredThisSession = false
            launchPlayImmediateFlow(info)
        } else {
            checkForImmediateUpdate(isManualTrigger = true)
        }
    }

    fun handleActivityResult(resultCode: Int) {
        when (resultCode) {
            Activity.RESULT_OK -> {
                OrionInAppUpdateBus.publish {
                    it.copy(
                        status = InAppUpdateStatus.UP_TO_DATE,
                        statusMessage = "Google Play update completed."
                    )
                }
            }
            Activity.RESULT_CANCELED -> {
                userDeferredThisSession = true
                val available = cachedUpdateInfo?.availableVersionCode()
                OrionInAppUpdateBus.publish {
                    it.copy(
                        status = InAppUpdateStatus.USER_DEFERRED,
                        availableVersionCode = available,
                        statusMessage = "Update postponed — tap Update Now anytime to install the latest ORION build."
                    )
                }
            }
            else -> {
                userDeferredThisSession = true
                OrionInAppUpdateBus.publish {
                    it.copy(
                        status = InAppUpdateStatus.ERROR,
                        statusMessage = "Google Play update did not finish (code $resultCode). Tap Check for Updates to retry."
                    )
                }
            }
        }
    }

    private fun launchPlayImmediateFlow(info: AppUpdateInfo) {
        val manager = appUpdateManager ?: return
        runCatching {
            val options = AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()
            manager.startUpdateFlowForResult(info, updateResultLauncher, options)
        }.onFailure { err ->
            OrionInAppUpdateBus.publish {
                it.copy(
                    status = InAppUpdateStatus.ERROR,
                    statusMessage = "Could not launch Google Play update screen: ${err.localizedMessage ?: "unknown error"}"
                )
            }
        }
    }
}
