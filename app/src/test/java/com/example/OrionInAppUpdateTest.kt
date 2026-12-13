package com.example

import com.example.orion.update.ImmediateUpdateDecision
import com.example.orion.update.InAppUpdateStatus
import com.example.orion.update.OrionInAppUpdateBus
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.UpdateAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OrionInAppUpdateTest {

    @Before
    fun setUp() {
        OrionInAppUpdateBus.resetForTest()
    }

    @Test
    fun immediateUpdateLaunchesWhenAvailableAndNotDeferred() {
        val decision = OrionInAppUpdateBus.evaluateUpdateDecision(
            updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
            immediateAllowed = true,
            userDeferredThisSession = false,
            isManualTrigger = false
        )
        assertEquals(ImmediateUpdateDecision.LAUNCH_IMMEDIATE, decision)
    }

    @Test
    fun deferredUpdateShowsRecoveryBannerOnAutoCheckButLaunchesOnManualTrigger() {
        val autoDecision = OrionInAppUpdateBus.evaluateUpdateDecision(
            updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
            immediateAllowed = true,
            userDeferredThisSession = true,
            isManualTrigger = false
        )
        assertEquals(ImmediateUpdateDecision.SHOW_DEFERRED_BANNER, autoDecision)

        val manualDecision = OrionInAppUpdateBus.evaluateUpdateDecision(
            updateAvailability = UpdateAvailability.UPDATE_AVAILABLE,
            immediateAllowed = true,
            userDeferredThisSession = true,
            isManualTrigger = true
        )
        assertEquals(ImmediateUpdateDecision.LAUNCH_IMMEDIATE, manualDecision)
    }

    @Test
    fun stalledUpdateAlwaysResumesImmediateFlow() {
        val decision = OrionInAppUpdateBus.evaluateUpdateDecision(
            updateAvailability = UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS,
            immediateAllowed = true,
            userDeferredThisSession = true,
            isManualTrigger = false
        )
        assertEquals(ImmediateUpdateDecision.RESUME_IN_PROGRESS, decision)
    }

    @Test
    fun sideloadedOrNonPlayInstallMapsToClearPlayUnavailableMessage() {
        val (status, message) = OrionInAppUpdateBus.mapPlayErrorMessage(
            InstallErrorCode.ERROR_APP_NOT_OWNED
        )
        assertEquals(InAppUpdateStatus.PLAY_UNAVAILABLE, status)
        assertTrue(message.contains("Google Play"))
    }
}
