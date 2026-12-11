package com.example

import com.example.orion.bridge.AiProviderAdapter
import com.example.orion.bridge.BridgeObservationTurn
import com.example.orion.bridge.BridgeProviderConfig
import com.example.orion.bridge.BridgeProviderResponse
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationBridgeManager
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.OpenAiResponsesAdapter
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.bridge.StructuredActionParser
import com.example.orion.bridge.StructuredAiAction
import com.example.orion.core.ActionExecutionResult
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.ActionValidationStatus
import com.example.orion.engines.OrionActionValidator
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.vision.OrionVisionStateHolder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated JVM Acceptance Test Suite covering PROJECT ORION Acceptance Criteria A through J.
 */
class OrionBridgeAcceptanceTest {

    @Test
    fun testA_observationModesNeverCaptureContinuouslyWhenIdleAndRespectRetention() {
        OrionVisionStateHolder.purgeTemporaryScreenshots("test reset")
        OrionVisionStateHolder.setAutomationSessionActive(false)
        OrionVisionStateHolder.configurePolicies(
            observationMode = ObservationCaptureMode.ON_DEMAND,
            retentionPolicy = ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT
        )
        // On-demand mode must NOT capture passively without an explicit request
        assertFalse(OrionVisionStateHolder.shouldProcessIncomingProjectionFrame(nowMs = 10_000L, lastProcessedAtMs = 0L))

        // Explicit one-shot capture request IS allowed
        OrionVisionStateHolder.requestSingleCaptureFrame()
        assertTrue(OrionVisionStateHolder.shouldProcessIncomingProjectionFrame(nowMs = 10_000L, lastProcessedAtMs = 0L))
        // Immediately resets back to false after consuming one-shot trigger
        assertFalse(OrionVisionStateHolder.shouldProcessIncomingProjectionFrame(nowMs = 11_000L, lastProcessedAtMs = 10_000L))
    }

    @Test
    fun testB_openAiResponsesPayloadIncludesMultimodalScreenshotAndToolSchema() {
        val config = BridgeProviderConfig(
            providerType = BridgeProviderType.OPENAI,
            modelId = "gpt-4o",
            endpointUrl = "https://api.openai.com/v1/responses",
            apiKey = "test-not-real-key"
        )
        val turn = BridgeObservationTurn(
            objective = "Inspect Google Colab runtime",
            activePackage = "com.android.chrome",
            activeAppName = "Chrome",
            detectedEnvironment = "Google Colab Workspace",
            uiNodesSummary = listOf("Connect", "Runtime", "+ Code"),
            ocrText = "Google Colab • Connect",
            screenshotBase64Jpeg = "R0lGODlhAQABAAAAACw=",
            lastProviderResponseId = "resp_prev_123"
        )

        val payload = OpenAiResponsesAdapter.buildResponsesApiPayload(turn, config, stream = true)
        assertEquals("gpt-4o", payload["model"])
        assertEquals("resp_prev_123", payload["previous_response_id"])
        assertEquals(true, payload["store"])
        assertEquals(true, payload["stream"])

        @Suppress("UNCHECKED_CAST")
        val inputList = payload["input"] as List<Map<String, Any>>
        @Suppress("UNCHECKED_CAST")
        val content = inputList[0]["content"] as List<Map<String, Any>>
        assertEquals("input_text", content[0]["type"])
        assertEquals("input_image", content[1]["type"])
        assertTrue((content[1]["image_url"] as String).startsWith("data:image/jpeg;base64,"))

        @Suppress("UNCHECKED_CAST")
        val tools = payload["tools"] as List<Map<String, Any>>
        assertEquals("execute_android_action", tools[0]["name"])

        val serialized = OpenAiResponsesAdapter.buildResponsesApiPayloadJson(turn, config, stream = true)
        assertTrue(serialized.contains("\"previous_response_id\":\"resp_prev_123\""))
        assertTrue(serialized.contains("\"execute_android_action\""))
    }

    @Test
    fun testC_structuredActionParsesValidatesAndVerifiesScreenTransition() {
        val rawAiJson = """
            {
              "screen_interpretation": "Google Colab is open with a visible Connect button.",
              "action": "tap",
              "target": "Connect button",
              "reason": "Connect the Colab runtime",
              "requires_confirmation": false,
              "expected_change": "RAM"
            }
        """.trimIndent()

        val (interpretation, action) = StructuredActionParser.parseInterpretationAndAction(rawAiJson)
        assertTrue(interpretation.contains("Connect button"))
        assertNotNull(action)
        assertEquals("tap", action!!.action)
        assertEquals("Connect button", action.target)

        val step = action.toPlannedMissionStep(stepOrder = 1)
        val before = sampleColabScreen("Google Colab • Connect", "0x1111")
        val after = sampleColabScreen("Google Colab • RAM 1.2/12.7 GB • Disk 26/78 GB", "0x2222")

        val validation = OrionActionValidator().validate(step, before)
        assertEquals(ActionValidationStatus.VALID_AUTO, validation.status)

        val understanding = OrionUiUnderstandingEngine().understand(after)
        val verification = OrionVerificationEngine().verify(
            step = step,
            actionResult = ActionExecutionResult(true, "ACCESSIBILITY_NODE_CLICK", "Clicked Connect"),
            before = before,
            after = after,
            afterUnderstanding = understanding
        )
        assertTrue(verification.verified)
        assertTrue(verification.screenChanged)
        assertTrue(verification.matchedExpectedText)
    }

