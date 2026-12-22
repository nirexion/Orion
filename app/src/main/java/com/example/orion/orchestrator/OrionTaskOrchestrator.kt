package com.example.orion.orchestrator

import android.content.Context
import com.example.agent.OrionCheckpointWorker
import com.example.agent.OrionTaskForegroundService
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.OrionDao
import com.example.orion.bridge.BridgeObservationTurn
import com.example.orion.bridge.BridgeProviderConfig
import com.example.orion.bridge.ConversationBridgeManager
import com.example.orion.core.ActionExecutionResult
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.AgentLoopPhase
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.core.OrionWorkflowRuntimeSnapshot
import com.example.orion.core.PendingApprovalRequest
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.ActionValidationStatus
import com.example.orion.engines.OrionActionEngine
import com.example.orion.engines.OrionActionValidator
import com.example.orion.engines.OrionObservationEngine
import com.example.orion.engines.OrionRecoveryEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.orion.reasoning.AiProviderConfig
import com.example.orion.reasoning.OrionReasoningEngine
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.orion.spike.SpikeWorkspaceSnapshot
import com.example.vision.OrionVisionStateHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bidirectional AI-to-Android-to-Google-Colab Task Orchestrator.
 *
 * Implements the closed-loop computer-use bridge:
 * OBSERVE -> SEND OBSERVATION TO SELECTED AI -> REASON -> RECEIVE STRUCTURED ACTION ->
 * VALIDATE -> EXECUTE -> VERIFY -> SEND RESULT TO SAME AI CONVERSATION -> CONTINUE
 *
 * Operational guarantees:
 * - Room stores ONLY operational tasks, step checkpoints, and audit logs — NEVER chat transcripts.
 * - Preserves the selected provider's conversationId / previous_response_id across every turn.
 * - Clearly distinguishes UNSUPPORTED operations from COMPLETED steps.
 * - Enforces OrionActionValidator + mandatory user approvals + Emergency Stop.
 */
