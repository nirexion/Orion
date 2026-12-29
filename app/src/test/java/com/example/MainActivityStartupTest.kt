package com.example

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityStartupTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_launchesWithoutCrashingAndRendersUi() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Device Control for", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("MCP Device Bridge", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        val rendered =
            composeRule.onAllNodesWithText("Device Control for", substring = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("MCP Device Bridge", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        assertTrue("Expected Onboarding or Home Dashboard UI to render after launch", rendered)
    }
}
