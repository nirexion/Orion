package com.example.orion.engines

import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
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
 * 1. Rejects unsupported operations transparently instead of pretending they succeeded.
 * 2. Never allows blind random tapping when target cannot be matched reliably on the observed screen.
 * 3. Forces explicit user approval for Google Auth/Drive mount, file deletion/overwrite,
 *    publishing/committing code, runtime resets, or financial actions.
 * 4. Blocks injecting credentials or interacting with password fields.
 */
class OrionActionValidator {

    private val sensitiveKeywords = listOf(
        "delete", "rm -rf", "rmtree", "overwrite", "format", "wipe",
        "mount", "google drive", "oauth", "sign in", "authorize",
        "commit", "git push", "publish", "deploy", "reset runtime", "factory reset",
        "pay", "purchase", "checkout", "billing", "buy", "transfer"
    )

    private val destructiveWeightKeywords = listOf(
        "rm -rf", "shutil.rmtree", "os.remove", "overwrite_weights", "teacher/"
    )

    fun validate(
        step: PlannedMissionStep,
        observed: ObservedScreenState,
        preserveOriginalWeightsLock: Boolean = true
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

        // Prevent random blind tapping when Accessibility is connected, nodes are visible, and target isn't found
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

        // Never allow automated input/tap onto a password field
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

        // Enforce mandatory approval for sensitive categories regardless of AI's requires_confirmation flag
        val hitsSensitiveRule = sensitiveKeywords.any { combinedText.contains(it) }
        if (step.riskLevel != ActionRiskLevel.SAFE_AUTO || hitsSensitiveRule) {
            val reason = step.approvalReason.ifBlank {
                "Action '${step.title}' affects account access, files, runtime state, publishing, or protected resources and requires explicit user confirmation."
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
            reason = "Validated structured action against ORION safety guardrails.",
            enforcedStep = step
        )
    }
}
