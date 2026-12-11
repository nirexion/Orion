package com.example.orion.core

import com.example.orion.accessibility.UiNodeSnapshot

/**
 * Core execution phases of ORION's AI-controlled bridge loop:
 * OBSERVE -> SEND TO AI -> REASON -> VALIDATE -> ACT -> VERIFY -> RECOVER -> CONTINUE
 */
enum class AgentLoopPhase(val label: String) {
    IDLE("Bridge Standby"),
    OBSERVING("Observing Screen"),
    UNDERSTANDING("Analyzing UI State"),
    PLANNING("AI Reasoning"),
    AWAITING_APPROVAL("Awaiting Approval"),
    AWAITING_USER_INTERVENTION("User Intervention"),
    ACTING("Executing Action"),
    VERIFYING("Verifying Screen"),
    RECOVERING("Recovering"),
    PAUSED("Paused"),
    EMERGENCY_STOPPED("Emergency Stopped"),
    UNSUPPORTED_BLOCKED("Unsupported Action"),
    COMPLETED("Completed"),
    FAILED("Halted")
}

enum class ActionRiskLevel(val label: String) {
    SAFE_AUTO("Auto-Executable"),
    APPROVAL_REQUIRED("Requires Approval"),
    HUMAN_ONLY("Human Intervention Only")
}

enum class ComputerUseActionType(val code: String) {
    LAUNCH_URL("LAUNCH_URL"),
    LAUNCH_APP("LAUNCH_APP"),
    CLICK_NODE("CLICK_NODE"),
    LONG_PRESS("LONG_PRESS"),
    SWIPE("SWIPE"),
    INPUT_TEXT("INPUT_TEXT"),
    SELECT_TEXT("SELECT_TEXT"),
    COPY_AND_PROMPT_PASTE("COPY_AND_PROMPT_PASTE"),
    SCROLL_DOWN("SCROLL_DOWN"),
    SCROLL_UP("SCROLL_UP"),
    COORDINATE_TAP("COORDINATE_TAP"),
    NAVIGATE_BACK("NAVIGATE_BACK"),
    NAVIGATE_HOME("NAVIGATE_HOME"),
    WAIT_AND_OBSERVE("WAIT_AND_OBSERVE"),
    REQUEST_USER_INTERVENTION("REQUEST_USER_INTERVENTION"),
    UNSUPPORTED("UNSUPPORTED")
}

data class ObservedScreenState(
    val activePackage: String,
    val activeAppName: String,
    val hierarchyHash: String,
    val ocrHash: String,
    val nodes: List<UiNodeSnapshot>,
    val ocrText: String,
    val combinedVisibleText: String,
    val isAccessibilityConnected: Boolean,
    val isMediaProjectionActive: Boolean,
    val sensitiveAuthDetected: Boolean,
    val sensitiveAuthReason: String?,
    val capturedAtMs: Long,
    val hasScreenshotFrame: Boolean = false
) {
    val compositeSignature: String
        get() = "$activePackage|$hierarchyHash|$ocrHash"
}

data class UiUnderstandingResult(
    val detectedEnvironment: String,
    val availableControlsSummary: List<String>,
    val detectedPythonTraceback: String?,
    val detectedCudaError: String?,
    val detectedMissingFileOrModule: String?,
    val detectedVocabOrTensorMismatch: String?,
    val detectedRuntimeDisconnected: Boolean,
    val detectedGpuInfo: String?,
    val requiresHumanInterventionReason: String?,
    val stateSummary: String
)

data class PlannedMissionStep(
    val stepOrder: Int,
    val title: String,
    val rationale: String,
    val actionType: ComputerUseActionType,
    val targetLabel: String = "",
    val targetResourceId: String = "",
    val textPayload: String = "",
    val urlOrPackage: String = "",
    val fallbackX: Float? = null,
    val fallbackY: Float? = null,
    val expectedPostCondition: String = "",
    val riskLevel: ActionRiskLevel = ActionRiskLevel.SAFE_AUTO,
    val approvalReason: String = "",
    val timeoutMs: Long = 15_000L,
    val unsupportedDetail: String = ""
)

data class ActionExecutionResult(
    val executed: Boolean,
    val methodUsed: String,
    val outcomeSummary: String,
    val errorDetail: String? = null,
    val durationMs: Long = 0L,
    val isUnsupported: Boolean = false
)

data class VerificationResult(
    val verified: Boolean,
    val screenChanged: Boolean,
    val matchedExpectedText: Boolean,
    val evidenceSummary: String,
    val failureDiagnosis: String? = null,
    val isUnsupported: Boolean = false
)

data class RecoveryPlan(
    val shouldRetry: Boolean,
    val shouldPauseForUser: Boolean,
    val reason: String,
    val alternativeStep: PlannedMissionStep? = null,
    val proposedCodeFix: String? = null
)

data class PendingApprovalRequest(
    val missionId: Long,
    val stepOrder: Int,
    val stepTitle: String,
    val actionSummary: String,
    val reason: String,
    val isHumanIntervention: Boolean,
    val proposedCodeSnippet: String? = null
)

data class CommandCenterUiState(
    val phase: AgentLoopPhase = AgentLoopPhase.IDLE,
    val activeMissionId: Long? = null,
    val currentMissionTitle: String = "No active automation session",
    val currentAppLabel: String = "ORION Bridge",
    val observedScreenSummary: String = "Grant Accessibility Service & MediaProjection to let your selected AI see and control Android.",
    val aiReasoningSummary: String = "Bridge standing by. Configure OpenAI (ChatGPT API) or Gemini in Settings, or use ChatGPT App Handoff.",
    val plannedNextAction: String = "Waiting for user objective",
    val completedSteps: Int = 0,
    val totalSteps: Int = 0,
    val activeRetryCount: Int = 0,
    val maxRetries: Int = 3,
    val isPaused: Boolean = false,
    val isEmergencyStopped: Boolean = false,
    val pendingApproval: PendingApprovalRequest? = null,
    val draftPlanMissionGoal: String = "",
    val draftPlannedSteps: List<PlannedMissionStep> = emptyList(),
    val activeReasoningProviderLabel: String = "ChatGPT / OpenAI API"
) {
    val progressFraction: Float
        get() = if (totalSteps <= 0) 0f else (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
}