class OrionTaskOrchestrator(
    private val context: Context,
    private val dao: OrionDao,
    private val bridgeManager: ConversationBridgeManager,
    private val scope: CoroutineScope
) {
    private val observationEngine = OrionObservationEngine(context)
    private val uiUnderstandingEngine = OrionUiUnderstandingEngine()
    private val reasoningEngine = OrionReasoningEngine()
    private val actionValidator = OrionActionValidator()
    private val actionEngine = OrionActionEngine(context)
    private val verificationEngine = OrionVerificationEngine()
    private val recoveryEngine = OrionRecoveryEngine()

    private val _commandCenterState = MutableStateFlow(CommandCenterUiState())
    val commandCenterState: StateFlow<CommandCenterUiState> = _commandCenterState.asStateFlow()

    private val _spikeWorkspace = MutableStateFlow(SpikeWorkspaceSnapshot())
    val spikeWorkspace: StateFlow<SpikeWorkspaceSnapshot> = _spikeWorkspace.asStateFlow()

    private var activeExecutionJob: Job? = null
    private var approvalDeferred: CompletableDeferred<Boolean>? = null
    @Volatile
    private var pausedFlag: Boolean = false
    @Volatile
    private var emergencyStoppedFlag: Boolean = false
    @Volatile
    private var preserveOriginalWeightsLock: Boolean = true
    @Volatile
    private var activeAutonomyLevel: AutonomyLevel = AutonomyLevel.LEVEL_2_CONTROLLED
    @Volatile
    private var activeWorkflowId: String = ""

    fun updateAutonomyLevel(level: AutonomyLevel) {
        activeAutonomyLevel = level
    }

    fun updateSpikeConfig(colabUrl: String, driveRootPath: String, preserveWeights: Boolean = true) {
        preserveOriginalWeightsLock = preserveWeights
        _spikeWorkspace.value = _spikeWorkspace.value.copy(
            colabNotebookUrl = colabUrl.trim().ifBlank { "https://colab.research.google.com/" },
            driveRootPath = driveRootPath.trim().ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" },
            preserveOriginalWeightsLocked = preserveWeights
        )
    }

    fun refreshLiveObservationNow(requestVisualFrame: Boolean = false) {
        val observed = observationEngine.observeCurrentScreen(requestVisualFrame = requestVisualFrame)
        val understanding = uiUnderstandingEngine.understand(observed)
        _spikeWorkspace.value = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
            current = _spikeWorkspace.value,
            observedText = observed.combinedVisibleText,
            understanding = understanding
        )
        _commandCenterState.value = _commandCenterState.value.copy(
            currentAppLabel = observed.activeAppName,
            observedScreenSummary = understanding.stateSummary
        )
    }

    /**
     * Single-turn multimodal bridge check (Acceptance Test B):
     * Captures the authorized Android screen (Accessibility + OCR + JPEG screenshot if MediaProjection active)
     * and transmits it to the selected AI provider in the SAME provider conversation.
     */
    fun observeAndSendToSelectedAi(
        objective: String,
        bridgeConfig: BridgeProviderConfig
    ) {
        scope.launch(Dispatchers.IO) {
            updatePhase(
                phase = AgentLoopPhase.OBSERVING,
                reasoning = "Capturing authorized screen observation for ${bridgeConfig.providerType.displayName}…"
            )
            if (OrionVisionStateHolder.state.value.isLiveMediaProjectionActive) {
                OrionVisionStateHolder.requestSingleCaptureFrame()
                delay(450L)
            }
            val observed = observationEngine.observeCurrentScreen()
            val understanding = uiUnderstandingEngine.understand(observed)
            val screenshotBase64 = OrionVisionStateHolder.consumeScreenshotBase64ForAiTransmission()

            updatePhase(
                phase = AgentLoopPhase.PLANNING,
                appLabel = observed.activeAppName,
                screenSummary = understanding.stateSummary,
                reasoning = "Transmitting sanitized screen observation (${if (screenshotBase64 != null) "screenshot + UI tree" else "UI tree + OCR"}) to ${bridgeConfig.providerType.displayName}…"
            )

            val turn = BridgeObservationTurn(
                objective = objective.ifBlank { "Inspect the current Android screen and identify the active app, Colab state, or next safe action." },
                activePackage = observed.activePackage,
                activeAppName = observed.activeAppName,
                detectedEnvironment = understanding.detectedEnvironment,
                uiNodesSummary = understanding.availableControlsSummary,
                ocrText = observed.ocrText,
                screenshotBase64Jpeg = screenshotBase64,
                detectedErrorSummary = understanding.detectedCudaError
                    ?: understanding.detectedVocabOrTensorMismatch
                    ?: understanding.detectedMissingFileOrModule
                    ?: understanding.detectedPythonTraceback
            )

            val response = bridgeManager.sendObservationToSelectedProvider(turn, bridgeConfig)
            val nextActionText = response.structuredAction?.let {
                "${it.action.uppercase()}: ${it.target.ifBlank { it.reason }}"
            } ?: if (response.ok) "Observation acknowledged by ${bridgeConfig.providerType.displayName}" else "Bridge error (${response.errorCode})"

            logAudit(
                taskId = _commandCenterState.value.activeMissionId ?: 0L,
                stepOrder = bridgeManager.sessionState.value.turnCount,
                component = "Conversation Bridge (${bridgeConfig.providerType.id})",
                eventType = if (response.ok) "AI_OBSERVATION_TURN" else "AI_BRIDGE_ERROR",
                summary = if (response.ok) response.screenInterpretation else (response.errorMessage ?: response.screenInterpretation),
                evidence = "convId=${response.returnedConversationId.orEmpty()}, hasScreenshot=${screenshotBase64 != null}, action=${response.structuredAction?.action.orEmpty()}"
            )

            _commandCenterState.value = _commandCenterState.value.copy(
                phase = if (response.ok) AgentLoopPhase.IDLE else AgentLoopPhase.FAILED,
                currentAppLabel = observed.activeAppName,
                observedScreenSummary = understanding.stateSummary,
                aiReasoningSummary = if (response.ok) {
                    response.screenInterpretation
                } else {
                    response.errorMessage ?: response.screenInterpretation
                },
                plannedNextAction = nextActionText,
                activeReasoningProviderLabel = "${bridgeConfig.providerType.displayName} (${bridgeConfig.modelId})"
            )
        }
    }

    /**
     * Genuine Live AI-Controlled Bidirectional Bridge Session (Sections 7, 8, 9):
     * Each turn sends the real authorized screen observation to the selected AI provider
     * (preserving providerConversationId / previous_response_id), validates the returned structured action,
     * executes it via AccessibilityService, verifies the next screen, and reports back to the SAME AI conversation.
     */
    fun launchLiveAiControlledBridgeSession(
        objective: String,
        bridgeConfig: BridgeProviderConfig,
        maxTurns: Int = 10,
        maxRetries: Int = 3
    ) {
        val cleanGoal = objective.trim()
        if (cleanGoal.isEmpty()) return

        activeExecutionJob?.cancel()
        pausedFlag = false
        emergencyStoppedFlag = false
        val sessionId = bridgeManager.startAutomationSession()
        val workflowId = OrionWorkflowRuntimeBus.newWorkflowId()
        activeWorkflowId = workflowId
        val clampedTurns = maxTurns.coerceIn(1, activeAutonomyLevel.maxActionsPerWorkflow.coerceAtLeast(1))
        val startedNow = System.currentTimeMillis()
        OrionWorkflowRuntimeBus.publish(
            OrionWorkflowRuntimeSnapshot(
                workflowId = workflowId,
                goal = cleanGoal,
                state = "RUNNING",
                providerLabel = "${bridgeConfig.providerType.displayName} (${bridgeConfig.modelId})",
                currentStep = 0,
                totalSteps = clampedTurns,
                maxSteps = clampedTurns,
                startedAtMs = startedNow,
                updatedAtMs = startedNow,
                lastActionSummary = "Initializing live AI automation loop",
                history = listOf("Started workflow $workflowId with ${bridgeConfig.providerType.id}")
            )
        )

        activeExecutionJob = scope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.setAutomationSessionActive(true)
            val now = System.currentTimeMillis()
            val taskId = dao.insertAgentTask(
                AgentTaskEntity(
                    goal = cleanGoal,
                    profile = "BRIDGE_LIVE",
                    modelId = bridgeConfig.modelId,
                    status = "EXECUTING",
                    currentStepIndex = 0,
                    totalSteps = clampedTurns,
                    retryCount = 0,
                    checkpointNote = "Live AI Bridge session $sessionId / $workflowId (${bridgeConfig.providerType.displayName}).",
                    createdAt = now,
                    updatedAt = now
                )
            )

            logAudit(
                taskId = taskId,
                stepOrder = 0,
                component = "Conversation Bridge",
                eventType = "BRIDGE_SESSION_START",
                summary = "Started live AI-controlled bridge session for '$cleanGoal'.",
                evidence = "workflowId=$workflowId, sessionId=$sessionId, provider=${bridgeConfig.providerType.id}, model=${bridgeConfig.modelId}"
            )

            _commandCenterState.value = _commandCenterState.value.copy(
                activeMissionId = taskId,
                currentMissionTitle = cleanGoal,
                completedSteps = 0,
                totalSteps = clampedTurns,
                activeRetryCount = 0,
                maxRetries = maxRetries,
                isPaused = false,
                isEmergencyStopped = false,
                activeReasoningProviderLabel = "${bridgeConfig.providerType.displayName} (${bridgeConfig.modelId})"
            )

            val completedSummary = mutableListOf<String>()
            var lastActionSummary = ""
            var lastVerificationSummary = ""
            var verifiedSteps = 0
            var totalRetries = 0
            var completedByAi = false

            try {
                for (turnNum in 1..maxTurns) {
                    if (emergencyStoppedFlag) break
                    waitWhilePaused(taskId)
                    if (emergencyStoppedFlag) break

                    OrionTaskForegroundService.notifyTaskProgress(
                        context = context,
                        goal = cleanGoal,
                        profile = "ORION BRIDGE",
                        progressText = "Turn $turnNum/$maxTurns • Observing & consulting ${bridgeConfig.providerType.displayName}"
                    )

                    // 1. OBSERVE
                    updatePhase(
                        phase = AgentLoopPhase.OBSERVING,
                        reasoning = "Turn $turnNum: Observing authorized Android screen…"
                    )
                    if (OrionVisionStateHolder.state.value.isLiveMediaProjectionActive) {
                        OrionVisionStateHolder.requestSingleCaptureFrame()
                        delay(450L)
                    }
                    val beforeScreen = observationEngine.observeCurrentScreen()
                    val beforeUnderstanding = uiUnderstandingEngine.understand(beforeScreen)
                    if (SpikeAutonomousWorkflow.isSpikeMission(cleanGoal)) {
                        _spikeWorkspace.value = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
                            current = _spikeWorkspace.value,
                            observedText = beforeScreen.combinedVisibleText,
                            understanding = beforeUnderstanding
                        )
                    }

                    // Mandatory pause on CAPTCHA / MFA / password screens BEFORE sending anything to AI
                    if (beforeScreen.sensitiveAuthDetected) {
                        val pauseStep = PlannedMissionStep(
                            stepOrder = turnNum,
                            title = "Protected Authentication / CAPTCHA Gate",
                            rationale = "Manual user intervention required on sensitive screen.",
                            actionType = ComputerUseActionType.REQUEST_USER_INTERVENTION,
                            riskLevel = ActionRiskLevel.HUMAN_ONLY
                        )
                        val resumed = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = pauseStep,
                            reason = beforeScreen.sensitiveAuthReason
                                ?: "Protected authentication/CAPTCHA screen detected — complete manually, then tap Continue.",
                            isHumanIntervention = true
                        )
                        if (!resumed) {
                            markMissionHalted(taskId, "Halted by user at authentication/CAPTCHA gate.")
                            return@launch
                        }
                        continue
                    }

                    // 2. SEND OBSERVATION TO SELECTED AI (same providerConversationId)
                    updatePhase(
                        phase = AgentLoopPhase.PLANNING,
                        appLabel = beforeScreen.activeAppName,
                        screenSummary = beforeUnderstanding.stateSummary,
                        reasoning = "Sending screen observation to ${bridgeConfig.providerType.displayName} (same conversation)…"
                    )
                    val screenshotB64 = OrionVisionStateHolder.consumeScreenshotBase64ForAiTransmission()
                    val detectedErr = beforeUnderstanding.detectedCudaError
                        ?: beforeUnderstanding.detectedVocabOrTensorMismatch
                        ?: beforeUnderstanding.detectedMissingFileOrModule
                        ?: beforeUnderstanding.detectedPythonTraceback

                    val bridgeResp = bridgeManager.sendObservationToSelectedProvider(
                        turn = BridgeObservationTurn(
                            objective = cleanGoal,
                            activePackage = beforeScreen.activePackage,
                            activeAppName = beforeScreen.activeAppName,
                            detectedEnvironment = beforeUnderstanding.detectedEnvironment,
                            uiNodesSummary = beforeUnderstanding.availableControlsSummary,
                            ocrText = beforeScreen.ocrText,
                            screenshotBase64Jpeg = screenshotB64,
                            previousActionSummary = lastActionSummary,
                            previousVerificationEvidence = lastVerificationSummary,
                            detectedErrorSummary = detectedErr,
                            completedStepsSummary = completedSummary.toList()
                        ),
                        config = bridgeConfig
                    )

                    if (!bridgeResp.ok) {
                        logAudit(
                            taskId = taskId,
                            stepOrder = turnNum,
                            component = "Conversation Bridge",
                            eventType = "AI_BRIDGE_ERROR",
                            summary = bridgeResp.errorMessage ?: bridgeResp.screenInterpretation,
                            evidence = "errorCode=${bridgeResp.errorCode}, http=${bridgeResp.httpStatusCode}"
                        )
                        markMissionHalted(
                            taskId = taskId,
                            reason = bridgeResp.errorMessage ?: "Selected AI provider failed to respond (${bridgeResp.errorCode})."
                        )
                        return@launch
                    }

                    val aiAction = bridgeResp.structuredAction
                    if (aiAction == null) {
                        markMissionHalted(
                            taskId = taskId,
                            reason = "AI returned an observation without a structured action: ${bridgeResp.screenInterpretation}"
                        )
                        return@launch
                    }

                    if (aiAction.action.equals("complete", ignoreCase = true)) {
                        completedByAi = true
                        logAudit(
                            taskId = taskId,
                            stepOrder = turnNum,
                            component = "Conversation Bridge",
                            eventType = "MISSION_COMPLETED",
                            summary = "AI verified goal completion: ${bridgeResp.screenInterpretation}",
                            evidence = "convId=${bridgeResp.returnedConversationId.orEmpty()}"
                        )
                        break
                    }

                    // 3. VALIDATE STRUCTURED ACTION
                    val candidateStep = aiAction.toPlannedMissionStep(turnNum)
                    val validation = actionValidator.validate(
                        step = candidateStep,
                        observed = beforeScreen,
                        preserveOriginalWeightsLock = preserveOriginalWeightsLock,
                        autonomyLevel = activeAutonomyLevel
                    )

                    val stepRowId = dao.insertAgentStep(
                        AgentStepEntity(
                            taskId = taskId,
                            stepOrder = turnNum,
                            title = validation.enforcedStep.title,
                            actionType = validation.enforcedStep.actionType.code,
                            targetPackageOrUri = validation.enforcedStep.urlOrPackage.ifBlank { validation.enforcedStep.targetLabel },
                            payloadJson = validation.enforcedStep.textPayload,
                            safetyLevel = validation.enforcedStep.riskLevel.name,
                            verificationRule = validation.enforcedStep.expectedPostCondition,
                            status = "PENDING"
                        )
                    )

                    if (validation.status == ActionValidationStatus.UNSUPPORTED) {
                        updateStepStatus(stepRowId, "UNSUPPORTED", validation.reason, "Distinct from completed")
                        logAudit(
                            taskId = taskId,
                            stepOrder = turnNum,
                            component = "Action Validator",
                            eventType = "UNSUPPORTED",
                            summary = validation.reason,
                            evidence = "action=${aiAction.action}"
                        )
                        _commandCenterState.value = _commandCenterState.value.copy(
                            phase = AgentLoopPhase.UNSUPPORTED_BLOCKED,
                            aiReasoningSummary = "UNSUPPORTED OPERATION: ${validation.reason}",
                            plannedNextAction = "Blocked — Unsupported Operation"
                        )
                        markMissionHalted(taskId, "UNSUPPORTED: ${validation.reason}")
                        return@launch
                    }

                    if (validation.status == ActionValidationStatus.NEEDS_CLARIFICATION ||
                        validation.status == ActionValidationStatus.REQUIRES_CONFIRMATION
                    ) {
                        val approved = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = validation.enforcedStep,
                            reason = validation.reason,
                            isHumanIntervention = validation.status == ActionValidationStatus.NEEDS_CLARIFICATION ||
                                validation.enforcedStep.riskLevel == ActionRiskLevel.HUMAN_ONLY,
                            proposedCode = validation.enforcedStep.textPayload.takeIf { it.isNotBlank() }
                        )
                        if (!approved) {
                            updateStepStatus(stepRowId, "SKIPPED", "Declined by user.", validation.reason)
                            markMissionHalted(taskId, "Paused after user declined '${validation.enforcedStep.title}'.")
                            return@launch
                        }
                        if (validation.enforcedStep.actionType == ComputerUseActionType.REQUEST_USER_INTERVENTION) {
                            updateStepStatus(stepRowId, "VERIFIED", "User completed intervention.", validation.reason)
                            lastActionSummary = "User completed manual step: ${validation.enforcedStep.title}"
                            lastVerificationSummary = "Resuming live screen observation."
                            verifiedSteps++
                            completedSummary.add(validation.enforcedStep.title)
                            continue
                        }
                    }

                    // 4. EXECUTE
                    updatePhase(
                        phase = AgentLoopPhase.ACTING,
                        reasoning = bridgeResp.screenInterpretation,
                        plannedNext = validation.enforcedStep.title
                    )
                    updateStepStatus(stepRowId, "RUNNING", "Executing ${validation.enforcedStep.actionType.code}…", "")

                    val execResult = withTimeoutOrNull(validation.enforcedStep.timeoutMs) {
                        actionEngine.execute(validation.enforcedStep)
                    } ?: ActionExecutionResult(
                        executed = false,
                        methodUsed = "TIMEOUT",
                        outcomeSummary = "Action timed out after ${validation.enforcedStep.timeoutMs / 1000}s.",
                        errorDetail = "Timeout exceeded."
                    )

                    logAudit(
                        taskId = taskId,
                        stepOrder = turnNum,
                        component = "Action Executor",
                        eventType = if (execResult.isUnsupported) "UNSUPPORTED" else "ACT",
                        summary = execResult.outcomeSummary,
                        evidence = "method=${execResult.methodUsed}, ok=${execResult.executed}"
                    )

                    delay(1200L)

                    // 5. VERIFY
                    updatePhase(
                        phase = AgentLoopPhase.VERIFYING,
                        reasoning = "Re-observing screen to verify '${validation.enforcedStep.title}' before reporting to ${bridgeConfig.providerType.displayName}…"
                    )
                    if (OrionVisionStateHolder.state.value.isLiveMediaProjectionActive) {
                        OrionVisionStateHolder.requestSingleCaptureFrame()
                        delay(450L)
                    }
                    val afterScreen = observationEngine.observeCurrentScreen()
                    val afterUnderstanding = uiUnderstandingEngine.understand(afterScreen)
                    val verification = verificationEngine.verify(
                        step = validation.enforcedStep,
                        actionResult = execResult,
                        before = beforeScreen,
                        after = afterScreen,
                        afterUnderstanding = afterUnderstanding
                    )

                    lastActionSummary = "${validation.enforcedStep.title} (${execResult.methodUsed})"
                    lastVerificationSummary = verification.evidenceSummary

                    if (verification.verified) {
                        verifiedSteps++
                        completedSummary.add(validation.enforcedStep.title)
                        updateStepStatus(stepRowId, "VERIFIED", execResult.outcomeSummary, verification.evidenceSummary)
                        persistCheckpoint(taskId, verifiedSteps, maxTurns, totalRetries, "Verified turn $turnNum: ${validation.enforcedStep.title}")
                        _commandCenterState.value = _commandCenterState.value.copy(
                            completedSteps = verifiedSteps,
                            currentAppLabel = afterScreen.activeAppName,
                            observedScreenSummary = afterUnderstanding.stateSummary
                        )
                        OrionWorkflowRuntimeBus.update { wf ->
                            wf.copy(
                                currentStep = verifiedSteps,
                                recoveryAttempts = totalRetries,
                                updatedAtMs = System.currentTimeMillis(),
                                lastActionSummary = "${validation.enforcedStep.title} -> verified",
                                history = (wf.history + "Step $turnNum: ${validation.enforcedStep.title} [VERIFIED]").takeLast(20)
                            )
                        }
                    } else {
                        totalRetries++
                        updateStepStatus(
                            stepRowId,
                            if (verification.isUnsupported) "UNSUPPORTED" else "FAILED",
                            verification.failureDiagnosis ?: "Verification failed",
                            verification.evidenceSummary
                        )
                        OrionWorkflowRuntimeBus.update { wf ->
                            wf.copy(
                                state = "RECOVERING",
                                recoveryAttempts = totalRetries,
                                updatedAtMs = System.currentTimeMillis(),
                                lastActionSummary = "Recovery retry $totalRetries/$maxRetries: ${verification.failureDiagnosis.orEmpty()}",
                                history = (wf.history + "Step $turnNum failed -> retry $totalRetries").takeLast(20)
                            )
                        }
                        if (totalRetries > maxRetries) {
                            markMissionHalted(taskId, "Reached bounded retry limit ($maxRetries): ${verification.failureDiagnosis}")
                            return@launch
                        }
                    }
                }

                if (emergencyStoppedFlag) {
                    markMissionHalted(taskId, "Emergency Stop activated by user.", isEmergency = true)
                } else if (completedByAi) {
                    val task = dao.getAgentTaskById(taskId)
                    if (task != null) {
                        dao.updateAgentTask(
                            task.copy(
                                status = "COMPLETED",
                                currentStepIndex = verifiedSteps,
                                retryCount = totalRetries,
                                checkpointNote = "AI verified goal complete after $verifiedSteps steps.",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    OrionWorkflowRuntimeBus.update { wf ->
                        wf.copy(
                            state = "COMPLETED",
                            currentStep = verifiedSteps,
                            recoveryAttempts = totalRetries,
                            updatedAtMs = System.currentTimeMillis(),
                            finalResult = "Completed cleanly after $verifiedSteps verified interactions.",
                            history = (wf.history + "COMPLETED ($verifiedSteps verified steps)").takeLast(20)
                        )
                    }
                    _commandCenterState.value = _commandCenterState.value.copy(
                        phase = AgentLoopPhase.COMPLETED,
                        completedSteps = verifiedSteps,
                        plannedNextAction = "Objective Completed",
                        aiReasoningSummary = "Bridge session finished cleanly after $verifiedSteps verified Android interactions."
                    )
                } else {
                    markMissionHalted(taskId, "Reached session turn limit ($maxTurns turns). Resume or send another turn to continue.")
                }
            } finally {
                OrionVisionStateHolder.setAutomationSessionActive(false)
                OrionTaskForegroundService.stopTaskService(context)
            }
        }
    }

    /**
     * Generates a transparent step-by-step execution plan for structured missions (SPIKE, Colab Verification, etc.).
     */
    fun generateMissionPlanPreview(
        objective: String,
        providerConfig: AiProviderConfig,
        isColabVerificationCell: Boolean = false
    ) {
        val cleanObjective = objective.trim()
        if (cleanObjective.isEmpty()) return

        scope.launch(Dispatchers.IO) {
            _commandCenterState.value = _commandCenterState.value.copy(
                phase = AgentLoopPhase.PLANNING,
                aiReasoningSummary = "Observing screen and preparing verified steps for: \"$cleanObjective\"…"
            )

            val observed = observationEngine.observeCurrentScreen()
            val understanding = uiUnderstandingEngine.understand(observed)
            val spikeConfig = _spikeWorkspace.value

            val plannedSteps: List<PlannedMissionStep>
            val reasoningText: String
            val providerLabel: String

            when {
                isColabVerificationCell -> {
                    plannedSteps = SpikeAutonomousWorkflow.buildColabVerificationTestPlan(spikeConfig.colabNotebookUrl)
                    reasoningText = "Preview template (${plannedSteps.size} steps): open Colab, connect runtime, run harmless Python check, and verify output. Nothing has executed yet."
                    providerLabel = "Colab Template Preview"
                }
                SpikeAutonomousWorkflow.isSpikeMission(cleanObjective) -> {
                    plannedSteps = SpikeAutonomousWorkflow.buildSpikeMissionPlan(
                        colabNotebookUrl = spikeConfig.colabNotebookUrl,
                        driveRootPath = spikeConfig.driveRootPath
                    )
                    reasoningText = "Preview template (${plannedSteps.size} steps) for SPIKE Colab inspection with weight-protection locked. Nothing has executed yet."
                    providerLabel = "SPIKE Template Preview"
                }
                else -> {
                    val response = reasoningEngine.planMission(
                        objective = cleanObjective,
                        observedScreen = observed,
                        understanding = understanding,
                        config = providerConfig,
                        colabNotebookUrl = spikeConfig.colabNotebookUrl
                    )
                    plannedSteps = response.steps
                    reasoningText = response.reasoningSummary
                    providerLabel = response.providerUsed
                }
            }

            _commandCenterState.value = _commandCenterState.value.copy(
                phase = AgentLoopPhase.IDLE,
                currentAppLabel = observed.activeAppName,
                observedScreenSummary = understanding.stateSummary,
                aiReasoningSummary = reasoningText,
                plannedNextAction = plannedSteps.firstOrNull()?.title ?: "Ready to authorize",
                draftPlanMissionGoal = cleanObjective,
                draftPlannedSteps = plannedSteps,
                activeReasoningProviderLabel = providerLabel
            )
        }
    }

    fun clearDraftPlan() {
        _commandCenterState.value = _commandCenterState.value.copy(
            draftPlanMissionGoal = "",
            draftPlannedSteps = emptyList(),
            plannedNextAction = "Awaiting task or MCP request",
            aiReasoningSummary = "Draft preview cleared."
        )
    }

    fun authorizeAndLaunchDraftMission(
        bridgeConfig: BridgeProviderConfig,
        maxRetries: Int = 3
    ) {
        val current = _commandCenterState.value
        val goal = current.draftPlanMissionGoal
        val steps = current.draftPlannedSteps
        if (goal.isBlank() || steps.isEmpty()) return

        activeExecutionJob?.cancel()
        pausedFlag = false
        emergencyStoppedFlag = false
        bridgeManager.startAutomationSession()

        activeExecutionJob = scope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.setAutomationSessionActive(true)
            val now = System.currentTimeMillis()
            val taskId = dao.insertAgentTask(
                AgentTaskEntity(
                    goal = goal,
                    profile = "STRUCTURED_COLAB",
                    modelId = bridgeConfig.modelId,
                    status = "EXECUTING",
                    currentStepIndex = 0,
                    totalSteps = steps.size,
                    retryCount = 0,
                    checkpointNote = "Authorized by user at $now.",
                    createdAt = now,
                    updatedAt = now
                )
            )

            val entitySteps = steps.map { spec ->
                val id = dao.insertAgentStep(
                    AgentStepEntity(
                        taskId = taskId,
                        stepOrder = spec.stepOrder,
                        title = spec.title,
                        actionType = spec.actionType.code,
                        targetPackageOrUri = spec.urlOrPackage.ifBlank { spec.targetLabel },
                        payloadJson = spec.textPayload,
                        safetyLevel = spec.riskLevel.name,
                        verificationRule = spec.expectedPostCondition,
                        status = "PENDING"
                    )
                )
                spec to id
            }

            logAudit(
                taskId = taskId,
                stepOrder = 0,
                component = "Task Orchestrator",
                eventType = "MISSION_AUTHORIZED",
                summary = "User authorized '$goal' (${steps.size} steps).",
                evidence = "provider=${bridgeConfig.providerType.displayName}, model=${bridgeConfig.modelId}"
            )

            _commandCenterState.value = _commandCenterState.value.copy(
                activeMissionId = taskId,
                currentMissionTitle = goal,
                completedSteps = 0,
                totalSteps = steps.size,
                activeRetryCount = 0,
                maxRetries = maxRetries,
                isPaused = false,
                isEmergencyStopped = false,
                draftPlannedSteps = emptyList()
            )

            runStructuredMissionLoop(
                taskId = taskId,
                goal = goal,
                stepPairs = entitySteps,
                bridgeConfig = bridgeConfig,
                maxRetries = maxRetries
            )
        }
    }

    fun resumePersistedMission(
        taskId: Long,
        bridgeConfig: BridgeProviderConfig,
        maxRetries: Int = 3
    ) {
        activeExecutionJob?.cancel()
        pausedFlag = false
        emergencyStoppedFlag = false
        bridgeManager.startAutomationSession()

        activeExecutionJob = scope.launch(Dispatchers.IO) {
            OrionVisionStateHolder.setAutomationSessionActive(true)
            val task = dao.getAgentTaskById(taskId) ?: return@launch
            val savedSteps = dao.getStepsForTaskSnapshot(taskId)
            if (savedSteps.isEmpty()) return@launch

            val reconstructed = savedSteps.map { entity ->
                val actionType = ComputerUseActionType.entries.find { it.code == entity.actionType }
                    ?: ComputerUseActionType.WAIT_AND_OBSERVE
                val risk = runCatching { ActionRiskLevel.valueOf(entity.safetyLevel) }
                    .getOrDefault(ActionRiskLevel.SAFE_AUTO)
                val spec = PlannedMissionStep(
                    stepOrder = entity.stepOrder,
                    title = entity.title,
                    rationale = "Resumed from persisted recovery checkpoint.",
                    actionType = actionType,
                    targetLabel = entity.targetPackageOrUri,
                    urlOrPackage = if (actionType == ComputerUseActionType.LAUNCH_URL || actionType == ComputerUseActionType.LAUNCH_APP) {
                        entity.targetPackageOrUri
                    } else "",
                    textPayload = entity.payloadJson,
                    expectedPostCondition = entity.verificationRule,
                    riskLevel = risk
                )
                spec to entity.id
            }

            val alreadyVerified = savedSteps.count { it.status == "VERIFIED" }
            logAudit(
                taskId = taskId,
                stepOrder = alreadyVerified,
                component = "Recovery Engine",
                eventType = "CHECKPOINT_RESUME",
                summary = "Resuming '${task.goal}' from checkpoint ($alreadyVerified/${savedSteps.size} steps already verified).",
                evidence = task.checkpointNote
            )

            dao.updateAgentTask(task.copy(status = "EXECUTING", updatedAt = System.currentTimeMillis()))
            _commandCenterState.value = _commandCenterState.value.copy(
                activeMissionId = taskId,
                currentMissionTitle = task.goal,
                completedSteps = alreadyVerified,
                totalSteps = savedSteps.size,
                isPaused = false,
                isEmergencyStopped = false
            )

            runStructuredMissionLoop(
                taskId = taskId,
                goal = task.goal,
                stepPairs = reconstructed,
                bridgeConfig = bridgeConfig,
                maxRetries = maxRetries
            )
        }
    }

    private suspend fun runStructuredMissionLoop(
        taskId: Long,
        goal: String,
        stepPairs: List<Pair<PlannedMissionStep, Long>>,
        bridgeConfig: BridgeProviderConfig,
        maxRetries: Int
    ) {
        val isSpike = SpikeAutonomousWorkflow.isSpikeMission(goal)
        var totalRetries = 0
        var verifiedCount = 0

        try {
            val savedMap = dao.getStepsForTaskSnapshot(taskId).associateBy { it.id }

            for ((initialStep, stepRowId) in stepPairs) {
                if (emergencyStoppedFlag) break
                waitWhilePaused(taskId)
                if (emergencyStoppedFlag) break

                val existingRow = savedMap[stepRowId]
                if (existingRow?.status == "VERIFIED") {
                    verifiedCount++
                    _commandCenterState.value = _commandCenterState.value.copy(completedSteps = verifiedCount)
                    continue
                }

                var currentStep = initialStep
                var stepVerified = false
                var attempt = 0

                while (!stepVerified && attempt <= maxRetries && !emergencyStoppedFlag) {
                    waitWhilePaused(taskId)
                    if (emergencyStoppedFlag) break

                    OrionTaskForegroundService.notifyTaskProgress(
                        context = context,
                        goal = goal,
                        profile = "ORION",
                        progressText = "Step ${currentStep.stepOrder}/${stepPairs.size}: ${currentStep.title}"
                    )

                    updatePhase(
                        phase = AgentLoopPhase.OBSERVING,
                        plannedNext = currentStep.title,
                        reasoning = "Observing screen before step ${currentStep.stepOrder}…"
                    )
                    val beforeScreen = observationEngine.observeCurrentScreen(requestVisualFrame = true)
                    val beforeUnderstanding = uiUnderstandingEngine.understand(beforeScreen)
                    if (isSpike) {
                        _spikeWorkspace.value = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
                            current = _spikeWorkspace.value,
                            observedText = beforeScreen.combinedVisibleText,
                            understanding = beforeUnderstanding
                        )
                    }

                    val validation = actionValidator.validate(
                        step = currentStep,
                        observed = beforeScreen,
                        preserveOriginalWeightsLock = preserveOriginalWeightsLock
                    )

                    if (validation.status == ActionValidationStatus.UNSUPPORTED) {
                        updateStepStatus(stepRowId, "UNSUPPORTED", validation.reason, "Distinct from completed")
                        logAudit(taskId, currentStep.stepOrder, "Action Validator", "UNSUPPORTED", validation.reason, "")
                        markMissionHalted(taskId, "UNSUPPORTED: ${validation.reason}")
                        return
                    }

                    if (beforeScreen.sensitiveAuthDetected) {
                        val approved = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = currentStep,
                            reason = beforeScreen.sensitiveAuthReason
                                ?: "Protected authentication/CAPTCHA screen detected — complete manually, then tap Continue.",
                            isHumanIntervention = true
                        )
                        if (!approved) {
                            markMissionHalted(taskId, "Halted by user at authentication/CAPTCHA gate.")
                            return
                        }
                    }

                    if (validation.status == ActionValidationStatus.REQUIRES_CONFIRMATION && attempt == 0) {
                        val approved = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = validation.enforcedStep,
                            reason = validation.reason,
                            isHumanIntervention = validation.enforcedStep.riskLevel == ActionRiskLevel.HUMAN_ONLY,
                            proposedCode = validation.enforcedStep.textPayload.takeIf { it.isNotBlank() }
                        )
                        if (!approved) {
                            updateStepStatus(stepRowId, "SKIPPED", "Declined by user.", validation.reason)
                            markMissionHalted(taskId, "Paused after user declined '${currentStep.title}'.")
                            return
                        }
                    }

                    updatePhase(
                        phase = AgentLoopPhase.ACTING,
                        reasoning = "Executing ${currentStep.actionType.code}: ${currentStep.rationale}",
                        plannedNext = currentStep.title
                    )
                    updateStepStatus(stepRowId, "RUNNING", "Executing ${currentStep.actionType.code}…", "")

                    val actionResult = withTimeoutOrNull(currentStep.timeoutMs) {
                        actionEngine.execute(currentStep)
                    } ?: ActionExecutionResult(
                        executed = false,
                        methodUsed = "TIMEOUT",
                        outcomeSummary = "Step timed out after ${currentStep.timeoutMs / 1000}s.",
                        errorDetail = "Execution timeout exceeded."
                    )

                    logAudit(
                        taskId = taskId,
                        stepOrder = currentStep.stepOrder,
                        component = "Action Executor",
                        eventType = if (actionResult.isUnsupported) "UNSUPPORTED" else "ACT",
                        summary = actionResult.outcomeSummary,
                        evidence = "method=${actionResult.methodUsed}, ok=${actionResult.executed}, ms=${actionResult.durationMs}"
                    )

                    delay(1200L)

                    updatePhase(
                        phase = AgentLoopPhase.VERIFYING,
                        reasoning = "Re-observing screen to verify '${currentStep.title}'…"
                    )
                    val afterScreen = observationEngine.observeCurrentScreen(requestVisualFrame = true)
                    val afterUnderstanding = uiUnderstandingEngine.understand(afterScreen)
                    if (isSpike) {
                        _spikeWorkspace.value = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
                            current = _spikeWorkspace.value,
                            observedText = afterScreen.combinedVisibleText,
                            understanding = afterUnderstanding
                        )
                    }

                    val verification = verificationEngine.verify(
                        step = currentStep,
                        actionResult = actionResult,
                        before = beforeScreen,
                        after = afterScreen,
                        afterUnderstanding = afterUnderstanding
                    )

                    logAudit(
                        taskId = taskId,
                        stepOrder = currentStep.stepOrder,
                        component = "Verification Engine",
                        eventType = when {
                            verification.isUnsupported -> "UNSUPPORTED"
                            verification.verified -> "VERIFIED"
                            else -> "VERIFY_FAILED"
                        },
                        summary = verification.evidenceSummary,
                        evidence = "changed=${verification.screenChanged}, matched=${verification.matchedExpectedText}, app=${afterScreen.activeAppName}"
                    )

                    if (verification.verified) {
                        stepVerified = true
                        verifiedCount++
                        updateStepStatus(stepRowId, "VERIFIED", actionResult.outcomeSummary, verification.evidenceSummary)
                        persistCheckpoint(taskId, verifiedCount, stepPairs.size, totalRetries, "Verified step ${currentStep.stepOrder}: ${currentStep.title}")
                        _commandCenterState.value = _commandCenterState.value.copy(
                            completedSteps = verifiedCount,
                            currentAppLabel = afterScreen.activeAppName,
                            observedScreenSummary = afterUnderstanding.stateSummary,
                            aiReasoningSummary = "Verified: ${verification.evidenceSummary}"
                        )
                    } else {
                        attempt++
                        totalRetries++
                        updatePhase(
                            phase = AgentLoopPhase.RECOVERING,
                            reasoning = "Diagnosing '${currentStep.title}': ${verification.failureDiagnosis}",
                            retryCount = totalRetries
                        )

                        // If a live API key is configured, report Python error/failure to the SAME AI conversation!
                        if (!bridgeConfig.apiKey.isNullOrBlank() || bridgeConfig.providerType.isLocalModel) {
                            val errReport = bridgeManager.sendObservationToSelectedProvider(
                                turn = BridgeObservationTurn(
                                    objective = goal,
                                    activePackage = afterScreen.activePackage,
                                    activeAppName = afterScreen.activeAppName,
                                    detectedEnvironment = afterUnderstanding.detectedEnvironment,
                                    uiNodesSummary = afterUnderstanding.availableControlsSummary,
                                    ocrText = afterScreen.ocrText,
                                    screenshotBase64Jpeg = OrionVisionStateHolder.consumeScreenshotBase64ForAiTransmission(),
                                    previousActionSummary = currentStep.title,
                                    previousVerificationEvidence = verification.evidenceSummary,
                                    detectedErrorSummary = afterUnderstanding.detectedCudaError
                                        ?: afterUnderstanding.detectedVocabOrTensorMismatch
                                        ?: afterUnderstanding.detectedMissingFileOrModule
                                        ?: afterUnderstanding.detectedPythonTraceback
                                        ?: verification.failureDiagnosis
                                ),
                                config = bridgeConfig
                            )
                            if (errReport.ok) {
                                logAudit(
                                    taskId = taskId,
                                    stepOrder = currentStep.stepOrder,
                                    component = "Conversation Bridge (${bridgeConfig.providerType.id})",
                                    eventType = "RECOVERY_REPORTED_TO_AI",
                                    summary = errReport.screenInterpretation,
                                    evidence = "convId=${errReport.returnedConversationId.orEmpty()}"
                                )
                            }
                        }

                        val spikeDiagnosis = if (isSpike) {
                            SpikeAutonomousWorkflow.diagnoseObservedErrors(
                                afterUnderstanding,
                                _spikeWorkspace.value.driveRootPath
                            )
                        } else null

                        if (spikeDiagnosis != null) {
                            val approvedFix = requestUserApprovalOrIntervention(
                                taskId = taskId,
                                step = currentStep,
                                reason = "SPIKE diagnosed ${spikeDiagnosis.category}: ${spikeDiagnosis.summary}. Approve to stage safe recovery code?",
                                isHumanIntervention = false,
                                proposedCode = spikeDiagnosis.validatedFixCode
                            )
                            if (approvedFix) {
                                currentStep = currentStep.copy(
                                    actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                                    textPayload = spikeDiagnosis.validatedFixCode,
                                    riskLevel = ActionRiskLevel.SAFE_AUTO
                                )
                                continue
                            } else {
                                markMissionHalted(taskId, "Stopped at SPIKE error recovery prompt.")
                                return
                            }
                        }

                        val recovery = recoveryEngine.diagnoseAndRecover(
                            failedStep = currentStep,
                            verification = verification,
                            understanding = afterUnderstanding,
                            attemptNumber = attempt,
                            maxRetries = maxRetries
                        )

                        if (recovery.shouldPauseForUser || !recovery.shouldRetry) {
                            val continueAnyway = requestUserApprovalOrIntervention(
                                taskId = taskId,
                                step = currentStep,
                                reason = recovery.reason,
                                isHumanIntervention = true
                            )
                            if (continueAnyway) {
                                stepVerified = true
                                verifiedCount++
                                updateStepStatus(stepRowId, "VERIFIED", "Confirmed after user intervention.", recovery.reason)
                                persistCheckpoint(taskId, verifiedCount, stepPairs.size, totalRetries, "Confirmed step ${currentStep.stepOrder} after user intervention.")
                                _commandCenterState.value = _commandCenterState.value.copy(completedSteps = verifiedCount)
                            } else {
                                updateStepStatus(stepRowId, "FAILED", verification.failureDiagnosis ?: "Halted", verification.evidenceSummary)
                                markMissionHalted(taskId, recovery.reason)
                                return
                            }
                        } else if (recovery.alternativeStep != null) {
                            currentStep = recovery.alternativeStep
                        }
                    }
                }
            }

            if (emergencyStoppedFlag) {
                markMissionHalted(taskId, "Emergency Stop activated by user.", isEmergency = true)
            } else {
                val task = dao.getAgentTaskById(taskId)
                if (task != null) {
                    dao.updateAgentTask(
                        task.copy(
                            status = "COMPLETED",
                            currentStepIndex = verifiedCount,
                            retryCount = totalRetries,
                            checkpointNote = "All $verifiedCount/${stepPairs.size} steps verified.",
                            finalReport = "ORION completed '$goal' ($verifiedCount/${stepPairs.size} verified steps, $totalRetries recovery retries).",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                logAudit(
                    taskId = taskId,
                    stepOrder = stepPairs.size,
                    component = "Task Orchestrator",
                    eventType = "MISSION_COMPLETED",
                    summary = "Mission completed with $verifiedCount/${stepPairs.size} verified steps.",
                    evidence = "retries=$totalRetries"
                )
                _commandCenterState.value = _commandCenterState.value.copy(
                    phase = AgentLoopPhase.COMPLETED,
                    completedSteps = verifiedCount,
                    plannedNextAction = "Mission complete",
                    aiReasoningSummary = "All $verifiedCount/${stepPairs.size} steps verified cleanly."
                )
            }
        } finally {
            OrionVisionStateHolder.setAutomationSessionActive(false)
            OrionTaskForegroundService.stopTaskService(context)
        }
    }

    private suspend fun requestUserApprovalOrIntervention(
        taskId: Long,
        step: PlannedMissionStep,
        reason: String,
        isHumanIntervention: Boolean,
        proposedCode: String? = null
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        approvalDeferred = deferred

        _commandCenterState.value = _commandCenterState.value.copy(
            phase = if (isHumanIntervention) {
                AgentLoopPhase.AWAITING_USER_INTERVENTION
            } else {
                AgentLoopPhase.AWAITING_APPROVAL
            },
            aiReasoningSummary = reason,
            plannedNextAction = step.title,
            pendingApproval = PendingApprovalRequest(
                missionId = taskId,
                stepOrder = step.stepOrder,
                stepTitle = step.title,
                actionSummary = "${step.actionType.code}: ${step.targetLabel.ifBlank { step.urlOrPackage }}",
                reason = reason,
                isHumanIntervention = isHumanIntervention,
                proposedCodeSnippet = proposedCode
            )
        )

        val approved = try {
            deferred.await()
        } catch (_: Exception) {
            false
        }
        approvalDeferred = null
        _commandCenterState.value = _commandCenterState.value.copy(pendingApproval = null)
        return approved && !emergencyStoppedFlag
    }

    fun respondToPendingApproval(approved: Boolean) {
        approvalDeferred?.complete(approved)
    }

    fun togglePauseResume() {
        pausedFlag = !pausedFlag
        val current = _commandCenterState.value
        _commandCenterState.value = current.copy(
            isPaused = pausedFlag,
            phase = if (pausedFlag) AgentLoopPhase.PAUSED else AgentLoopPhase.OBSERVING,
            aiReasoningSummary = if (pausedFlag) {
                "Automation paused by user. Tap Resume to continue from verified checkpoint."
            } else {
                "Resuming automation from verified checkpoint…"
            }
        )
    }

    fun triggerEmergencyStop() {
        emergencyStoppedFlag = true
        pausedFlag = false
        approvalDeferred?.complete(false)
        activeExecutionJob?.cancel()
        OrionVisionStateHolder.setAutomationSessionActive(false)
        OrionTaskForegroundService.stopTaskService(context)

        val missionId = _commandCenterState.value.activeMissionId
        _commandCenterState.value = _commandCenterState.value.copy(
            phase = AgentLoopPhase.EMERGENCY_STOPPED,
            isPaused = false,
            isEmergencyStopped = true,
            pendingApproval = null,
            plannedNextAction = "Halted by Emergency Stop",
            aiReasoningSummary = "EMERGENCY STOP triggered. All Android actions and pending approvals halted immediately."
        )

        if (missionId != null) {
            scope.launch(Dispatchers.IO) {
                markMissionHalted(missionId, "Emergency Stop activated by user.", isEmergency = true)
            }
        }
    }

    private suspend fun waitWhilePaused(taskId: Long) {
        if (!pausedFlag) return
        val task = dao.getAgentTaskById(taskId)
        if (task != null) {
            dao.updateAgentTask(task.copy(status = "PAUSED", updatedAt = System.currentTimeMillis()))
        }
        while (pausedFlag && !emergencyStoppedFlag) {
            delay(250L)
        }
    }

    private suspend fun updateStepStatus(
        stepRowId: Long,
        status: String,
        result: String,
        evidence: String
    ) {
        val taskId = _commandCenterState.value.activeMissionId ?: return
        val step = dao.getStepsForTaskSnapshot(taskId).find { it.id == stepRowId } ?: return
        dao.updateAgentStep(
            step.copy(
                status = status,
                executionResult = result,
                supportingEvidence = evidence,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    private suspend fun persistCheckpoint(
        taskId: Long,
        completed: Int,
        total: Int,
        retries: Int,
        note: String
    ) {
        val task = dao.getAgentTaskById(taskId) ?: return
        dao.updateAgentTask(
            task.copy(
                currentStepIndex = completed,
                totalSteps = total,
                retryCount = retries,
                checkpointNote = note,
                updatedAt = System.currentTimeMillis()
            )
        )
        OrionCheckpointWorker.enqueueCheckpointSync(context, taskId)
    }

    private suspend fun markMissionHalted(
        taskId: Long,
        reason: String,
        isEmergency: Boolean = false
    ) {
        val task = dao.getAgentTaskById(taskId)
        if (task != null) {
            dao.updateAgentTask(
                task.copy(
                    status = if (isEmergency) "CANCELLED" else "PAUSED",
                    checkpointNote = reason,
                    finalReport = reason,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        logAudit(
            taskId = taskId,
            stepOrder = _commandCenterState.value.completedSteps,
            component = "Task Orchestrator",
            eventType = if (isEmergency) "EMERGENCY_STOP" else "MISSION_PAUSED",
            summary = reason,
            evidence = "checkpointPreserved=true"
        )
        _commandCenterState.value = _commandCenterState.value.copy(
            phase = if (isEmergency) AgentLoopPhase.EMERGENCY_STOPPED else AgentLoopPhase.PAUSED,
            aiReasoningSummary = reason,
            plannedNextAction = if (isEmergency) "Emergency Stopped" else "Paused — Resume available in Workflows"
        )
        OrionWorkflowRuntimeBus.update { wf ->
            wf.copy(
                state = if (isEmergency) "STOPPED" else "PAUSED",
                updatedAtMs = System.currentTimeMillis(),
                finalResult = reason,
                history = (wf.history + "${if (isEmergency) "STOPPED" else "PAUSED"}: $reason").takeLast(20)
            )
        }
    }

    private suspend fun logAudit(
        taskId: Long,
        stepOrder: Int,
        component: String,
        eventType: String,
        summary: String,
        evidence: String
    ) {
        dao.insertAuditLog(
            AuditLogEntity(
                taskId = taskId,
                stepOrder = stepOrder,
                componentName = component,
                eventType = eventType,
                summary = summary,
                evidencePayload = evidence
            )
        )
    }

    private fun updatePhase(
        phase: AgentLoopPhase,
        appLabel: String? = null,
        screenSummary: String? = null,
        reasoning: String? = null,
        plannedNext: String? = null,
        retryCount: Int? = null
    ) {
        val cur = _commandCenterState.value
        _commandCenterState.value = cur.copy(
            phase = phase,
            currentAppLabel = appLabel ?: cur.currentAppLabel,
            observedScreenSummary = screenSummary ?: cur.observedScreenSummary,
            aiReasoningSummary = reasoning ?: cur.aiReasoningSummary,
            plannedNextAction = plannedNext ?: cur.plannedNextAction,
            activeRetryCount = retryCount ?: cur.activeRetryCount
        )
    }
}