    @Test
    fun testD_and_E_colabStateIdentificationAndHarmlessPythonTestCellPlan() {
        val colabScreen = sampleColabScreen("colab.research.google.com • Tesla T4 • RAM • Disk • + Code", "0xA1")
        val understood = OrionUiUnderstandingEngine().understand(colabScreen)
        assertEquals("Google Colab Workspace", understood.detectedEnvironment)
        assertEquals("Tesla T4", understood.detectedGpuInfo)

        val testPlan = SpikeAutonomousWorkflow.buildColabVerificationTestPlan("https://colab.research.google.com/drive/demo")
        assertEquals(4, testPlan.size)
        assertTrue(testPlan[2].textPayload.contains("ORION_COLAB_VERIFY_OK"))
        assertEquals(ActionRiskLevel.SAFE_AUTO, testPlan[2].riskLevel)
    }

    @Test
    fun testF_pythonErrorDetectionFailsVerificationAndPreparesErrorForSameAiConversation() {
        val before = sampleColabScreen("Google Colab • Code cell ready", "0x10")
        val afterWithTraceback = sampleColabScreen(
            "Google Colab\nTraceback (most recent call last):\n  File \"<ipython-input-2>\", line 1\nZeroDivisionError: division by zero",
            "0x20"
        )
        val understood = OrionUiUnderstandingEngine().understand(afterWithTraceback)
        assertNotNull(understood.detectedPythonTraceback)
        assertTrue(understood.detectedPythonTraceback!!.contains("ZeroDivisionError"))

        val step = PlannedMissionStep(
            stepOrder = 4,
            title = "Run cell",
            rationale = "Execute test cell",
            actionType = ComputerUseActionType.CLICK_NODE,
            targetLabel = "Run cell",
            expectedPostCondition = "ORION_COLAB_VERIFY_OK"
        )
        val verification = OrionVerificationEngine().verify(
            step = step,
            actionResult = ActionExecutionResult(true, "ACCESSIBILITY_NODE_CLICK", "Tapped Run cell"),
            before = before,
            after = afterWithTraceback,
            afterUnderstanding = understood
        )
        assertFalse(verification.verified)
        assertNotNull(verification.failureDiagnosis)
    }

