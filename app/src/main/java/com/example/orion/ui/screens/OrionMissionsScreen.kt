package com.example.orion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PrecisionManufacturing
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.ActionRiskLevel
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.orion.spike.WorkspaceNodeStatus
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionStatusBadge
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

/**
 * Tab 3 — Automation (Live AI-Controlled Bridge Loop, Google Colab Verification,
 * SPIKE LLM First Mission, and Persistent Recovery Checkpoints).
 */
@Composable
fun OrionMissionsScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val missionInput by viewModel.missionInputText.collectAsStateWithLifecycle()
    val cmd by viewModel.commandCenterState.collectAsStateWithLifecycle()
    val spike by viewModel.spikeWorkspace.collectAsStateWithLifecycle()
    val persistedMissions by viewModel.persistedMissions.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Text(
                    text = "Automation & Colab Control",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = OrionTextPrimary
                )
                Text(
                    text = "Observe → Send to Selected AI → Validate Structured Action → Execute → Verify.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
        }

        // 1. OBJECTIVE LAUNCHER (Live AI Bridge Loop OR Structured Plan Preview)
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                OutlinedTextField(
                    value = missionInput,
                    onValueChange = { viewModel.updateMissionInput(it) },
                    label = { Text("Automation Objective") },
                    placeholder = {
                        Text("Continue developing my SPIKE LLM project on Google Colab.")
                    },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mission_objective_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.launchLiveAiBridgeSession() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionElectricBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("start_live_ai_bridge_loop_button")
                    ) {
                        Icon(Icons.Default.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run AI Loop", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { viewModel.planMissionFromInput() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionPrimaryCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("generate_mission_plan_button")
                    ) {
                        Icon(
                            Icons.Default.PrecisionManufacturing,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Preview Plan", color = OrionPrimaryCyan, maxLines = 1)
                    }
                }
            }
        }

        // 2. GENERATED PLAN PREVIEW & EXPLICIT AUTHORIZATION GATE
        if (cmd.draftPlannedSteps.isNotEmpty()) {
            item {
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    isHighlighted = true,
                    cornerRadius = 20.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PLANNED ACTIONS (${cmd.draftPlannedSteps.size} STEPS)",
                            style = MaterialTheme.typography.labelLarge,
                            color = OrionPrimaryCyan
                        )
                        OrionStatusBadge(
                            text = "REVIEW PLAN",
                            color = OrionStatusWarning
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = cmd.aiReasoningSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    cmd.draftPlannedSteps.forEach { step ->
                        val isSensitive = step.riskLevel != ActionRiskLevel.SAFE_AUTO
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = OrionElevatedSurface,
                            border = BorderStroke(
                                1.dp,
                                if (isSensitive) OrionStatusWarning.copy(alpha = 0.55f) else OrionGlassBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${step.stepOrder}. ${step.title}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = OrionTextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OrionStatusBadge(
                                        text = if (isSensitive) "APPROVAL" else "AUTO",
                                        color = if (isSensitive) OrionStatusWarning else OrionStatusVerified
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "${step.actionType.code} • ${step.rationale}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OrionTextSecondary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { viewModel.authorizeAndStartMission() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionStatusVerified,
                            contentColor = Color(0xFF031710)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("authorize_and_run_mission_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Authorize & Execute Verified Steps")
                    }
                }
            }
        }

        // 3. READY-TO-USE MISSION #1: SPIKE LLM DEVELOPMENT ON GOOGLE COLAB
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 20.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = OrionSecondaryViolet,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "SPIKE — First Ready-to-Use Mission",
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = "\"Continue developing my SPIKE LLM project.\"",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrionStatusBadge(text = "GPU: ${spike.gpuHardwareLabel}", color = OrionPrimaryCyan)
                    OrionStatusBadge(
                        text = if (spike.preserveOriginalWeightsLocked) "Weights Lock: ON" else "Weights Lock: OFF",
                        color = if (spike.preserveOriginalWeightsLocked) OrionStatusVerified else OrionStatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Workspace: ${spike.driveRootPath}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = OrionTextSecondary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = OrionBackground,
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        spike.directories.forEach { dir ->
                            val statusColor = when (dir.status) {
                                WorkspaceNodeStatus.VERIFIED,
                                WorkspaceNodeStatus.CREATED_SAFE -> OrionStatusVerified
                                WorkspaceNodeStatus.MISSING -> OrionStatusError
                                WorkspaceNodeStatus.UNCHECKED -> OrionTextMuted
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (dir.protectFromOverwrite) Icons.Default.Lock else Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = if (dir.protectFromOverwrite) OrionStatusWarning else OrionPrimaryCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = dir.relativePath,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = OrionTextPrimary
                                    )
                                }
                                Text(
                                    text = dir.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.planSpikeAutonomousMission() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionSecondaryViolet,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("plan_spike_workflow_button")
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Launch SPIKE", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { viewModel.planColabVerificationMission() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrionPrimaryCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("plan_colab_verification_button")
                    ) {
                        Icon(Icons.Default.Science, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Colab Test Cell", color = OrionPrimaryCyan, maxLines = 1)
                    }
                }
            }
        }

        // 4. PERSISTENT EXECUTION QUEUE & RECOVERY CHECKPOINTS
        item {
            Text(
                text = "PERSISTENT RECOVERY QUEUE (${persistedMissions.size})",
                style = MaterialTheme.typography.labelLarge,
                color = OrionTextSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .padding(top = 6.dp)
            )
        }

        items(persistedMissions, key = { it.id }) { mission ->
            val canResume = mission.status != "COMPLETED" && mission.status != "EXECUTING"
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OrionSecondaryBackground,
                border = BorderStroke(1.dp, OrionGlassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = mission.goal,
                            style = MaterialTheme.typography.titleSmall,
                            color = OrionTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        OrionStatusBadge(
                            text = mission.status,
                            color = when (mission.status) {
                                "COMPLETED" -> OrionStatusVerified
                                "PAUSED" -> OrionStatusWarning
                                "CANCELLED", "FAILED" -> OrionStatusError
                                else -> OrionPrimaryCyan
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Checkpoint: ${mission.currentStepIndex}/${mission.totalSteps} verified • ${mission.checkpointNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                    if (canResume) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.resumeMission(mission.id) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrionPrimaryCyan),
                            modifier = Modifier.testTag("resume_mission_${mission.id}")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = OrionPrimaryCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume From Verified Checkpoint", color = OrionPrimaryCyan)
                        }
                    }
                }
            }
        }
    }
}
