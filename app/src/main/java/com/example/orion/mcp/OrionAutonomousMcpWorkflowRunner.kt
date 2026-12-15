package com.example.orion.mcp

import com.example.orion.core.AutonomyLevel
import com.example.orion.core.OrionSafetyPolicyEvaluator
import com.example.orion.core.OrionWorkflowRuntimeBus
import com.example.orion.core.OrionWorkflowRuntimeSnapshot
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.delay

/**
 * Executes multi-step autonomous local Android workflows dispatched by an external AI MCP Server
 * directly through ORION's validated Android MCP tools, updating OrionWorkflowRuntimeBus in real time.
 */
class OrionAutonomousMcpWorkflowRunner(
    private val stepExecutor: suspend (toolName: String, args: Map<String, Any?>, clientName: String) -> McpToolResult
) {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any>>(mapType)

    suspend fun runPlan(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        awaitApproval: suspend (reason: String, summary: String) -> Boolean,
        recordAudit: (status: String, summary: String) -> Unit
    ): McpToolResult {
        val goal = (arguments["goal"] as? String).orEmpty().trim()
        val workflowName = (arguments["workflow_name"] as? String).orEmpty().trim().ifBlank { "AI-Dispatched Workflow" }
        @Suppress("UNCHECKED_CAST")
        val rawSteps = arguments["steps"] as? List<Map<String, Any?>> ?: emptyList()
        val stopOnError = (arguments["stop_on_error"] as? Boolean) ?: true

        if (goal.isBlank() && rawSteps.isEmpty()) {
            val msg = "Provide 'goal' and a non-empty 'steps' array to execute an autonomous local Android workflow."
            recordAudit("ERROR", msg)
            return McpToolResult(content = listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
        if (rawSteps.isEmpty()) {
            val msg = "Parameter 'steps' must contain at least one Android action step."
            recordAudit("ERROR", msg)
            return McpToolResult(content = listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
        if (!autonomy.allowMultiStepWorkflows || autonomy == AutonomyLevel.LEVEL_0_OBSERVE_ONLY) {
            val msg = "BLOCKED by ${autonomy.title}: autonomous multi-step workflows require Autonomy Level 1 or higher."
            recordAudit("BLOCKED", msg)
            return McpToolResult(content = listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }

        val maxAllowed = autonomy.maxActionsPerWorkflow.coerceIn(1, 20)
        val boundedSteps = rawSteps.take(maxAllowed)

        // Check sensitivity across goal + all step arguments before launching
        val fullPlanSummary = buildString {
            append(goal)
            boundedSteps.forEach { st ->
                append(' ').append(st["tool"]).append(' ').append(st["arguments"])
            }
        }
        val sensitive = OrionSafetyPolicyEvaluator.detectSensitiveCategory(fullPlanSummary)
        if (autonomy == AutonomyLevel.LEVEL_1_ASSISTED || sensitive != null) {
            val reason = sensitive?.let { "Autonomous plan touches sensitive category (${it.label})." }
                ?: "Approval required under ${autonomy.title} to execute ${boundedSteps.size}-step AI workflow."
            if (!awaitApproval(reason, "$workflowName: ${goal.ifBlank { "${boundedSteps.size} steps" }}".take(90))) {
                val msg = "DENIED BY USER: Autonomous workflow '$workflowName' was not approved on Android."
                recordAudit("BLOCKED", msg)
                return McpToolResult(content = listOf(mapOf("type" to "text", "text" to msg)), isError = true)
            }
        }

        val workflowId = OrionWorkflowRuntimeBus.newWorkflowId()
        val startedAt = System.currentTimeMillis()
        val history = mutableListOf<String>()
        val stepReports = mutableListOf<Map<String, Any>>()

        OrionWorkflowRuntimeBus.publish(
            OrionWorkflowRuntimeSnapshot(
                workflowId = workflowId,
                goal = goal.ifBlank { workflowName },
                state = "RUNNING",
                providerLabel = "Peer AI MCP ($clientName)",
                currentStep = 0,
                totalSteps = boundedSteps.size,
                maxSteps = maxAllowed,
                startedAtMs = startedAt,
                updatedAtMs = startedAt,
                lastActionSummary = "Starting autonomous workflow '$workflowName' (${boundedSteps.size} steps)"
            )
        )

        var failedSteps = 0
        var finalState = "COMPLETED"
        var finalSummary = "Completed ${boundedSteps.size} autonomous steps on local Android."

        for ((index, rawStep) in boundedSteps.withIndex()) {
            val stepNum = index + 1
            val runtimeState = OrionMcpStateBus.state.value
            if (runtimeState.emergencyStopped || runtimeState.isPaused) {
                finalState = "STOPPED"
                finalSummary = "Halted before step $stepNum due to user Emergency Stop / Pause."
                history.add("Step $stepNum STOPPED: Emergency Stop or Pause active")
                break
            }
            if (OrionWorkflowRuntimeBus.snapshot.value.workflowId == workflowId &&
                OrionWorkflowRuntimeBus.snapshot.value.state == "STOPPED"
            ) {
                finalState = "STOPPED"
                finalSummary = "Workflow stopped by user or external stop_workflow call before step $stepNum."
                history.add("Step $stepNum STOPPED externally")
                break
            }

            val stepTool = (rawStep["tool"] as? String).orEmpty().trim()
            @Suppress("UNCHECKED_CAST")
            val stepArgs = rawStep["arguments"] as? Map<String, Any?> ?: emptyMap()
            val postDelayMs = ((rawStep["delay_ms"] as? Number)?.toLong() ?: 350L).coerceIn(0L, 5_000L)
            val stepStart = System.currentTimeMillis()

            OrionWorkflowRuntimeBus.update {
                it.copy(
                    currentStep = stepNum,
                    updatedAtMs = stepStart,
                    lastActionSummary = "Step $stepNum/${boundedSteps.size}: $stepTool"
                )
            }

            if (stepTool !in ALLOWED_PLAN_STEP_TOOLS) {
                failedSteps++
                val errText = "Unsupported or disallowed step tool '$stepTool' in autonomous plan."
                history.add("Step $stepNum ($stepTool) FAILED: $errText")
                stepReports.add(
                    linkedMapOf(
                        "step" to stepNum,
                        "tool" to stepTool,
                        "ok" to false,
                        "latency_ms" to (System.currentTimeMillis() - stepStart),
                        "output" to errText
                    )
                )
                if (stopOnError) {
                    finalState = "FAILED"
                    finalSummary = errText
                    break
                }
                continue
            }

            val stepResult = if (stepTool == "wait") {
                val waitMs = ((stepArgs["ms"] as? Number)?.toLong() ?: 1000L).coerceIn(100L, 5_000L)
                delay(waitMs)
                McpToolResult(content = listOf(mapOf("type" to "text", "text" to "Waited ${waitMs}ms.")), isError = false)
            } else {
                stepExecutor(stepTool, stepArgs, clientName)
            }

            val stepLatency = System.currentTimeMillis() - stepStart
            val outputText = stepResult.content
                .mapNotNull { it["text"] as? String }
                .joinToString("\n")
                .take(1200)

            stepReports.add(
                linkedMapOf(
                    "step" to stepNum,
                    "tool" to stepTool,
                    "ok" to !stepResult.isError,
                    "latency_ms" to stepLatency,
                    "output" to outputText
                )
            )
            history.add("Step $stepNum ($stepTool) ${if (stepResult.isError) "FAILED" else "OK"} (${stepLatency}ms)")

            if (stepResult.isError) {
                failedSteps++
                if (stopOnError) {
                    finalState = "FAILED"
                    finalSummary = "Step $stepNum ($stepTool) failed: ${outputText.take(240)}"
                    break
                }
            } else if (postDelayMs > 0 && stepNum < boundedSteps.size) {
                delay(postDelayMs)
            }
        }

        if (finalState == "COMPLETED" && failedSteps > 0) {
            finalState = "COMPLETED_WITH_WARNINGS"
            finalSummary = "Executed ${stepReports.size} steps with $failedSteps non-fatal step errors."
        }

        val finishedAt = System.currentTimeMillis()
        OrionWorkflowRuntimeBus.publish(
            OrionWorkflowRuntimeSnapshot(
                workflowId = workflowId,
                goal = goal.ifBlank { workflowName },
                state = finalState,
                providerLabel = "Peer AI MCP ($clientName)",
                currentStep = stepReports.size,
                totalSteps = boundedSteps.size,
                maxSteps = maxAllowed,
                startedAtMs = startedAt,
                updatedAtMs = finishedAt,
                lastActionSummary = history.lastOrNull().orEmpty(),
                finalResult = finalSummary,
                history = history
            )
        )

        val payload = linkedMapOf<String, Any>(
            "workflow_id" to workflowId,
            "workflow_name" to workflowName,
            "goal" to goal,
            "state" to finalState,
            "executed_steps" to stepReports.size,
            "planned_steps" to boundedSteps.size,
            "failed_steps" to failedSteps,
            "elapsed_ms" to (finishedAt - startedAt),
            "summary" to finalSummary,
            "steps" to stepReports
        )
        val jsonText = mapAdapter.toJson(payload)
        recordAudit(
            if (finalState == "COMPLETED") "VERIFIED" else "ERROR",
            "$workflowId ($finalState): ${stepReports.size}/${boundedSteps.size} steps"
        )
        return McpToolResult(
            content = listOf(mapOf("type" to "text", "text" to jsonText)),
            isError = finalState == "FAILED" || finalState == "STOPPED",
            structuredContent = payload
        )
    }

    companion object {
        val ALLOWED_PLAN_STEP_TOOLS = setOf(
            "observe_screen",
            "get_screen",
            "get_accessibility_tree",
            "get_device_status",
            "get_installed_apps",
            "open_app",
            "open_url",
            "tap_element",
            "tap",
            "long_press_element",
            "type_text",
            "swipe",
            "swipe_or_scroll",
            "press_back",
            "navigate_device",
            "colab_inspect_state",
            "wait"
        )
    }
}
