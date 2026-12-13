package com.example.orion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.AutonomyLevel
import com.example.orion.ui.OrionAgentViewModel

@Composable
fun OrionWorkflowsScreen(
    viewModel: OrionAgentViewModel
) {
    val missionInput by viewModel.missionInputText.collectAsStateWithLifecycle()
    val cmdState by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val workflowSnap by viewModel.workflowRuntimeSnapshot.collectAsStateWithLifecycle()
    val missions by viewModel.persistedMissions.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val autonomy = AutonomyLevel.fromLevel(prefs.autonomyLevel)
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Automation Workflows",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onBackground
                    )
                    Text(
                        text = "${autonomy.shortLabel} • Max ${autonomy.maxActionsPerWorkflow} steps/workflow",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (workflowSnap.state == "RUNNING") colors.primaryContainer else colors.surfaceVariant
                ) {
                    Text(
                        text = workflowSnap.state,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (workflowSnap.state == "RUNNING") colors.onPrimaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Workflow Editor Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workflow_editor_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Multi-Step Workflow Editor",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )

                    OutlinedTextField(
                        value = missionInput,
                        onValueChange = { viewModel.updateMissionInput(it) },
                        label = { Text("Describe Android automation goal") },
                        placeholder = { Text("Open Chrome, search for Python tutorials, and open python.org") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("workflow_goal_input")
                    )

                    // Quick real presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SuggestionChip(
                            onClick = {
                                viewModel.updateMissionInput("Open Chrome, search for Python tutorials, and open the official Python website.")
                            },
                            label = { Text("Chrome Python") }
                        )
                        SuggestionChip(
                            onClick = { viewModel.planColabVerificationMission() },
                            label = { Text("Colab Check") }
                        )
                        SuggestionChip(
                            onClick = { viewModel.planSpikeAutonomousMission() },
                            label = { Text("SPIKE Audit") }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.launchAutonomousWorkflow(missionInput) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("run_workflow_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run Live Loop")
                        }
                        OutlinedButton(
                            onClick = { viewModel.planMissionFromInput() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("preview_plan_button")
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Preview Plan")
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.refreshScreenObservation(true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("observe_screen_now_button")
                    ) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Observe Current Screen Now")
                    }

                    // Draft plan preview if generated
                    if (cmdState.draftPlannedSteps.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Draft Plan (${cmdState.draftPlannedSteps.size} steps)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                cmdState.draftPlannedSteps.take(8).forEach { step ->
                                    Text(
                                        text = "${step.stepOrder}. [${step.actionType.code}] ${step.title}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = { viewModel.authorizeAndStartMission() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("authorize_draft_plan_button")
                                ) {
                                    Text("Authorize & Execute Verified Plan")
                                }
                            }
                        }
                    }
                }
            }

            // Live Execution Monitor Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_execution_monitor_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live Execution Monitor",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Text(
                            text = cmdState.phase.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primary
                        )
                    }

                    if (workflowSnap.workflowId.isNotBlank()) {
                        Text(
                            text = "Task ID: ${workflowSnap.workflowId} • ${workflowSnap.goal}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface
                        )
                    }

                    LinearProgressIndicator(
                        progress = { cmdState.progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Foreground: ${cmdState.currentAppLabel} • Steps: ${cmdState.completedSteps}/${cmdState.totalSteps} • Retries: ${cmdState.activeRetryCount}/${cmdState.maxRetries}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    Text(
                        text = cmdState.observedScreenSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = cmdState.aiReasoningSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    // Pending Approval Gate inside Live Monitor
                    cmdState.pendingApproval?.let { approval ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.error.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, colors.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Approval Gate: ${approval.stepTitle}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.error
                                )
                                Text(
                                    text = approval.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.respondToApproval(true) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Approve")
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.respondToApproval(false) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Deny")
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.togglePauseResume() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (cmdState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (cmdState.isPaused) "Resume" else "Pause")
                        }
                        Button(
                            onClick = { viewModel.stopActiveWorkflow() },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.error),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stop_workflow_button")
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Emergency STOP")
                        }
                    }
                }
            }

            // Workflow History Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workflow_history_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Workflow History (${missions.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    if (missions.isEmpty()) {
                        Text(
                            text = "No workflows executed yet. Launch a workflow above or via MCP `execute_workflow`.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        missions.take(8).forEach { mission ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = mission.goal,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.onSurface
                                        )
                                        Text(
                                            text = "${mission.status} • ${mission.currentStepIndex}/${mission.totalSteps} steps • ${mission.modelId}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                    if (mission.status != "COMPLETED") {
                                        OutlinedButton(
                                            onClick = { viewModel.resumeMission(mission.id) }
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Resume")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
