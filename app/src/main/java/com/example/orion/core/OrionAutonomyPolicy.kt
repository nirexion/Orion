package com.example.orion.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Configurable ORION Autonomy Levels (0-4) governing both MCP tool calls
 * and autonomous multi-step workflows.
 *
 * Security invariant: Sensitive actions (payments, sending messages, deleting files,
 * changing security settings, sensitive account/auth operations, and destructive weight
 * mutations) ALWAYS require explicit user confirmation at every autonomy level >= 1,
 * and are completely blocked at Level 0.
 */
enum class AutonomyLevel(
    val level: Int,
    val title: String,
    val shortLabel: String,
    val description: String,
    val maxActionsPerWorkflow: Int,
    val allowAutoLowRisk: Boolean,
    val allowMultiStepWorkflows: Boolean,
    val allowAutoRecovery: Boolean
) {
    LEVEL_0_OBSERVE_ONLY(
        level = 0,
        title = "Level 0 — Observe Only",
        shortLabel = "L0 Observe",
        description = "Read-only screen observation, accessibility tree inspection, and diagnostics. All device-interaction tools are blocked.",
        maxActionsPerWorkflow = 0,
        allowAutoLowRisk = false,
        allowMultiStepWorkflows = false,
        allowAutoRecovery = false
    ),
    LEVEL_1_ASSISTED(
        level = 1,
        title = "Level 1 — Assisted",
        shortLabel = "L1 Assisted",
        description = "ORION proposes each tap, swipe, app launch, or text entry and waits for explicit user approval before executing.",
        maxActionsPerWorkflow = 8,
        allowAutoLowRisk = false,
        allowMultiStepWorkflows = true,
        allowAutoRecovery = false
    ),
    LEVEL_2_CONTROLLED(
        level = 2,
        title = "Level 2 — Controlled Automation",
        shortLabel = "L2 Controlled",
        description = "Low-risk navigation and observation run automatically; sensitive actions require explicit user confirmation.",
        maxActionsPerWorkflow = 15,
        allowAutoLowRisk = true,
        allowMultiStepWorkflows = true,
        allowAutoRecovery = false
    ),
    LEVEL_3_TRUSTED_WORKFLOWS(
        level = 3,
        title = "Level 3 — Trusted Workflows",
        shortLabel = "L3 Trusted",
        description = "Multi-step verified workflows with bounded action limits, stop conditions, recovery retries, and mandatory sensitive confirmations.",
        maxActionsPerWorkflow = 30,
        allowAutoLowRisk = true,
        allowMultiStepWorkflows = true,
        allowAutoRecovery = true
    ),
    LEVEL_4_ADVANCED_AUTONOMY(
        level = 4,
        title = "Level 4 — Advanced Autonomy",
        shortLabel = "L4 Advanced",
        description = "Long-running multi-step automation with active state evaluation, error recovery, and periodic status updates. Sensitive actions still require user confirmation.",
        maxActionsPerWorkflow = 60,
        allowAutoLowRisk = true,
        allowMultiStepWorkflows = true,
        allowAutoRecovery = true
    );

    companion object {
        fun fromLevel(level: Int): AutonomyLevel =
            entries.firstOrNull { it.level == level } ?: LEVEL_2_CONTROLLED
    }
}

enum class SensitiveActionCategory(val label: String) {
    PAYMENT_OR_FINANCIAL("Payment or financial transaction"),
    SEND_COMMUNICATION("Sending a message, email, or social post"),
    DELETE_OR_DESTRUCTIVE("Deleting, wiping, or overwriting files or data"),
    SECURITY_OR_SETTINGS("Changing Android security, privacy, or system settings"),
    ACCOUNT_OR_AUTH("Sensitive account, banking, OAuth, or credential operation")
}

object OrionSafetyPolicyEvaluator {

    private val paymentKeywords = listOf(
        "pay", "payment", "purchase", "checkout", "billing", "buy now",
        "place order", "transfer money", "send money", "wire transfer", "upi pay", "confirm payment"
    )
    private val sendMessageKeywords = listOf(
        "send message", "send sms", "send email", "send mail", "post tweet",
        "publish post", "share publicly", "submit comment", "reply all", "send whatsapp", "send telegram"
    )
    private val destructiveKeywords = listOf(
        "delete", "rm -rf", "rmtree", "overwrite", "format", "wipe",
        "factory reset", "uninstall", "erase all", "clear data", "remove permanently", "reset runtime"
    )
    private val securitySettingsKeywords = listOf(
        "security settings", "device admin", "disable lock", "change password",
        "change pin", "disable 2fa", "fingerprint", "biometric", "developer options",
        "unknown sources", "grant permission", "revoke permission"
    )
    private val accountAuthKeywords = listOf(
        "mount", "google drive", "oauth", "sign in", "authorize",
        "commit", "git push", "publish", "deploy", "bank", "wallet", "seed phrase", "recovery key"
    )

    fun detectSensitiveCategory(combinedText: String): SensitiveActionCategory? {
        val lower = combinedText.lowercase()
        return when {
            paymentKeywords.any { lower.contains(it) } -> SensitiveActionCategory.PAYMENT_OR_FINANCIAL
            destructiveKeywords.any { lower.contains(it) } -> SensitiveActionCategory.DELETE_OR_DESTRUCTIVE
            sendMessageKeywords.any { lower.contains(it) } -> SensitiveActionCategory.SEND_COMMUNICATION
            securitySettingsKeywords.any { lower.contains(it) } -> SensitiveActionCategory.SECURITY_OR_SETTINGS
            accountAuthKeywords.any { lower.contains(it) } -> SensitiveActionCategory.ACCOUNT_OR_AUTH
            else -> null
        }
    }