    @Test
    fun testG_and_H_providerConversationIdPreservedAcrossTurnsAndAppRestartWithoutLocalTranscript() = runBlocking {
        val capturedTurns = mutableListOf<BridgeObservationTurn>()
        val persistedPointers = mutableListOf<Triple<String, String, String>>()

        val fakeOpenAiAdapter = object : AiProviderAdapter {
            override val providerType: BridgeProviderType = BridgeProviderType.OPENAI
            private var seq = 0
            override suspend fun sendObservationTurn(
                turn: BridgeObservationTurn,
                config: BridgeProviderConfig,
                onStreamDelta: ((String) -> Unit)?
            ): BridgeProviderResponse {
                capturedTurns.add(turn)
                seq++
                return BridgeProviderResponse(
                    ok = true,
                    providerId = providerType.id,
                    modelId = config.modelId,
                    screenInterpretation = "Turn $seq observed ${turn.activeAppName}",
                    structuredAction = StructuredAiAction(action = "observe", reason = "Verify state"),
                    returnedConversationId = turn.providerConversationId ?: "conv_openai_999",
                    returnedResponseId = "resp_openai_$seq",
                    httpStatusCode = 200,
                    supportsServerSideState = true
                )
            }
        }

        val config = BridgeProviderConfig(
            providerType = BridgeProviderType.OPENAI,
            modelId = "gpt-4o",
            endpointUrl = "https://api.openai.com/v1/responses",
            apiKey = "sk-test"
        )

        val managerBeforeRestart = ConversationBridgeManager(
            adapters = mapOf(BridgeProviderType.OPENAI to fakeOpenAiAdapter),
            onPersistConversationPointer = { p, c, r -> persistedPointers.add(Triple(p, c, r)) }
        )

        // Turn 1 establishes provider-owned conversation ID
        val r1 = managerBeforeRestart.sendObservationToSelectedProvider(
            BridgeObservationTurn("Open Colab", "com.android.chrome", "Chrome", "Google Colab Workspace", emptyList(), ""),
            config
        )
        assertTrue(r1.ok)
        assertEquals("conv_openai_999", r1.returnedConversationId)
        assertEquals("resp_openai_1", r1.returnedResponseId)

        // Turn 2 MUST pass the exact same conversationId & previous_response_id back to OpenAI
        val r2 = managerBeforeRestart.sendObservationToSelectedProvider(
            BridgeObservationTurn("Connect runtime", "com.android.chrome", "Chrome", "Google Colab Workspace", emptyList(), ""),
            config
        )
        assertTrue(r2.ok)
        assertEquals("conv_openai_999", capturedTurns[1].providerConversationId)
        assertEquals("resp_openai_1", capturedTurns[1].lastProviderResponseId)

        // Simulate ORION process restart: fresh ConversationBridgeManager hydrated ONLY from opaque pointer
        val (_, savedConvId, savedRespId) = persistedPointers.last()
        val managerAfterRestart = ConversationBridgeManager(
            adapters = mapOf(BridgeProviderType.OPENAI to fakeOpenAiAdapter)
        )
        managerAfterRestart.hydrateFromPreferences(
            providerType = BridgeProviderType.OPENAI,
            modelId = "gpt-4o",
            ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
            hasApiKey = true,
            savedConversationId = savedConvId,
            savedLastResponseId = savedRespId
        )
        assertEquals("conv_openai_999", managerAfterRestart.sessionState.value.providerConversationId)
        assertEquals("resp_openai_2", managerAfterRestart.sessionState.value.lastProviderResponseId)
        assertEquals(0, managerAfterRestart.sessionState.value.turnCount) // No duplicated local chat transcript
    }

    @Test
    fun testI_and_J_validatorDistinguishesUnsupportedOperationsAndEnforcesSafetyLocks() {
        val validator = OrionActionValidator()
        val screen = sampleColabScreen("Google Colab", "0x33")

        // Unsupported action is explicitly marked UNSUPPORTED, never COMPLETED
        val unsupportedStep = StructuredAiAction(
            action = "unsupported",
            reason = "Direct undocumented Colab backend API requested",
            unsupportedReason = "ORION operates only through visible UI automation or official APIs."
        ).toPlannedMissionStep(1)

        val unsupportedValidation = validator.validate(unsupportedStep, screen)
        assertEquals(ActionValidationStatus.UNSUPPORTED, unsupportedValidation.status)

        val verification = OrionVerificationEngine().verify(
            step = unsupportedStep,
            actionResult = ActionExecutionResult(
                executed = false,
                methodUsed = "UNSUPPORTED_OPERATION",
                outcomeSummary = unsupportedValidation.reason,
                isUnsupported = true
            ),
            before = screen,
            after = screen,
            afterUnderstanding = OrionUiUnderstandingEngine().understand(screen)
        )
        assertFalse(verification.verified)
        assertTrue(verification.isUnsupported)

        // Destructive SPIKE teacher weights overwrite is blocked by Original Weights Protection Lock
        val destructiveStep = PlannedMissionStep(
            stepOrder = 2,
            title = "Clean teacher folder",
            rationale = "Remove old files",
            actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
            textPayload = "import shutil; shutil.rmtree('/content/drive/MyDrive/SPIKE/teacher_student_v2/teacher/')"
        )
        val blocked = validator.validate(destructiveStep, screen, preserveOriginalWeightsLock = true)
        assertEquals(ActionValidationStatus.UNSUPPORTED, blocked.status)

        // Blind tap with no target label, no resource ID, and no coordinates requests clarification instead of tapping randomly
        val blindTap = PlannedMissionStep(
            stepOrder = 3,
            title = "Tap something",
            rationale = "Guess control",
            actionType = ComputerUseActionType.CLICK_NODE
        )
        val clarification = validator.validate(blindTap, screen)
        assertEquals(ActionValidationStatus.NEEDS_CLARIFICATION, clarification.status)
        assertNull(verification.evidenceSummary.takeIf { it.contains("COMPLETED") })
    }

    private fun sampleColabScreen(text: String, hash: String) = ObservedScreenState(
        activePackage = "com.android.chrome",
        activeAppName = "Chrome",
        hierarchyHash = hash,
        ocrHash = hash,
        nodes = emptyList(),
        ocrText = text,
        combinedVisibleText = text,
        isAccessibilityConnected = true,
        isMediaProjectionActive = true,
        sensitiveAuthDetected = false,
        sensitiveAuthReason = null,
        capturedAtMs = 1000L,
        hasScreenshotFrame = true
    )
}
