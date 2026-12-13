package com.example.orion.engines

import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.OrionSafetyPolicyEvaluator
import com.example.orion.core.PlannedMissionStep

enum class ActionValidationStatus {
    VALID_AUTO,
    REQUIRES_CONFIRMATION,
    NEEDS_CLARIFICATION,
    UNSUPPORTED
}

data class ActionValidationOutcome(
    val status: ActionValidationStatus,
    val reason: String,
    val enforcedStep: PlannedMissionStep
)

/**
 * Structured Action Validator (action-validator).
 *
 * Security & Reliability Guardrails:
 * 1. Enforces ORION Autonomy Levels 0-4 (Level 0 blocks all device mutations, Level 1 requires
 *    confirmation for every mutation, Levels 2-4 auto-run low-risk and gate sensitive actions).
 * 2. Rejects unsupported operations transparently instead of pretending they succeeded.
 * 3. Never allows blind random tapping when target cannot be matched reliably on screen.
 * 4. Forces explicit user approval for payments, sending messages, file deletion/overwrite,
 *    security settings changes, sensitive accounts/OAuth, and runtime resets.
 * 5. Blocks injecting credentials or interacting with password fields and protects SPIKE weights.
 */
class OrionActionValidator {

    private val destructiveWeightKeywords = listOf(
        "rm -rf", "shutil.rmtree", "os.remove", "overwrite_weights", "teacher/"
    )

    fun validate(
        step: PlannedMissionStep,
        observed: ObservedScreenState,
        preserveOriginalWeightsLock: Boolean = true,
        autonomyLevel: AutonomyLevel = AutonomyLevel.LEVEL_2_CONTROLLED
    ): ActionValidationOutcome {
        if (step.actionType == ComputerUseActionType.UNSUPPORTED) {
            return ActionValidationOutcome(
                status = ActionValidationStatus.UNSUPPORTED,
                reason = step.unsupportedDetail.ifBlank {
                    "Requested operation '${step.title}' is not supported via official Android UI automation."
                },
                enforcedStep = step
            )
        }

        val isReadOnly = step.actionType == ComputerUseActionType.WAIT_AND_OBSERVE
        if (!isReadOnly && autonomyLevel == AutonomyLevel.LEVEL_0_OBSERVE_ONLY) {
            return ActionValidationOutcome(
                status = ActionValidationStatus.UNSUPPORTED,
                reason = "Blocked by ${autonomyLevel.title}: '${step.title}' is a device-interaction action and Observe Only mode is active.",
                enforcedStep = step.copy(actionType = ComputerUseActionType.UNSUPPORTED)
            )
        }

        val combinedText = "${step.title} ${step.rationale} ${step.targetLabel} ${step.textPayload}".lowercase()

        // Block destructive overwrite of protected SPIKE teacher weights or checkpoints
        if (preserveOriginalWeightsLock &&
            destructiveWeightKeywords.any { combinedText.contains(it) } &&
            (combinedText.contains("rm ") || combinedText.contains("rmtree") || combinedText.contains("os.remove") || combinedText.contains("overwrite"))
        ) {
            return ActionValidationOutcome(
                status = ActionValidationStatus.UNSUPPORTED,
                reason = "Blocked by Original Weights & Checkpoints Protection Lock: ORION refuses to delete or overwrite existing weights.",
                enforcedStep = step.copy(actionType = ComputerUseActionType.UNSUPPORTED)
            )
        }

        // Prevent random blind tapping when target isn't specified reliably
        if ((step.actionType == ComputerUseActionType.CLICK_NODE || step.actionType == ComputerUseActionType.LONG_PRESS) &&
            step.targetLabel.isBlank() &&
            step.targetResourceId.isBlank() &&
            (step.fallbackX == null || step.fallbackY == null)
        ) {
            return ActionValidationOutcome(
                status = ActionValidationStatus.NEEDS_CLARIFICATION,
                reason = "Target UI control was not specified reliably; asking for clarification rather than tapping randomly.",
                enforcedStep = step.copy(
                    actionType = ComputerUseActionType.REQUEST_USER_INTERVENTION,
                    riskLevel = ActionRiskLevel.HUMAN_ONLY
                )
            )
        }

        // Never allow automated input/tap onto a password / MFA / CAPTCHA screen
        if (observed.sensitiveAuthDetected && step.actionType != ComputerUseActionType.WAIT_AND_OBSERVE &&
            step.actionType != ComputerUseActionType.REQUEST_USER_INTERVENTION
        ) {
            return ActionValidationOutcome(
                status = ActionValidationStatus.REQUIRES_CONFIRMATION,
                reason = observed.sensitiveAuthReason
                    ?: "Protected sign-in, password, MFA, or CAPTCHA screen detected — pausing for user intervention.",
                enforcedStep = step.copy(
                    riskLevel = ActionRiskLevel.HUMAN_ONLY,
                    approvalReason = observed.sensitiveAuthReason ?: "Complete authentication manually, then resume."
                )
            )
        }

        // Level 1 Assisted requires explicit confirmation for every non-read-only action
        if (!isReadOnly && autonomyLevel == AutonomyLevel.LEVEL_1_ASSISTED) {
            val reason = step.approvalReason.ifBlank {
                "Approval required by ${autonomyLevel.title}: confirm '${step.title}' before ORION executes it."
            }
            return ActionValidationOutcome(
                status = ActionValidationStatus.REQUIRES_CONFIRMATION,
                reason = reason,
                enforcedStep = step.copy(
                    riskLevel = ActionRiskLevel.APPROVAL_REQUIRED,
                    approvalReason = reason
                )
            )
        }

        // Enforce mandatory approval for sensitive categories regardless of AI's requires_confirmation flag
        val sensitiveCategory = OrionSafetyPolicyEvaluator.detectSensitiveCategory(combinedText)
        if (step.riskLevel != ActionRiskLevel.SAFE_AUTO || sensitiveCategory != null) {
            val reason = step.approvalReason.ifBlank {
                if (sensitiveCategory != null) {
                    "Sensitive action (${sensitiveCategory.label}): '${step.title}' requires explicit user confirmation."
                } else {
                    "Action '${step.title}' affects account access, files, runtime state, publishing, or protected resources and requires explicit user confirmation."
                }
            }
            return ActionValidationOutcome(
                status = ActionValidationStatus.REQUIRES_CONFIRMATION,
                reason = reason,
                enforcedStep = step.copy(
                    riskLevel = if (step.riskLevel == ActionRiskLevel.HUMAN_ONLY) {
                        ActionRiskLevel.HUMAN_ONLY
                    } else {
                        ActionRiskLevel.APPROVAL_REQUIRED
                    },
                    approvalReason = reason
                )
            )
        }

        return ActionValidationOutcome(
            status = ActionValidationStatus.VALID_AUTO,
            reason = "Validated structured action under ${autonomyLevel.shortLabel}.",
            enforcedStep = step
        )
    }
}
