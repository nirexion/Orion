package com.example.orion.orchestrator

import android.content.Context
import com.example.agent.OrionCheckpointWorker
import com.example.agent.OrionTaskForegroundService
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.OrionDao
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.AgentLoopPhase
import com.example.orion.core.CommandCenterUiState
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.PendingApprovalRequest
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.OrionActionEngine
import com.example.orion.engines.OrionObservationEngine
import com.example.orion.engines.OrionRecoveryEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.orion.reasoning.AiProviderConfig
import com.example.orion.reasoning.OrionReasoningEngine
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.orion.spike.SpikeWorkspaceSnapshot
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
 * Persistent Autonomous Task Orchestrator implementing:
 * OBSERVE -> UNDERSTAND -> PLAN -> ACT -> VERIFY -> RECOVER -> CONTINUE
 *
 * - Persists every mission, step, checkpoint, and audit event into Room.
 * - Remembers completed steps and skips already-VERIFIED steps on resume.
 * - Enforces mandatory user approval before OAuth, Drive mount, file changes, deletions,
 *   checkpoint writes, runtime resets, or CAPTCHA/MFA intervention.
 * - Supports Pause, Resume, Emergency Stop, bounded retries, and step timeouts.
 */
class OrionTaskOrchestrator(
    private val context: Context,
    private val dao: OrionDao,
    private val scope: CoroutineScope
) {
    private val observationEngine = OrionObservationEngine(context)
    private val uiUnderstandingEngine = OrionUiUnderstandingEngine()
    private val reasoningEngine = OrionReasoningEngine()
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

    fun updateSpikeConfig(colabUrl: String, driveRootPath: String) {
        _spikeWorkspace.value = _spikeWorkspace.value.copy(
            colabNotebookUrl = colabUrl.trim().ifBlank { "https://colab.research.google.com/" },
            driveRootPath = driveRootPath.trim().ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" }
        )
    }

    fun refreshLiveObservationNow() {
        val observed = observationEngine.observeCurrentScreen()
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
     * Generates a transparent step-by-step execution plan for user review BEFORE execution starts.
     */
    fun generateMissionPlanPreview(
        objective: String,
        providerConfig: AiProviderConfig
    ) {
        val cleanObjective = objective.trim()
        if (cleanObjective.isEmpty()) return

        scope.launch(Dispatchers.IO) {
            _commandCenterState.value = _commandCenterState.value.copy(
                phase = AgentLoopPhase.PLANNING,
                aiReasoningSummary = "Observing screen and decomposing mission: \"$cleanObjective\"…"
            )

            val observed = observationEngine.observeCurrentScreen()
            val understanding = uiUnderstandingEngine.understand(observed)
            val spikeConfig = _spikeWorkspace.value

            val isSpike = SpikeAutonomousWorkflow.isSpikeMission(cleanObjective)
            val plannedSteps: List<PlannedMissionStep>
            val reasoningText: String
            val providerLabel: String

            if (isSpike) {
                plannedSteps = SpikeAutonomousWorkflow.buildSpikeMissionPlan(
                    colabNotebookUrl = spikeConfig.colabNotebookUrl,
                    driveRootPath = spikeConfig.driveRootPath
                )
                reasoningText = "SPIKE LLM Development mission decomposed into ${plannedSteps.size} verified Colab/Drive stages with original-weights protection locked."
                providerLabel = "SPIKE Workflow Planner + ${providerConfig.displayName}"
            } else {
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

    /**
     * Persists the authorized plan to Room and executes the full Observe-Understand-Plan-Act-Verify-Recover loop.
     */
    fun authorizeAndLaunchDraftMission(
        providerConfig: AiProviderConfig,
        maxRetries: Int = 3
    ) {
        val current = _commandCenterState.value
        val goal = current.draftPlanMissionGoal
        val steps = current.draftPlannedSteps
        if (goal.isBlank() || steps.isEmpty()) return

        activeExecutionJob?.cancel()
        pausedFlag = false
        emergencyStoppedFlag = false

        activeExecutionJob = scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val taskId = dao.insertAgentTask(
                AgentTaskEntity(
                    goal = goal,
                    profile = "AUTONOMOUS",
                    modelId = providerConfig.modelId,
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
                summary = "User authorized mission '$goal' (${steps.size} steps).",
                evidence = "provider=${providerConfig.displayName}, model=${providerConfig.modelId}"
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

            runMissionLoop(
                taskId = taskId,
                goal = goal,
                stepPairs = entitySteps,
                providerConfig = providerConfig,
                maxRetries = maxRetries
            )
        }
    }

    /**
     * Resumes a persisted paused/halted mission from Room without repeating already-VERIFIED steps!
     */
    fun resumePersistedMission(
        taskId: Long,
        providerConfig: AiProviderConfig,
        maxRetries: Int = 3
    ) {
        activeExecutionJob?.cancel()
        pausedFlag = false
        emergencyStoppedFlag = false

        activeExecutionJob = scope.launch(Dispatchers.IO) {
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
                    rationale = "Resumed from persisted checkpoint.",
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
                component = "Memory Engine",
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

            runMissionLoop(
                taskId = taskId,
                goal = task.goal,
                stepPairs = reconstructed,
                providerConfig = providerConfig,
                maxRetries = maxRetries
            )
        }
    }

    private suspend fun runMissionLoop(
        taskId: Long,
        goal: String,
        stepPairs: List<Pair<PlannedMissionStep, Long>>,
        providerConfig: AiProviderConfig,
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

                // Checkpoint skip: never repeat an already-verified step!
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

                    // 1. OBSERVE
                    updatePhase(
                        phase = AgentLoopPhase.OBSERVING,
                        plannedNext = currentStep.title,
                        reasoning = "Observing live UI hierarchy & OCR before step ${currentStep.stepOrder}…"
                    )
                    val beforeScreen = observationEngine.observeCurrentScreen()

                    // 2. UNDERSTAND
                    updatePhase(
                        phase = AgentLoopPhase.UNDERSTANDING,
                        appLabel = beforeScreen.activeAppName,
                        screenSummary = uiUnderstandingEngine.understand(beforeScreen).stateSummary
                    )
                    val beforeUnderstanding = uiUnderstandingEngine.understand(beforeScreen)
                    if (isSpike) {
                        _spikeWorkspace.value = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
                            current = _spikeWorkspace.value,
                            observedText = beforeScreen.combinedVisibleText,
                            understanding = beforeUnderstanding
                        )
                    }

                    logAudit(
                        taskId = taskId,
                        stepOrder = currentStep.stepOrder,
                        component = "Observation & UI Understanding",
                        eventType = "OBSERVE",
                        summary = beforeUnderstanding.stateSummary,
                        evidence = "pkg=${beforeScreen.activePackage}, nodes=${beforeScreen.nodes.size}, hash=${beforeScreen.hierarchyHash}"
                    )

                    // Mandatory pause on CAPTCHA / MFA / Protected Sign-In
                    if (beforeScreen.sensitiveAuthDetected) {
                        val approved = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = currentStep,
                            reason = beforeScreen.sensitiveAuthReason
                                ?: "Protected authentication screen detected — complete manually, then tap Continue.",
                            isHumanIntervention = true
                        )
                        if (!approved) {
                            markMissionHalted(taskId, "Halted by user at authentication/CAPTCHA gate.")
                            return
                        }
                    }

                    // Mandatory approval gate for sensitive / destructive / Drive / checkpoint steps
                    if (currentStep.riskLevel != ActionRiskLevel.SAFE_AUTO && attempt == 0) {
                        val approved = requestUserApprovalOrIntervention(
                            taskId = taskId,
                            step = currentStep,
                            reason = currentStep.approvalReason.ifBlank {
                                "Step '${currentStep.title}' requires explicit user approval before execution."
                            },
                            isHumanIntervention = currentStep.riskLevel == ActionRiskLevel.HUMAN_ONLY,
                            proposedCode = currentStep.textPayload.takeIf { it.isNotBlank() }
                        )
                        if (!approved) {
                            updateStepStatus(stepRowId, "SKIPPED", "Declined by user.", "User denied approval gate.")
                            logAudit(taskId, currentStep.stepOrder, "Security Gate", "APPROVAL_DENIED", "User declined '${currentStep.title}'.", "")
                            markMissionHalted(taskId, "Paused after user declined '${currentStep.title}'.")
                            return
                        }
                    }

                    // 3. ACT (with timeout handling)
                    updatePhase(
                        phase = AgentLoopPhase.ACTING,
                        reasoning = "Executing ${currentStep.actionType.code}: ${currentStep.rationale}",
                        plannedNext = currentStep.title
                    )
                    updateStepStatus(stepRowId, "RUNNING", "Executing ${currentStep.actionType.code}…", "")

                    val actionResult = withTimeoutOrNull(currentStep.timeoutMs) {
                        actionEngine.execute(currentStep)
                    } ?: com.example.orion.core.ActionExecutionResult(
                        executed = false,
                        methodUsed = "TIMEOUT",
                        outcomeSummary = "Step timed out after ${currentStep.timeoutMs / 1000}s.",
                        errorDetail = "Execution timeout exceeded."
                    )

                    logAudit(
                        taskId = taskId,
                        stepOrder = currentStep.stepOrder,
                        component = "Action Engine",
                        eventType = "ACT",
                        summary = actionResult.outcomeSummary,
                        evidence = "method=${actionResult.methodUsed}, ok=${actionResult.executed}, ms=${actionResult.durationMs}"
                    )

                    // Allow Android UI window transition to settle before verifying
                    delay(1200L)

                    // 4. VERIFY (Re-observe screen — never assume success)
                    updatePhase(
                        phase = AgentLoopPhase.VERIFYING,
                        reasoning = "Re-observing screen to verify '${currentStep.title}' outcome…"
                    )
                    val afterScreen = observationEngine.observeCurrentScreen()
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
                        eventType = if (verification.verified) "VERIFIED" else "VERIFY_FAILED",
                        summary = verification.evidenceSummary,
                        evidence = "changed=${verification.screenChanged}, matched=${verification.matchedExpectedText}, app=${afterScreen.activeAppName}"
                    )

                    if (verification.verified) {
                        stepVerified = true
                        verifiedCount++
                        updateStepStatus(
                            stepRowId,
                            status = "VERIFIED",
                            result = actionResult.outcomeSummary,
                            evidence = verification.evidenceSummary
                        )
                        persistCheckpoint(taskId, verifiedCount, stepPairs.size, totalRetries, "Verified step ${currentStep.stepOrder}: ${currentStep.title}")
                        _commandCenterState.value = _commandCenterState.value.copy(
                            completedSteps = verifiedCount,
                            currentAppLabel = afterScreen.activeAppName,
                            observedScreenSummary = afterUnderstanding.stateSummary,
                            aiReasoningSummary = "Verified: ${verification.evidenceSummary}"
                        )
                    } else {
                        // 5. RECOVER
                        attempt++
                        totalRetries++
                        updatePhase(
                            phase = AgentLoopPhase.RECOVERING,
                            reasoning = "Diagnosing failure on '${currentStep.title}': ${verification.failureDiagnosis}",
                            retryCount = totalRetries
                        )

                        val spikeDiagnosis = if (isSpike) {
                            SpikeAutonomousWorkflow.diagnoseObservedErrors(
                                afterUnderstanding,
                                _spikeWorkspace.value.driveRootPath
                            )
                        } else null

                        if (spikeDiagnosis != null) {
                            logAudit(
                                taskId = taskId,
                                stepOrder = currentStep.stepOrder,
                                component = "SPIKE Error Diagnosis",
                                eventType = "RECOVERY_DIAGNOSIS",
                                summary = "${spikeDiagnosis.category}: ${spikeDiagnosis.summary}",
                                evidence = spikeDiagnosis.validatedFixCode.take(300)
                            )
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

                        // If a live LLM provider is configured and recovery is allowed to retry, ask it for an adaptive alternative
                        var nextStepCandidate = recovery.alternativeStep
                        if (recovery.shouldRetry && !recovery.shouldPauseForUser) {
                            val (llmNote, llmSuggestedStep) = reasoningEngine.decideNextStep(
                                objective = goal,
                                completedStepTitles = stepPairs.take(verifiedCount).map { it.first.title },
                                observedScreen = afterScreen,
                                understanding = afterUnderstanding,
                                config = providerConfig
                            )
                            if (llmSuggestedStep != null) {
                                nextStepCandidate = llmSuggestedStep.copy(stepOrder = currentStep.stepOrder)
                                logAudit(
                                    taskId = taskId,
                                    stepOrder = currentStep.stepOrder,
                                    component = "AI Reasoning Engine",
                                    eventType = "RECOVERY_ADAPTED",
                                    summary = llmNote,
                                    evidence = "suggestedAction=${llmSuggestedStep.actionType.code}"
                                )
                            }
                        }

                        logAudit(
                            taskId = taskId,
                            stepOrder = currentStep.stepOrder,
                            component = "Recovery Engine",
                            eventType = "RECOVERY",
                            summary = recovery.reason,
                            evidence = "attempt=$attempt/$maxRetries, pauseForUser=${recovery.shouldPauseForUser}"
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
                                updateStepStatus(
                                    stepRowId,
                                    status = "VERIFIED",
                                    result = "Confirmed after user intervention.",
                                    evidence = recovery.reason
                                )
                                persistCheckpoint(taskId, verifiedCount, stepPairs.size, totalRetries, "Confirmed step ${currentStep.stepOrder} after user intervention.")
                                _commandCenterState.value = _commandCenterState.value.copy(completedSteps = verifiedCount)
                            } else {
                                updateStepStatus(stepRowId, "FAILED", verification.failureDiagnosis ?: "Halted", verification.evidenceSummary)
                                markMissionHalted(taskId, recovery.reason)
                                return
                            }
                        } else if (nextStepCandidate != null) {
                            currentStep = nextStepCandidate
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
                            finalReport = "ORION completed mission '$goal' ($verifiedCount/${stepPairs.size} verified steps, $totalRetries recovery retries).",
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
                "Execution paused by user. Tap Resume to continue from verified checkpoint."
            } else {
                "Resuming autonomous execution from verified checkpoint…"
            }
        )
    }

    fun triggerEmergencyStop() {
        emergencyStoppedFlag = true
        pausedFlag = false
        approvalDeferred?.complete(false)
        activeExecutionJob?.cancel()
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
            plannedNextAction = if (isEmergency) "Emergency Stopped" else "Paused — Resume available in Missions"
        )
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
