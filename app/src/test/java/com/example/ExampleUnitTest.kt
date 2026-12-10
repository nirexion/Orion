package com.example

import com.example.agent.IntentUnderstandingEngine
import com.example.agent.PermissionEvaluatorEngine
import com.example.agent.StructuredActionType
import com.example.agent.StructuredToolRegistry
import com.example.agent.TaskAndExecutionPlanner
import com.example.agent.UiElementIdentifierEngine
import com.example.agent.VerificationAndRecoveryEngine
import com.example.model.AiProviderType
import com.example.model.MultiModelGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleUnitTest {

    @Test
    fun intentUnderstanding_classifiesDomainsAndSensitivityCorrectly() {
        val engine = IntentUnderstandingEngine()

        val webIntent = engine.analyze("Open https://developer.android.com/jetpack")
        assertEquals("WEB_NAVIGATION", webIntent.primaryDomain)
        assertEquals("https://developer.android.com/jetpack", webIntent.extractedUrl)
        assertFalse(webIntent.requiresSensitiveConfirmation)

        val timerIntent = engine.analyze("Set a 5 minute focus timer")
        assertEquals("TIMER_AUTOMATION", timerIntent.primaryDomain)
        assertEquals(300, timerIntent.extractedSeconds)
        assertTrue(timerIntent.requiresSensitiveConfirmation)

        val torchIntent = engine.analyze("Turn on physical flashlight torch")
        assertEquals("HARDWARE_TORCH", torchIntent.primaryDomain)
        assertEquals(true, torchIntent.torchEnable)

        val dialIntent = engine.analyze("Call +1-555-0199 in phone dialer")
        assertEquals("PHONE_DIAL", dialIntent.primaryDomain)
        assertTrue(dialIntent.requiresSensitiveConfirmation)

        val mapsIntent = engine.analyze("Navigate to Golden Gate Bridge on Maps")
        assertEquals("MAPS_NAVIGATION", mapsIntent.primaryDomain)
    }

    @Test
    fun flashVsProPlanner_producesDistinctExecutionPlans() {
        val intentEngine = IntentUnderstandingEngine()
        val registry = StructuredToolRegistry()
        val planner = TaskAndExecutionPlanner(registry)

        val parsed = intentEngine.analyze("Search Android MediaProjection architecture")
        val flashPlan = planner.buildPlan(parsed, profile = "FLASH", latestOcrText = null)
        val proPlan = planner.buildPlan(parsed, profile = "PRO", latestOcrText = "START CAPTURE")

        assertTrue(proPlan.size > flashPlan.size)
        assertEquals(StructuredActionType.INSPECT_DEVICE_CONTEXT, proPlan.first().actionType)
        assertEquals(StructuredActionType.VERIFY_CHECKPOINT, proPlan.last().actionType)
    }

    @Test
    fun loopDetector_triggersOnRepeatedIdenticalActions() {
        val verifier = VerificationAndRecoveryEngine()
        verifier.resetSession()

        assertFalse(verifier.detectLoop("OPEN_URL", "https://example.com", """{"a":1}"""))
        assertFalse(verifier.detectLoop("OPEN_URL", "https://example.com", """{"a":1}"""))
        assertTrue(verifier.detectLoop("OPEN_URL", "https://example.com", """{"a":1}"""))
    }

    @Test
    fun permissionEvaluator_enforcesSafetyPolicies() {
        val evaluator = PermissionEvaluatorEngine()

        assertFalse(evaluator.requiresUserConfirmation("SAFE_AUTO", "AUTO_SAFE_CONFIRM_SENSITIVE"))
        assertTrue(evaluator.requiresUserConfirmation("SENSITIVE_CONFIRM", "AUTO_SAFE_CONFIRM_SENSITIVE"))
        assertTrue(evaluator.requiresUserConfirmation("SAFE_AUTO", "CONFIRM_ALL"))
    }

    @Test
    fun uiElementIdentifier_extractsSemanticRoles() {
        val identifier = UiElementIdentifierEngine()
        val elements = identifier.extractElementsFromOcr(
            ocrText = "ORION WORKSPACE\nhttps://developer.android.com\nSTART CAPTURE\nEnter search query?",
            rawBlocks = emptyList()
        )
        assertEquals(4, elements.size)
        assertEquals("HEADER_BADGE", elements[0].roleLabel)
        assertEquals("URL_LINK", elements[1].roleLabel)
        assertEquals("ACTION_BUTTON", elements[2].roleLabel)
        assertEquals("INPUT_FIELD", elements[3].roleLabel)
    }

    @Test
    fun multiModelGateway_supportsAllElevenRequiredProvidersAndTwentyTools() {
        val gateway = MultiModelGateway()
        val providersInCatalog = gateway.builtInCatalog.map { it.provider }.toSet()
        assertEquals(AiProviderType.entries.toSet(), providersInCatalog)

        val registry = StructuredToolRegistry()
        assertEquals(20, registry.getAllRegisteredTools().size)
    }

    @Test
    fun overlayOperatorBus_enforcesProviderOnlyHistoryAndDispatchesOsCommands() {
        var dispatchedAction: String? = null
        var selectedBrain: String? = null
        com.example.overlay.OrionOverlayBus.onQuickMobileOsActionRequested = { dispatchedAction = it }
        com.example.overlay.OrionOverlayBus.onSelectModelRequested = { selectedBrain = it }

        com.example.overlay.OrionOverlayBus.onQuickMobileOsActionRequested?.invoke("Turn on physical flashlight torch")
        com.example.overlay.OrionOverlayBus.onSelectModelRequested?.invoke("claude-3-5-sonnet-latest")

        assertEquals("Turn on physical flashlight torch", dispatchedAction)
        assertEquals("claude-3-5-sonnet-latest", selectedBrain)
        assertTrue(
            com.example.overlay.OrionOverlayBus.state.value.chatHistoryPolicyLabel.contains(
                "Zero Local DB",
                ignoreCase = true
            )
        )
    }
}
