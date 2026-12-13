package com.example

import com.example.orion.bridge.BridgeObservationTurn
import com.example.orion.bridge.BridgeProviderConfig
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationBridgeManager
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.OrionSafetyPolicyEvaluator
import com.example.orion.core.OrionWorkflowRuntimeSnapshot
import com.example.orion.core.PlannedMissionStep
import com.example.orion.core.SensitiveActionCategory
import com.example.orion.engines.ActionValidationStatus
import com.example.orion.engines.OrionActionValidator
import com.example.orion.mcp.AndroidMcpToolExecutor
import com.example.orion.spike.HttpSpikeAdapter
import com.example.orion.spike.SpikeConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Comprehensive JVM Verification Suite for ORION's Universal Android AI Automation Platform:
 * - Autonomy Levels 0-4 & Sensitive Action Policy enforcement
 * - Original SPIKE Weights & Checkpoints Protection Lock
 * - Real loopback HTTP tests for HttpSpikeAdapter (health check, reasoning, context bounds, unreachable)
 * - Multi-model Provider Architecture (SPIKE registration + external screen transmission consent guard)
 * - Audit log token redaction & workflow runtime snapshot serialization
 */
class OrionUniversalPlatformTest {

    private val validator = OrionActionValidator()
    private val neutralScreen = ObservedScreenState(
        activePackage = "com.android.chrome",
        activeAppName = "Chrome",
        hierarchyHash = "hash-ui-1",
        ocrHash = "hash-ocr-1",
        nodes = emptyList(),
        ocrText = "Search or type web address",
        combinedVisibleText = "Search or type web address",
        isAccessibilityConnected = true,
        isMediaProjectionActive = true,
        sensitiveAuthDetected = false,
        sensitiveAuthReason = null,
        capturedAtMs = 1_700_000_000_000L
    )

    @Test
    fun autonomyLevelsZeroThroughFourEnforceExactSafetyPolicies() {
        val safeTap = PlannedMissionStep(
            stepOrder = 1,
            title = "Tap Search bar",
            rationale = "Focus search box",
            actionType = ComputerUseActionType.CLICK_NODE,
            targetLabel = "Search",
            riskLevel = ActionRiskLevel.SAFE_AUTO
        )
        val observeStep = PlannedMissionStep(
            stepOrder = 1,
            title = "Observe screen",
            rationale = "Inspect UI",
            actionType = ComputerUseActionType.WAIT_AND_OBSERVE,
            riskLevel = ActionRiskLevel.SAFE_AUTO
        )

        // Level 0: Observe Only blocks device mutations, allows observation
        val l0Tap = validator.validate(safeTap, neutralScreen, autonomyLevel = AutonomyLevel.LEVEL_0_OBSERVE_ONLY)
        assertEquals(ActionValidationStatus.UNSUPPORTED, l0Tap.status)
        val l0Obs = validator.validate(observeStep, neutralScreen, autonomyLevel = AutonomyLevel.LEVEL_0_OBSERVE_ONLY)
        assertEquals(ActionValidationStatus.VALID_AUTO, l0Obs.status)

        // Level 1: Assisted requires confirmation even for low-risk taps
        val l1Tap = validator.validate(safeTap, neutralScreen, autonomyLevel = AutonomyLevel.LEVEL_1_ASSISTED)
        assertEquals(ActionValidationStatus.REQUIRES_CONFIRMATION, l1Tap.status)

        // Level 2, 3, 4: Low-risk tap runs automatically
        listOf(
            AutonomyLevel.LEVEL_2_CONTROLLED,
            AutonomyLevel.LEVEL_3_TRUSTED_WORKFLOWS,
            AutonomyLevel.LEVEL_4_ADVANCED_AUTONOMY
        ).forEach { level ->
            val out = validator.validate(safeTap, neutralScreen, autonomyLevel = level)
            assertEquals("Expected VALID_AUTO at ${level.title}", ActionValidationStatus.VALID_AUTO, out.status)
        }
    }

    @Test
    fun sensitiveActionsAlwaysRequireConfirmationEvenAtLevel4() {
        val sensitiveCases = listOf(
            "Confirm payment $49" to SensitiveActionCategory.PAYMENT_OR_FINANCIAL,
            "Send SMS to Alice" to SensitiveActionCategory.SEND_COMMUNICATION,
            "Delete all downloads" to SensitiveActionCategory.DELETE_OR_DESTRUCTIVE,
            "Open security settings and disable lock" to SensitiveActionCategory.SECURITY_OR_SETTINGS,
            "Authorize Google Drive OAuth" to SensitiveActionCategory.ACCOUNT_OR_AUTH
        )

        sensitiveCases.forEach { (title, expectedCategory) ->
            assertEquals(expectedCategory, OrionSafetyPolicyEvaluator.detectSensitiveCategory(title))
            val step = PlannedMissionStep(
                stepOrder = 1,
                title = title,
                rationale = "User requested",
                actionType = ComputerUseActionType.CLICK_NODE,
                targetLabel = title,
                riskLevel = ActionRiskLevel.SAFE_AUTO // even if model mislabels it as SAFE_AUTO
            )
            val outcome = validator.validate(
                step = step,
                observed = neutralScreen,
                autonomyLevel = AutonomyLevel.LEVEL_4_ADVANCED_AUTONOMY
            )
            assertEquals(
                "Expected REQUIRES_CONFIRMATION for $title at Level 4",
                ActionValidationStatus.REQUIRES_CONFIRMATION,
                outcome.status
            )
        }
    }