    /**
     * Checks whether a given tool/action requires confirmation or is blocked under the active AutonomyLevel.
     * Returns pair of (allowed: Boolean, requiresConfirmation: Boolean, reason: String).
     */
    fun evaluateMcpToolAction(
        autonomyLevel: AutonomyLevel,
        isReadOnlyTool: Boolean,
        isSensitiveAction: Boolean,
        toolName: String,
        targetSummary: String,
        requireApprovalForSensitive: Boolean = true
    ): Triple<Boolean, Boolean, String> {
        if (isReadOnlyTool && !isSensitiveAction) {
            return Triple(true, false, "Read-only observation allowed at ${autonomyLevel.shortLabel}.")
        }
        return when (autonomyLevel) {
            AutonomyLevel.LEVEL_0_OBSERVE_ONLY -> Triple(
                false,
                false,
                "BLOCKED by ${autonomyLevel.title}: '$toolName' ${if (isSensitiveAction) "accesses sensitive device data" else "modifies device state"}, which is disabled in Observe Only mode."
            )
            AutonomyLevel.LEVEL_1_ASSISTED -> Triple(
                true,
                true,
                "Approval required by ${autonomyLevel.title}: confirm '$toolName' (${targetSummary.ifBlank { "device action" }})."
            )
            AutonomyLevel.LEVEL_2_CONTROLLED,
            AutonomyLevel.LEVEL_3_TRUSTED_WORKFLOWS,
            AutonomyLevel.LEVEL_4_ADVANCED_AUTONOMY -> {
                if (isSensitiveAction && requireApprovalForSensitive) {
                    Triple(
                        true,
                        true,
                        "Sensitive action confirmation required under ${autonomyLevel.title}: '$toolName' ($targetSummary)."
                    )
                } else {
                    Triple(true, false, "Permitted automatically under ${autonomyLevel.shortLabel}.")
                }
            }
        }
    }
}

/**
 * Snapshot of an active or recently completed multi-step workflow,
 * exposed to both MCP tools (`execute_workflow`, `stop_workflow`, `get_workflow_status`)
 * and ORION's Live Execution Monitor UI.
 */
data class OrionWorkflowRuntimeSnapshot(
    val workflowId: String = "",
    val goal: String = "",
    val state: String = "IDLE", // IDLE, RUNNING, PAUSED, AWAITING_APPROVAL, RECOVERING, COMPLETED, STOPPED, FAILED
    val providerLabel: String = "",
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val maxSteps: Int = 15,
    val recoveryAttempts: Int = 0,
    val startedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val timeoutMs: Long = 180_000L,
    val lastActionSummary: String = "",
    val finalResult: String = "",
    val history: List<String> = emptyList()
) {
    fun toStatusJson(): String {
        fun esc(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
        val historyJson = history.takeLast(12).joinToString(",") { "\"${esc(it)}\"" }
        return """
            {
              "workflow_id": "${esc(workflowId)}",
              "goal": "${esc(goal)}",
              "state": "${esc(state)}",
              "provider": "${esc(providerLabel)}",
              "current_step": $currentStep,
              "total_steps": $totalSteps,
              "max_steps": $maxSteps,
              "recovery_attempts": $recoveryAttempts,
              "started_at_ms": $startedAtMs,
              "updated_at_ms": $updatedAtMs,
              "timeout_ms": $timeoutMs,
              "last_action": "${esc(lastActionSummary)}",
              "final_result": "${esc(finalResult)}",
              "history": [$historyJson]
            }
        """.trimIndent()
    }
}

interface OrionWorkflowController {
    fun startWorkflow(goal: String, maxSteps: Int, providerOverride: String?): OrionWorkflowRuntimeSnapshot
    fun stopWorkflow(workflowId: String?, reason: String): OrionWorkflowRuntimeSnapshot
    fun getWorkflowStatus(workflowId: String?): OrionWorkflowRuntimeSnapshot
}

/**
 * Process-wide bus bridging MCP workflow tools and OrionTaskOrchestrator.
 */
object OrionWorkflowRuntimeBus {
    private val _snapshot = MutableStateFlow(OrionWorkflowRuntimeSnapshot())
    val snapshot: StateFlow<OrionWorkflowRuntimeSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var controller: OrionWorkflowController? = null

    fun attachController(ctrl: OrionWorkflowController) {
        controller = ctrl
    }

    fun detachController(ctrl: OrionWorkflowController) {
        if (controller === ctrl) controller = null
    }

    fun getController(): OrionWorkflowController? = controller

    fun publish(snapshot: OrionWorkflowRuntimeSnapshot) {
        _snapshot.value = snapshot
    }

    fun update(transform: (OrionWorkflowRuntimeSnapshot) -> OrionWorkflowRuntimeSnapshot) {
        _snapshot.value = transform(_snapshot.value)
    }

    fun newWorkflowId(): String = "wf-${UUID.randomUUID().toString().take(8)}"
}
