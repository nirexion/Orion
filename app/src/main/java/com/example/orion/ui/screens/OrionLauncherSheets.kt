package com.example.orion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OpenAiVaultBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val configuredProviders by viewModel.configuredProviders.collectAsStateWithLifecycle()
    val bridgeSession by viewModel.bridgeSessionState.collectAsStateWithLifecycle()

    var selectedModel by remember(prefs.reasoningModelId) {
        mutableStateOf(
            prefs.reasoningModelId.takeIf { id ->
                viewModel.openAiModels.any { it.id == id }
            } ?: "gpt-4o"
        )
    }
    var apiKeyDraft by remember { mutableStateOf("") }
    var enableStreaming by remember(prefs.enableStreamingResponses) {
        mutableStateOf(prefs.enableStreamingResponses)
    }
    var captureMode by remember(prefs.observationCaptureMode) {
        mutableStateOf(ObservationCaptureMode.fromCode(prefs.observationCaptureMode))
    }
    var retentionPolicy by remember(prefs.screenshotRetentionPolicy) {
        mutableStateOf(ScreenshotRetentionPolicy.fromCode(prefs.screenshotRetentionPolicy))
    }

    val hasKey = configuredProviders.contains("OPENAI") || viewModel.hasOpenAiApiKey()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OrionSecondaryBackground,
        contentColor = OrionTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = OrionPrimaryCyan
                )
                Text(
                    text = "OpenAI Vault & Vision Policies",
                    style = MaterialTheme.typography.titleLarge,
                    color = OrionTextPrimary
                )
            }

            // Server-Side Conversation History Transparency Badge
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionStatusVerified.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDone,
                        contentDescription = null,
                        tint = OrionStatusVerified,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "OpenAI Responses API • Server-Side History Only",
                            style = MaterialTheme.typography.labelLarge,
                            color = OrionStatusVerified
                        )
                        Text(
                            text = "Active Pointer: ${bridgeSession.lastProviderResponseId.ifBlank { "None yet" }} • Zero local chat transcripts stored.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                }
            }

            // Encrypted API Key Field
            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = { apiKeyDraft = it },
                label = {
                    Text(
                        if (hasKey) "OpenAI API Key (Encrypted in Keystore • Enter to replace)"
                        else "OpenAI API Key (sk-...)"
                    )
                },
                placeholder = { Text("sk-proj-...") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OrionPrimaryCyan,
                    unfocusedBorderColor = OrionGlassBorder,
                    focusedTextColor = OrionTextPrimary,
                    unfocusedTextColor = OrionTextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("openai_api_key_input")
            )

            // Model Selector
            Text(
                text = "OpenAI Vision & Reasoning Model",
                style = MaterialTheme.typography.titleSmall,
                color = OrionTextPrimary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                viewModel.openAiModels.forEach { preset ->
                    FilterChip(
                        selected = selectedModel == preset.id,
                        onClick = { selectedModel = preset.id },
                        label = { Text(preset.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        ),
                        modifier = Modifier.testTag("model_chip_${preset.id}")
                    )
                }
            }

            // Streaming Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stream OpenAI Responses (SSE)",
                        style = MaterialTheme.typography.titleSmall,
                        color = OrionTextPrimary
                    )
                    Text(
                        text = "Receive live deltas while OpenAI inspects Google Colab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
                Switch(
                    checked = enableStreaming,
                    onCheckedChange = { enableStreaming = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = OrionPrimaryCyan),
                    modifier = Modifier.testTag("streaming_toggle_switch")
                )
            }

            HorizontalDivider(color = OrionGlassBorder)

            // Observation Mode
            Text(
                text = "Screen Observation Cadence",
                style = MaterialTheme.typography.titleSmall,
                color = OrionTextPrimary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ObservationCaptureMode.entries.forEach { mode ->
                    FilterChip(
                        selected = captureMode == mode,
                        onClick = { captureMode = mode },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            // Temporary Screenshot Retention
            Text(
                text = "Temporary Screenshot Retention",
                style = MaterialTheme.typography.titleSmall,
                color = OrionTextPrimary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScreenshotRetentionPolicy.entries.forEach { policy ->
                    FilterChip(
                        selected = retentionPolicy == policy,
                        onClick = { retentionPolicy = policy },
                        label = { Text(policy.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            // Primary Save Action
            Button(
                onClick = {
                    viewModel.saveOpenAiBridgeSettings(
                        modelId = selectedModel,
                        apiKeyInput = apiKeyDraft,
                        enableStreaming = enableStreaming,
                        observationMode = captureMode,
                        retentionPolicy = retentionPolicy,
                        colabUrl = prefs.colabNotebookUrl
                    )
                    apiKeyDraft = ""
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrionElectricBlue,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_openai_vault_button")
            ) {
                Text("Save Encrypted Settings")
            }

            // Thread & Key Cleanup Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.startNewOpenAiServerThread() },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("New Thread")
                }

                if (hasKey) {
                    OutlinedButton(
                        onClick = { viewModel.clearOpenAiApiKey() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, OrionStatusError.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OrionStatusError),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_openai_key_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Clear Key")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OperationalAuditBottomSheet(
    viewModel: OrionAgentViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.activityFilter.collectAsStateWithLifecycle()

    val filteredLogs = remember(auditLogs, selectedFilter) {
        when (selectedFilter) {
            "VERIFIED" -> auditLogs.filter { it.eventType.contains("VERIF") || it.eventType.contains("OBSERVATION") }
            "APPROVAL" -> auditLogs.filter { it.eventType.contains("APPROVAL") }
            "UNSUPPORTED" -> auditLogs.filter { it.eventType.contains("UNSUPPORTED") }
            "FAILED" -> auditLogs.filter { it.eventType.contains("FAIL") || it.eventType.contains("ERROR") || it.eventType.contains("STOP") }
            else -> auditLogs
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OrionSecondaryBackground,
        contentColor = OrionTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Operational Execution Audit",
                style = MaterialTheme.typography.titleLarge,
                color = OrionTextPrimary
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrionStatusVerified.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = OrionStatusVerified,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Zero Local Chat History — this ledger stores only verified UI step outcomes & safety events.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL", "VERIFIED", "APPROVAL", "UNSUPPORTED", "FAILED").forEach { chip ->
                    FilterChip(
                        selected = selectedFilter == chip,
                        onClick = { viewModel.setActivityFilter(chip) },
                        label = { Text(chip) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OrionElectricBlue.copy(alpha = 0.25f),
                            selectedLabelColor = OrionPrimaryCyan
                        )
                    )
                }
            }

            if (filteredLogs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = OrionElevatedSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No operational events matching $selectedFilter yet. Launch the floating bridge over Google Colab to record live verified steps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OrionTextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredLogs.take(40), key = { it.id }) { entry ->
                        val badgeColor = when {
                            entry.eventType.contains("UNSUPPORTED") -> OrionStatusError
                            entry.eventType.contains("FAIL") || entry.eventType.contains("ERROR") -> OrionStatusError
                            entry.eventType.contains("APPROVAL") -> OrionStatusWarning
                            else -> OrionStatusVerified
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = OrionElevatedSurface,
                            border = BorderStroke(1.dp, OrionGlassBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = entry.eventType,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = badgeColor
                                    )
                                    Text(
                                        text = timeFmt.format(Date(entry.timestamp)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OrionTextSecondary
                                    )
                                }
                                Text(
                                    text = entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OrionTextPrimary
                                )
                                if (entry.evidencePayload.isNotBlank()) {
                                    Text(
                                        text = entry.evidencePayload,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OrionTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
