package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.AgentStepEntity
import com.example.ui.OrionViewModel
import com.example.ui.components.MobileOsControlDeck
import com.example.ui.components.OrionCapabilityChip
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

@Composable
fun AgentRuntimeScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()
    val goalInput by viewModel.agentGoalInput.collectAsStateWithLifecycle()
    val telemetry by viewModel.runtimeTelemetry.collectAsStateWithLifecycle()
    val tasks by viewModel.agentTasks.collectAsStateWithLifecycle()
    val steps by viewModel.inspectedTaskSteps.collectAsStateWithLifecycle()
    val auditLogs by viewModel.recentAuditLogs.collectAsStateWithLifecycle()

    var selectedSubTab by remember { mutableStateOf("EXECUTION") } // "EXECUTION", "TOOLS", "AUDIT"

    val presetGoals = listOf(
        "Open https://developer.android.com and verify intent target",
        "Search Android World benchmark Artemis architecture",
        "Set a 90 second timer for deployment verification",
        "Share Orion Agent execution summary externally",
        "Open Android system settings for device inspection"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 1. HEADER & FLASH / PRO EXECUTION PROFILE SELECTOR
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "ARTEMIS-INSPIRED AGENT RUNTIME",
                            style = MaterialTheme.typography.titleLarge,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "12-Component Structured Pipeline • Model: ${activeModel.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    OrionStatusBadge(
                        text = telemetry.status,
                        color = when (telemetry.status) {
                            "COMPLETED" -> OrionStatusVerified
                            "AWAITING_CONFIRMATION" -> OrionStatusWarning
                            "FAILED", "CANCELLED" -> OrionStatusError
                            else -> OrionPrimaryCyan
                        }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "MANUAL EXECUTION PROFILE (LOCKED UNTIL USER SWITCHES)",
                    style = MaterialTheme.typography.labelMedium,
                    color = OrionPrimaryCyan
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileSelectionCard(
                        title = stringResource(R.string.profile_flash_title),
                        description = stringResource(R.string.profile_flash_desc),
                        selected = prefs.selectedProfile == "FLASH",
                        accentColor = OrionPrimaryCyan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("select_flash_profile_card"),
                        onClick = { viewModel.selectExecutionProfile("FLASH") }
                    )

                    ProfileSelectionCard(
                        title = stringResource(R.string.profile_pro_title),
                        description = stringResource(R.string.profile_pro_desc),
                        selected = prefs.selectedProfile == "PRO",
                        accentColor = OrionSecondaryViolet,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("select_pro_profile_card"),
                        onClick = { viewModel.selectExecutionProfile("PRO") }
                    )
                }
            }
        }

        // 1B. MOBILE OS OPERATOR CONTROL DECK (Gemini, Claude, ChatGPT + 20 Mobile OS Actions)
        item {
            MobileOsControlDeck(
                activeModelId = activeModel.modelId,
                activeModelDisplayName = activeModel.displayName,
                autonomousModeEnabled = prefs.autonomousMobileOperatorMode,
                onSelectModel = { viewModel.selectActiveModel(it) },
                onToggleAutonomousMode = { viewModel.updateAutonomousOperatorMode(it) },
                onExecuteMobileCommand = { command ->
                    viewModel.dispatchAgentTask(command)
                },
                modifier = Modifier.widthIn(max = 840.dp)
            )
        }

        // 2. SENSITIVE ACTION CONFIRMATION GATE (When Awaiting User Approval)
        val awaitingStep = telemetry.awaitingConfirmationStep
        if (telemetry.status == "AWAITING_CONFIRMATION" && awaitingStep != null) {
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    isHighlighted = true,
                    cornerRadius = 16.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Confirmation Required",
                            tint = OrionStatusWarning
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "COMPONENT 5: SENSITIVE ACTION CONFIRMATION GATE",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionStatusWarning
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Step ${awaitingStep.stepOrder}: ${awaitingStep.title}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = OrionTextPrimary
                    )
                    Text(
                        text = "Action: ${awaitingStep.actionType} • Target: ${awaitingStep.targetPackageOrUri}",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionTextSecondary
                    )
                    Text(
                        text = "Payload: ${awaitingStep.payloadJson}",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionPrimaryCyan
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { viewModel.approveSensitiveAgentStep() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusVerified,
                                contentColor = Color(0xFF032117)
                            ),
                            modifier = Modifier.testTag("approve_sensitive_step_button")
                        ) {
                            Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Approve & Execute Step")
                        }
                        OutlinedButton(
                            onClick = { viewModel.cancelAgentTask() },
                            border = BorderStroke(1.dp, OrionStatusError),
                            modifier = Modifier.testTag("reject_sensitive_step_button")
                        ) {
                            Text("Reject & Cancel Task", color = OrionStatusError)
                        }
                    }
                }
            }
        }

        // 3. TASK DISPATCHER & RUNTIME CONTROLS (Create, Pause, Resume, Cancel)
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Text(
                    text = "DISPATCH STRUCTURED AGENT TASK",
                    style = MaterialTheme.typography.labelMedium,
                    color = OrionPrimaryCyan
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = goalInput,
                    onValueChange = { viewModel.updateAgentGoalInput(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_goal_input"),
                    placeholder = {
                        Text(
                            text = "Enter autonomous device goal (e.g., 'Search Android MediaProjection docs' or 'Set 60 second timer')…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextSecondary
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder,
                        focusedTextColor = OrionTextPrimary,
                        unfocusedTextColor = OrionTextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presetGoals.forEachIndexed { index, preset ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = OrionSecondaryBackground,
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            modifier = Modifier
                                .testTag("preset_task_chip_$index")
                                .clickable { viewModel.dispatchAgentTask(preset) }
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { viewModel.dispatchAgentTask() },
                        enabled = goalInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionPrimaryCyan,
                            contentColor = Color(0xFF031421)
                        ),
                        modifier = Modifier.testTag("dispatch_agent_task_button")
                    ) {
                        Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run (${prefs.selectedProfile})")
                    }

                    if (telemetry.status == "EXECUTING" || telemetry.status == "PLANNING") {
                        OutlinedButton(
                            onClick = { viewModel.pauseAgentTask() },
                            border = BorderStroke(1.dp, OrionStatusWarning),
                            modifier = Modifier.testTag("pause_agent_task_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = "Pause",
                                tint = OrionStatusWarning
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pause", color = OrionStatusWarning)
                        }
                    }

                    if (telemetry.status == "PAUSED") {
                        Button(
                            onClick = { viewModel.resumeAgentTask() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusVerified,
                                contentColor = Color(0xFF032117)
                            ),
                            modifier = Modifier.testTag("resume_agent_task_button")
                        ) {
                            Icon(imageVector = Icons.Default.PlayArrow, contentDescription = "Resume")
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume")
                        }
                    }

                    if (telemetry.status in setOf("EXECUTING", "PAUSED", "AWAITING_CONFIRMATION", "PLANNING")) {
                        OutlinedButton(
                            onClick = { viewModel.cancelAgentTask() },
                            border = BorderStroke(1.dp, OrionStatusError),
                            modifier = Modifier.testTag("cancel_agent_task_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "Cancel",
                                tint = OrionStatusError
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel", color = OrionStatusError)
                        }
                    }
                }
            }
        }

        // 4. SUB-NAVIGATION TABS (Execution Steps, 12-Component & Tool Schema, Audit Log)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "EXECUTION" to "Execution Trace & Tasks",
                    "TOOLS" to "12 Components & Tool Registry",
                    "AUDIT" to "Audit Evidence History"
                ).forEach { (key, title) ->
                    val active = selectedSubTab == key
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) OrionPrimaryCyan.copy(alpha = 0.18f) else OrionSecondaryBackground,
                        border = BorderStroke(1.dp, if (active) OrionPrimaryCyan else OrionGlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedSubTab = key }
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) OrionPrimaryCyan else OrionTextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        when (selectedSubTab) {
            "EXECUTION" -> {
                // Step-by-Step Verification Trace
                item {
                    Text(
                        text = "STEP-BY-STEP EXECUTION & SUPPORTING EVIDENCE (${steps.size} STEPS)",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionPrimaryCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    )
                }

                items(steps, key = { it.id }) { step ->
                    AgentStepTraceCard(step = step)
                }

                // Task History List
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "TASK EXECUTION HISTORY (${tasks.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionSecondaryViolet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    )
                }

                items(tasks, key = { it.id }) { task ->
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        cornerRadius = 14.dp,
                        onClick = { viewModel.selectTaskForInspection(task.id) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OrionStatusBadge(
                                    text = "${task.profile} • ${task.status}",
                                    color = if (task.status == "COMPLETED") OrionStatusVerified else OrionPrimaryCyan
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = task.modelId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { viewModel.deleteAgentTask(task.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete Task Record",
                                    tint = OrionTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = task.goal,
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        if (task.checkpointNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = task.checkpointNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionPrimaryCyan
                            )
                        }
                        if (task.finalReport.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = task.finalReport,
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                }
            }

            "TOOLS" -> {
                item {
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        cornerRadius = 16.dp
                    ) {
                        Text(
                            text = "12 ARTEMIS-INSPIRED RUNTIME MODULES",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionPrimaryCyan
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val components = listOf(
                            "1. Intent Understanding" to "Classifies user goal domain, target URI/package, and sensitivity.",
                            "2. Task Planner" to "Builds single-pass FLASH plans or multi-step PRO checkpoint plans.",
                            "3. Execution Planner" to "Assigns timeouts, bounded retries, and verification barriers.",
                            "4. Structured Tool Registry" to "Enforces validated action schema; prohibits arbitrary code execution.",
                            "5. Permission Evaluator" to "Enforces Android permissions & user confirmation gates.",
                            "6. Android Action Executor" to "Executes deterministic Android Intents, Clipboard, Alarm, and Share APIs.",
                            "7. Screen Observation" to "Reads explicit MediaProjection or imported screenshot buffers.",
                            "8. UI Element Identification" to "Extracts semantic buttons, inputs, links, and bounding regions.",
                            "9. Verification Engine" to "Validates post-step supporting evidence and state hashes.",
                            "10. Failure Recovery & Loop Detector" to "Aborts repeated identical action tuples and runs bounded retries.",
                            "11. Task State Manager" to "Manages Pause, Resume, Cancel, ForegroundService, and WorkManager.",
                            "12. Audit History" to "Persists immutable component-level evidence in Room SQLite."
                        )
                        components.forEach { (title, desc) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Verified,
                                    contentDescription = null,
                                    tint = OrionStatusVerified,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .padding(top = 2.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = OrionTextPrimary
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OrionTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                items(viewModel.registeredTools, key = { it.code }) { tool ->
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        cornerRadius = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tool.code,
                                style = MaterialTheme.typography.labelLarge,
                                color = OrionPrimaryCyan
                            )
                            OrionStatusBadge(
                                text = tool.defaultSafetyLevel,
                                color = if (tool.defaultSafetyLevel == "SENSITIVE_CONFIRM") OrionStatusWarning else OrionStatusVerified
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tool.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = tool.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                }
            }

            "AUDIT" -> {
                items(auditLogs, key = { it.id }) { log ->
                    OrionGlassPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = log.componentName,
                                style = MaterialTheme.typography.labelMedium,
                                color = OrionPrimaryCyan
                            )
                            OrionCapabilityChip(
                                label = "${log.eventType} • Task #${log.taskId}",
                                accentColor = OrionSecondaryViolet
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = log.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextPrimary
                        )
                        if (log.evidencePayload.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = log.evidencePayload,
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileSelectionCard(
    title: String,
    description: String,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accentColor.copy(alpha = 0.16f) else OrionSecondaryBackground,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else OrionGlassBorder
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (title.contains("FLASH")) Icons.Default.Bolt else Icons.Default.Security,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) accentColor else OrionTextPrimary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = OrionTextSecondary
            )
        }
    }
}

@Composable
private fun AgentStepTraceCard(step: AgentStepEntity) {
    val badgeColor = when (step.status) {
        "VERIFIED" -> OrionStatusVerified
        "AWAITING_USER" -> OrionStatusWarning
        "FAILED" -> OrionStatusError
        "RUNNING" -> OrionPrimaryCyan
        else -> OrionTextSecondary
    }

    OrionGlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp),
        isHighlighted = step.status == "RUNNING" || step.status == "AWAITING_USER",
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "STEP ${step.stepOrder} • ${step.actionType}",
                style = MaterialTheme.typography.labelMedium,
                color = OrionPrimaryCyan
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OrionCapabilityChip(
                    label = step.safetyLevel,
                    accentColor = if (step.safetyLevel == "SENSITIVE_CONFIRM") OrionStatusWarning else OrionStatusVerified
                )
                OrionStatusBadge(
                    text = step.status,
                    color = badgeColor
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = step.title,
            style = MaterialTheme.typography.titleMedium,
            color = OrionTextPrimary
        )
        Text(
            text = "Target: ${step.targetPackageOrUri}",
            style = MaterialTheme.typography.labelSmall,
            color = OrionTextSecondary
        )
        Text(
            text = "Verification Rule: ${step.verificationRule}",
            style = MaterialTheme.typography.bodySmall,
            color = OrionTextSecondary
        )
        if (step.executionResult.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Result (${step.durationMs}ms): ${step.executionResult}",
                style = MaterialTheme.typography.bodyMedium,
                color = OrionStatusVerified
            )
        }
        if (step.supportingEvidence.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = step.supportingEvidence,
                style = MaterialTheme.typography.labelSmall,
                color = OrionPrimaryCyan
            )
        }
    }
}