    @Test
    fun originalSpikeWeightsProtectionLockBlocksDestructiveWeightMutation() {
        val destructiveStep = PlannedMissionStep(
            stepOrder = 1,
            title = "Clean checkpoint folder",
            rationale = "Run command",
            actionType = ComputerUseActionType.INPUT_TEXT,
            targetLabel = "Terminal",
            textPayload = "rm -rf teacher/checkpoint_best.pt",
            riskLevel = ActionRiskLevel.SAFE_AUTO
        )
        val outcome = validator.validate(
            step = destructiveStep,
            observed = neutralScreen,
            preserveOriginalWeightsLock = true,
            autonomyLevel = AutonomyLevel.LEVEL_4_ADVANCED_AUTONOMY
        )
        assertEquals(ActionValidationStatus.UNSUPPORTED, outcome.status)
        assertTrue(outcome.reason.contains("Protection Lock"))
    }

    @Test
    fun spikeAdapterHealthCheckAndReasoningWorkAgainstLiveLoopbackEndpoint() = runBlocking {
        val executor = Executors.newCachedThreadPool()
        val serverSocket = ServerSocket(0)
        val port = serverSocket.localPort
        val running = AtomicBoolean(true)

        executor.submit {
            while (running.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                executor.submit {
                    client.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine().orEmpty()
                        var contentLength = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.lowercase().startsWith("content-length:")) {
                                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            reader.read(buf, 0, contentLength)
                        }

                        val (status, contentType, body) = when {
                            requestLine.startsWith("GET /health") -> Triple(
                                "200 OK",
                                "application/json",
                                """{"status":"ok","model":"spike-v2-personal"}"""
                            )
                            requestLine.startsWith("POST /v1/chat/completions") -> Triple(
                                "200 OK",
                                "application/json",
                                """{"choices":[{"message":{"content":"{\"interpretation\":\"Chrome search bar is visible\",\"plan_steps\":[\"Focus search bar\",\"Type Python tutorials\"],\"action\":\"tap\",\"target\":\"Search or type web address\",\"reason\":\"Focus Chrome address bar\",\"expected_change\":\"Keyboard appears\",\"requires_confirmation\":false}"}}]}"""
                            )
                            else -> Triple("404 Not Found", "application/json", """{"error":"not found"}""")
                        }
                        val bytes = body.toByteArray(StandardCharsets.UTF_8)
                        val resp = "HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(resp.toByteArray(StandardCharsets.UTF_8))
                        sock.getOutputStream().write(bytes)
                        sock.getOutputStream().flush()
                    }
                }
            }
        }

        try {
            val adapter = HttpSpikeAdapter()
            val config = SpikeConfig(
                endpointUrl = "http://127.0.0.1:$port/v1/chat/completions",
                modelId = "spike-v2-personal",
                contextTokenLimit = 1024,
                maxRetries = 0,
                enableStreaming = false
            )

            // 1. Live loopback health check
            val health = adapter.checkHealth(config)
            assertTrue(health.reachable)
            assertEquals(200, health.httpStatusCode)
            assertTrue(health.detectedModels.contains("spike-v2-personal"))

            // 2. Live reasoning step parsing structured tool action
            val turn = BridgeObservationTurn(
                objective = "Open Chrome and search for Python tutorials",
                activePackage = "com.android.chrome",
                activeAppName = "Chrome",
                detectedEnvironment = "Chrome Browser",
                uiNodesSummary = listOf("EditText | label='Search or type web address' | clickable"),
                ocrText = "Search or type web address",
                turnIndex = 1
            )
            val response = adapter.reasonNextStep(turn, config)
            assertTrue(response.ok)
            assertEquals(BridgeProviderType.SPIKE.id, response.providerId)
            assertNotNull(response.structuredAction)
            assertEquals("tap", response.structuredAction?.action)
            assertEquals("Search or type web address", response.structuredAction?.target)

            // 3. Context limit truncation test (oversized UI tree + OCR exceeds 512-token charBudget)
            val oversizedTurn = turn.copy(
                uiNodesSummary = List(28) { idx -> "Node_$idx | label='${"X".repeat(80)}' | clickable" },
                ocrText = "A".repeat(12_000)
            )
            val boundedPrompt = HttpSpikeAdapter.buildBoundedSpikePrompt(oversizedTurn, contextTokenLimit = 512)
            assertTrue(boundedPrompt.length <= 1600)
            assertTrue(boundedPrompt.contains("[TRUNCATED_TO_CONTEXT_LIMIT]"))
        } finally {
            running.set(false)
            runCatching { serverSocket.close() }
            executor.shutdownNow()
        }
    }

    @Test
    fun spikeAdapterReportsUnreachableHonestlyWithoutFakeFallback() = runBlocking {
        val adapter = HttpSpikeAdapter()
        val deadConfig = SpikeConfig(
            endpointUrl = "http://127.0.0.1:1/v1/chat/completions",
            modelId = "spike-local",
            maxRetries = 0,
            timeoutMs = 5_000L
        )
        val health = adapter.checkHealth(deadConfig)
        assertFalse(health.reachable)
        assertTrue(health.message.contains("SPIKE unreachable"))

        val turn = BridgeObservationTurn(
            objective = "Open Settings",
            activePackage = "com.android.launcher",
            activeAppName = "Home",
            detectedEnvironment = "Launcher",
            uiNodesSummary = emptyList(),
            ocrText = "Home",
            turnIndex = 1
        )
        val resp = adapter.reasonNextStep(turn, deadConfig)
        assertFalse(resp.ok)
        assertEquals("SPIKE_UNREACHABLE", resp.errorCode)
        assertEquals(null, resp.structuredAction)
    }

    @Test
    fun multiProviderManagerRegistersSpikeAndEnforcesExternalScreenConsent() = runBlocking {
        val manager = ConversationBridgeManager()
        val turn = BridgeObservationTurn(
            objective = "Read current screen",
            activePackage = "com.android.chrome",
            activeAppName = "Chrome",
            detectedEnvironment = "Chrome",
            uiNodesSummary = emptyList(),
            ocrText = "Visible screen content",
            turnIndex = 1
        )

        // External cloud provider (OpenAI) MUST be blocked when allowExternalScreenTransmission = false
        val blockedCloudConfig = BridgeProviderConfig(
            providerType = BridgeProviderType.OPENAI,
            modelId = "gpt-4.1-mini",
            endpointUrl = BridgeProviderType.OPENAI.defaultEndpoint,
            apiKey = "test_key_placeholder",
            allowExternalScreenTransmission = false
        )
        val blockedResp = manager.sendObservationToSelectedProvider(turn, blockedCloudConfig)
        assertFalse(blockedResp.ok)
        assertEquals("EXTERNAL_CONSENT_REQUIRED", blockedResp.errorCode)

        // Local SPIKE provider is registered and does not trigger EXTERNAL_CONSENT_REQUIRED
        val localSpikeConfig = BridgeProviderConfig(
            providerType = BridgeProviderType.SPIKE,
            modelId = "spike-local",
            endpointUrl = "http://127.0.0.1:1/v1/chat/completions",
            apiKey = null,
            allowExternalScreenTransmission = false
        )
        val spikeResp = manager.sendObservationToSelectedProvider(turn, localSpikeConfig)
        assertFalse(spikeResp.ok)
        assertEquals("SPIKE_UNREACHABLE", spikeResp.errorCode) // Reached adapter, not blocked by cloud consent
    }

    @Test
    fun auditTokenRedactionAndWorkflowStatusJsonAreSafeAndStructured() {
        val raw = "Auth failed for Bearer orion_mcp_AbCdEf1234567890 and key sk-proj-1234567890abcdef and AIzaSyA1234567890abcdef"
        val redacted = AndroidMcpToolExecutor.redactSensitiveTokens(raw)
        assertFalse(redacted.contains("orion_mcp_AbCdEf"))
        assertFalse(redacted.contains("sk-proj-1234567890"))
        assertFalse(redacted.contains("AIzaSyA1234567890"))
        assertTrue(redacted.contains("[REDACTED_TOKEN]"))

        val snapshot = OrionWorkflowRuntimeSnapshot(
            workflowId = "wf-1234abcd",
            goal = "Open Chrome and search \"Python\"",
            state = "RUNNING",
            providerLabel = "SPIKE",
            currentStep = 2,
            totalSteps = 5,
            maxSteps = 15,
            recoveryAttempts = 1,
            lastActionSummary = "Typed query",
            history = listOf("Opened Chrome", "Focused search")
        )
        val json = snapshot.toStatusJson()
        assertTrue(json.contains("\"workflow_id\": \"wf-1234abcd\""))
        assertTrue(json.contains("\"state\": \"RUNNING\""))
        assertTrue(json.contains("\"provider\": \"SPIKE\""))
        assertTrue(json.contains("\"recovery_attempts\": 1"))
    }
}
