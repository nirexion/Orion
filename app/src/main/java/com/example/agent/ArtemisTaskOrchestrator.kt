package com.example.agent

import android.content.Context
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.OrionDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class ActiveRuntimeTelemetry(
    val activeTaskId: Long? = null,
    val activeGoal: String = "",
    val profile: String = "PRO",
    val status: String = "IDLE",
    val currentComponent: String = "Standby",
    val currentStepOrder: Int = 0,
    val totalSteps: Int = 0,
    val awaitingConfirmationStep: AgentStepEntity? = null,
    val lastEvidence: String = ""
)

/**
 * COMPONENT 11: Task State Manager & Orchestrator
 * Coordinates all 12 ARTEMIS-inspired components with support for:
 * - FLASH and PRO execution profiles
 * - Step-by-step execution & live telemetry
 * - Pause, Resume, Cancel
 * - Sensitive action user confirmation gates
 * - Bounded retries, timeouts, and loop detection
 */
class ArtemisTaskOrchestrator(
    private val context: Context,
    private val dao: OrionDao,
    private val scope: CoroutineScope
) {
    private val intentEngine = IntentUnderstandingEngine()
    val toolRegistry = StructuredToolRegistry()
    private val plannerEngine = TaskAndExecutionPlanner(toolRegistry)
    private val permissionEvaluator = PermissionEvaluatorEngine()
    private val actionExecutor = AndroidActionExecutor(context)
    private val verificationEngine = VerificationAndRecoveryEngine()
    private val auditLogger = AuditHistoryLogger(dao)

    private val _telemetry = MutableStateFlow(ActiveRuntimeTelemetry())
    val telemetry: StateFlow<ActiveRuntimeTelemetry> = _telemetry.asStateFlow()

    private var activeJob: Job? = null
    @Volatile
    private var isPausedFlag: Boolean = false

    fun createAndStartTask(
        goal: String,
        profile: String, // "FLASH" or "PRO"
        selectedModelId: String,
        safetyPolicy: String,
        latestOcrSnapshot: String?
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        activeJob?.cancel()
        isPausedFlag = false
        verificationEngine.resetSession()

        activeJob = scope.launch(Dispatchers.IO) {
            // 1. Create Task record
            val initialTask = AgentTaskEntity(
                goal = cleanGoal,
                profile = profile,
                modelId = selectedModelId,
                status = "PLANNING",
                currentStepIndex = 0,
                totalSteps = 0,
                checkpointNote = "Initializing $profile runtime pipeline…"
            )
            val taskId = dao.insertAgentTask(initialTask)

            _telemetry.value = ActiveRuntimeTelemetry(
                activeTaskId = taskId,
                activeGoal = cleanGoal,
                profile = profile,
                status = "PLANNING",
                currentComponent = "1. Intent Understanding"
            )

            // Component 1: Intent Understanding
            val parsedIntent = intentEngine.analyze(cleanGoal)
            auditLogger.logEvent(
                taskId = taskId,
                stepOrder = 0,
                componentName = "1. Intent Understanding",
                eventType = "GOAL_PARSED",
                summary = "Classified domain=${parsedIntent.primaryDomain}, sensitive=${parsedIntent.requiresSensitiveConfirmation}",
                evidencePayload = """{"domain":"${parsedIntent.primaryDomain}","model":"$selectedModelId","profile":"$profile"}"""
            )
            delay(180L)

            // Component 2 & 3: Task Planner & Execution Planner
            _telemetry.value = _telemetry.value.copy(
                currentComponent = "2 & 3. Task & Execution Planner ($profile)"
            )
            val plannedSpecs = plannerEngine.buildPlan(
                intent = parsedIntent,
                profile = profile,
                latestOcrText = latestOcrSnapshot
            )

            val stepEntities = plannedSpecs.map { spec ->
                val stepId = dao.insertAgentStep(
                    AgentStepEntity(
                        taskId = taskId,
                        stepOrder = spec.stepOrder,
                        title = spec.title,
                        actionType = spec.actionType.code,
                        targetPackageOrUri = spec.targetPackageOrUri,
                        payloadJson = spec.payloadJson,
                        safetyLevel = spec.safetyLevel,
                        verificationRule = spec.verificationRule,
                        status = "PENDING"
                    )
                )
                AgentStepEntity(
                    id = stepId,
                    taskId = taskId,
                    stepOrder = spec.stepOrder,
                    title = spec.title,
                    actionType = spec.actionType.code,
                    targetPackageOrUri = spec.targetPackageOrUri,
                    payloadJson = spec.payloadJson,
                    safetyLevel = spec.safetyLevel,
                    verificationRule = spec.verificationRule,
                    status = "PENDING"
                )
            }

            auditLogger.logEvent(
                taskId = taskId,
                stepOrder = 0,
                componentName = "2. Task Planner",
                eventType = "PLAN_GENERATED",
                summary = "Generated ${stepEntities.size} structured steps under $profile profile.",
                evidencePayload = """{"stepCount":${stepEntities.size},"profile":"$profile"}"""
            )

            dao.updateAgentTask(
                initialTask.copy(
                    id = taskId,
                    status = "EXECUTING",
                    totalSteps = stepEntities.size,
                    checkpointNote = "Plan ready (${stepEntities.size} steps)."
                )
            )

            executeRemainingSteps(
                taskId = taskId,
                profile = profile,
                safetyPolicy = safetyPolicy,
                latestOcrSnapshot = latestOcrSnapshot
            )
        }
    }

    private suspend fun executeRemainingSteps(
        taskId: Long,
        profile: String,
        safetyPolicy: String,
        latestOcrSnapshot: String?
    ) {
        val maxRetries = if (profile.equals("PRO", ignoreCase = true)) 2 else 1
        val task = dao.getAgentTaskById(taskId) ?: return
        val steps = dao.getStepsForTaskSnapshot(taskId)

        OrionTaskForegroundService.notifyTaskProgress(
            context = context,
            goal = task.goal,
            profile = profile,
            progressText = "Running (${steps.count { it.status == "VERIFIED" }}/${steps.size})"
        )

        for (step in steps) {
            if (step.status == "VERIFIED" || step.status == "SKIPPED") continue

            // Respect Pause state
            while (isPausedFlag) {
                _telemetry.value = _telemetry.value.copy(
                    status = "PAUSED",
                    currentComponent = "11. Task State Manager (Paused)"
                )
                delay(250L)
            }

            // Component 4: Tool Registry Validation
            if (!toolRegistry.isActionRegistered(step.actionType)) {
                val failedStep = step.copy(
                    status = "FAILED",
                    executionResult = "Rejected unregistered action type: ${step.actionType}"
                )
                dao.updateAgentStep(failedStep)
                failTask(taskId, "Security rejection: unregistered action ${step.actionType}")
                return
            }

            // Component 5: Permission Evaluator & Safety Confirmation Gate
            _telemetry.value = _telemetry.value.copy(
                status = "EXECUTING",
                currentComponent = "5. Permission & Safety Evaluator",
                currentStepOrder = step.stepOrder,
                totalSteps = steps.size
            )

            val needsConfirmation = permissionEvaluator.requiresUserConfirmation(
                stepSafetyLevel = step.safetyLevel,
                userSafetyPolicy = safetyPolicy
            ) && step.status != "APPROVED_BY_USER"

            if (needsConfirmation) {
                val awaitingStep = step.copy(status = "AWAITING_USER")
                dao.updateAgentStep(awaitingStep)
                val currentTask = dao.getAgentTaskById(taskId) ?: task
                dao.updateAgentTask(
                    currentTask.copy(
                        status = "AWAITING_CONFIRMATION",
                        currentStepIndex = step.stepOrder,
                        checkpointNote = "Paused at Step ${step.stepOrder}: Awaiting user approval for ${step.actionType}."
                    )
                )
                auditLogger.logEvent(
                    taskId = taskId,
                    stepOrder = step.stepOrder,
                    componentName = "5. Permission Evaluator",
                    eventType = "CONFIRMATION_REQUIRED",
                    summary = "Step ${step.stepOrder} (${step.title}) requires explicit user confirmation.",
                    evidencePayload = step.payloadJson
                )
                _telemetry.value = _telemetry.value.copy(
                    status = "AWAITING_CONFIRMATION",
                    currentComponent = "5. Safety Confirmation Gate",
                    awaitingConfirmationStep = awaitingStep
                )
                OrionTaskForegroundService.notifyTaskProgress(
                    context = context,
                    goal = task.goal,
                    profile = profile,
                    progressText = "Awaiting user approval (Step ${step.stepOrder})"
                )
                return
            }

            // Component 10: Loop Detection
            if (verificationEngine.detectLoop(step.actionType, step.targetPackageOrUri, step.payloadJson)) {
                auditLogger.logEvent(
                    taskId = taskId,
                    stepOrder = step.stepOrder,
                    componentName = "10. Failure Recovery & Loop Detector",
                    eventType = "LOOP_ABORTED",
                    summary = "Aborted repeated identical action signature for ${step.actionType}.",
                    evidencePayload = step.payloadJson
                )
                failTask(taskId, "Loop detected on step ${step.stepOrder} (${step.actionType}). Execution safely halted.")
                return
            }

            // Component 6: Action Executor with Bounded Retries & Timeouts
            val runningStep = step.copy(status = "RUNNING")
            dao.updateAgentStep(runningStep)

            _telemetry.value = _telemetry.value.copy(
                status = "EXECUTING",
                currentComponent = "6. Android Action Executor",
                currentStepOrder = step.stepOrder,
                totalSteps = steps.size,
                awaitingConfirmationStep = null
            )

            val actionEnum = StructuredActionType.entries.first { it.code == step.actionType }
            val dryRun = permissionEvaluator.isDryRunMode(safetyPolicy)
            var attempt = 0
            var stepOutcome: ExecutionStepOutcome? = null

            while (attempt <= maxRetries) {
                attempt++
                try {
                    stepOutcome = withTimeout(if (profile == "PRO") 12_000L else 6_000L) {
                        actionExecutor.executeAction(
                            actionType = actionEnum,
                            targetPackageOrUri = step.targetPackageOrUri,
                            payloadJson = step.payloadJson,
                            dryRun = dryRun,
                            latestOcrSnapshot = latestOcrSnapshot
                        )
                    }
                    if (stepOutcome.success) break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    stepOutcome = ExecutionStepOutcome(
                        success = false,
                        resultSummary = "Attempt $attempt timed out or failed: ${e.localizedMessage}",
                        supportingEvidence = "Evidence[RetryEngine]: attempt=$attempt/$maxRetries",
                        durationMs = 200L
                    )
                }
                if (attempt <= maxRetries) {
                    delay(200L)
                }
            }

            val finalOutcome = stepOutcome ?: ExecutionStepOutcome(
                success = false,
                resultSummary = "No outcome produced",
                supportingEvidence = "",
                durationMs = 0L
            )

            // Component 9: Verification Engine
            _telemetry.value = _telemetry.value.copy(
                status = "VERIFYING",
                currentComponent = "9. Verification Engine",
                lastEvidence = finalOutcome.supportingEvidence
            )
            delay(160L)

            val isVerified = verificationEngine.verifyStepOutcome(finalOutcome)
            if (isVerified) {
                val verifiedStep = step.copy(
                    status = "VERIFIED",
                    executionResult = finalOutcome.resultSummary,
                    supportingEvidence = finalOutcome.supportingEvidence,
                    durationMs = finalOutcome.durationMs
                )
                dao.updateAgentStep(verifiedStep)

                auditLogger.logEvent(
                    taskId = taskId,
                    stepOrder = step.stepOrder,
                    componentName = "9. Verification Engine",
                    eventType = "STEP_VERIFIED",
                    summary = "${step.title} — ${finalOutcome.resultSummary}",
                    evidencePayload = finalOutcome.supportingEvidence
                )

                val currentTask = dao.getAgentTaskById(taskId) ?: task
                dao.updateAgentTask(
                    currentTask.copy(
                        currentStepIndex = step.stepOrder,
                        retryCount = currentTask.retryCount + (attempt - 1).coerceAtLeast(0),
                        checkpointNote = "Checkpoint ${step.stepOrder}/${steps.size} verified (${finalOutcome.durationMs}ms).",
                        updatedAt = System.currentTimeMillis()
                    )
                )

                if (profile.equals("PRO", ignoreCase = true)) {
                    OrionCheckpointWorker.enqueueCheckpointSync(context, taskId)
                }
            } else {
                val failedStep = step.copy(
                    status = "FAILED",
                    executionResult = finalOutcome.resultSummary,
                    supportingEvidence = finalOutcome.supportingEvidence,
                    durationMs = finalOutcome.durationMs
                )
                dao.updateAgentStep(failedStep)
                failTask(taskId, "Step ${step.stepOrder} failed verification: ${finalOutcome.resultSummary}")
                return
            }
        }

        // All steps verified!
        val completedSteps = dao.getStepsForTaskSnapshot(taskId)
        val totalDurationMs = completedSteps.sumOf { it.durationMs }
        val currentTask = dao.getAgentTaskById(taskId) ?: task
        val finalReport = buildString {
            append("$profile Profile Execution Report: ")
            append("Completed ${completedSteps.size}/${completedSteps.size} structured steps in ${totalDurationMs}ms ")
            append("using model `${currentTask.modelId}`. ")
            append("All steps produced deterministic verification evidence.")
        }

        dao.updateAgentTask(
            currentTask.copy(
                status = "COMPLETED",
                currentStepIndex = completedSteps.size,
                totalSteps = completedSteps.size,
                checkpointNote = "All ${completedSteps.size} checkpoints verified.",
                finalReport = finalReport,
                updatedAt = System.currentTimeMillis()
            )
        )

        auditLogger.logEvent(
            taskId = taskId,
            stepOrder = completedSteps.size,
            componentName = "12. Audit History",
            eventType = "TASK_COMPLETED",
            summary = finalReport,
            evidencePayload = """{"totalSteps":${completedSteps.size},"totalDurationMs":$totalDurationMs}"""
        )

        _telemetry.value = _telemetry.value.copy(
            status = "COMPLETED",
            currentComponent = "12. Audit History (Complete)",
            currentStepOrder = completedSteps.size,
            totalSteps = completedSteps.size,
            awaitingConfirmationStep = null
        )
        OrionTaskForegroundService.stopTaskService(context)
    }

    fun approveAwaitingStep(
        safetyPolicy: String,
        latestOcrSnapshot: String?
    ) {
        val current = _telemetry.value
        val taskId = current.activeTaskId ?: return
        val awaitingStep = current.awaitingConfirmationStep ?: return

        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            dao.updateAgentStep(awaitingStep.copy(status = "APPROVED_BY_USER"))
            auditLogger.logEvent(
                taskId = taskId,
                stepOrder = awaitingStep.stepOrder,
                componentName = "5. Permission Evaluator",
                eventType = "USER_APPROVED_STEP",
                summary = "User explicitly approved step ${awaitingStep.stepOrder} (${awaitingStep.title}).",
                evidencePayload = awaitingStep.payloadJson
            )
            executeRemainingSteps(
                taskId = taskId,
                profile = current.profile,
                safetyPolicy = safetyPolicy,
                latestOcrSnapshot = latestOcrSnapshot
            )
        }
    }

    fun pauseActiveTask() {
        val taskId = _telemetry.value.activeTaskId ?: return
        isPausedFlag = true
        scope.launch(Dispatchers.IO) {
            val task = dao.getAgentTaskById(taskId) ?: return@launch
            dao.updateAgentTask(
                task.copy(
                    status = "PAUSED",
                    checkpointNote = "Task paused by user at step ${task.currentStepIndex}/${task.totalSteps}.",
                    updatedAt = System.currentTimeMillis()
                )
            )
            _telemetry.value = _telemetry.value.copy(
                status = "PAUSED",
                currentComponent = "11. Task State Manager (Paused)"
            )
        }
    }

    fun resumeActiveTask(safetyPolicy: String, latestOcrSnapshot: String?) {
        val current = _telemetry.value
        val taskId = current.activeTaskId ?: return
        isPausedFlag = false
        scope.launch(Dispatchers.IO) {
            val task = dao.getAgentTaskById(taskId) ?: return@launch
            dao.updateAgentTask(
                task.copy(
                    status = "EXECUTING",
                    checkpointNote = "Resumed task execution.",
                    updatedAt = System.currentTimeMillis()
                )
            )
            _telemetry.value = _telemetry.value.copy(
                status = "EXECUTING",
                currentComponent = "11. Task State Manager (Resumed)"
            )
            if (activeJob?.isActive != true) {
                activeJob = scope.launch(Dispatchers.IO) {
                    executeRemainingSteps(
                        taskId = taskId,
                        profile = task.profile,
                        safetyPolicy = safetyPolicy,
                        latestOcrSnapshot = latestOcrSnapshot
                    )
                }
            }
        }
    }

    fun cancelActiveTask() {
        val taskId = _telemetry.value.activeTaskId
        isPausedFlag = false
        activeJob?.cancel()
        OrionTaskForegroundService.stopTaskService(context)
        if (taskId != null) {
            scope.launch(Dispatchers.IO) {
                val task = dao.getAgentTaskById(taskId)
                if (task != null) {
                    dao.updateAgentTask(
                        task.copy(
                            status = "CANCELLED",
                            checkpointNote = "Cancelled by user.",
                            finalReport = "Task cancelled by user at step ${task.currentStepIndex}/${task.totalSteps}.",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    auditLogger.logEvent(
                        taskId = taskId,
                        stepOrder = task.currentStepIndex,
                        componentName = "11. Task State Manager",
                        eventType = "TASK_CANCELLED",
                        summary = "User cancelled task execution.",
                        evidencePayload = "{}"
                    )
                }
                _telemetry.value = _telemetry.value.copy(
                    status = "CANCELLED",
                    currentComponent = "Cancelled",
                    awaitingConfirmationStep = null
                )
            }
        }
    }

    private suspend fun failTask(taskId: Long, reason: String) {
        val task = dao.getAgentTaskById(taskId) ?: return
        dao.updateAgentTask(
            task.copy(
                status = "FAILED",
                checkpointNote = reason,
                finalReport = "Task failed: $reason",
                updatedAt = System.currentTimeMillis()
            )
        )
        _telemetry.value = _telemetry.value.copy(
            status = "FAILED",
            currentComponent = "10. Failure Recovery",
            awaitingConfirmationStep = null
        )
        OrionTaskForegroundService.stopTaskService(context)
    }
}
