package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AiModelDescriptor
import com.example.model.AiProviderType
import com.example.ui.OrionViewModel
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsCatalogScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val catalog by viewModel.modelCatalog.collectAsStateWithLifecycle()
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()
    val testBanner by viewModel.connectionTestBanner.collectAsStateWithLifecycle()

    var selectedProviderFilter by remember { mutableStateOf("ALL") }
    var showCustomEndpointForm by remember { mutableStateOf(false) }

    // Custom Endpoint Builder State
    var customModelId by remember { mutableStateOf("custom-llama3-local") }
    var customDisplayName by remember { mutableStateOf("Local Ollama / vLLM Endpoint") }
    var customProviderId by remember { mutableStateOf(AiProviderType.OLLAMA.providerId) }
    var customBaseUrl by remember { mutableStateOf("http://127.0.0.1:11434/v1/chat/completions") }
    var customSupportsStreaming by remember { mutableStateOf(true) }
    var customSupportsVision by remember { mutableStateOf(false) }
    var customSupportsTools by remember { mutableStateOf(true) }
    var customSupportsStructured by remember { mutableStateOf(true) }
    var customIsLocal by remember { mutableStateOf(true) }

    val filteredModels = remember(catalog, selectedProviderFilter) {
        if (selectedProviderFilter == "ALL") {
            catalog
        } else {
            catalog.filter { it.provider.providerId == selectedProviderFilter }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 1. ACTIVE MODEL LOCK BANNER
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = true,
                cornerRadius = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Manual Selection Locked",
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "ACTIVE LOCKED MODEL: ${activeModel.displayName}",
                                style = MaterialTheme.typography.titleMedium,
                                color = OrionTextPrimary
                            )
                            Text(
                                text = "Provider: ${activeModel.provider.displayName} • ID: ${activeModel.modelId}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OrionTextSecondary
                            )
                        }
                    }
                    OrionStatusBadge(
                        text = "MANUAL LOCK",
                        color = OrionStatusVerified
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Orion never silently switches models. Your selected model remains active across Chat, Voice, Vision, and Agent Runtime tasks until you manually select another.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
        }

        // 2. CONNECTION TEST DIAGNOSTIC BANNER
        if (testBanner != null) {
            item {
                val result = testBanner!!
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
                        OrionStatusBadge(
                            text = if (result.success) "ENDPOINT ONLINE (${result.latencyMs}ms)" else "DIAGNOSTIC (${result.latencyMs}ms)",
                            color = if (result.success) OrionStatusVerified else OrionStatusWarning
                        )
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan,
                            modifier = Modifier.clickable { viewModel.dismissConnectionBanner() }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = result.diagnosticMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OrionTextPrimary
                    )
                }
            }
        }

        // 3. CUSTOM ENDPOINT REGISTRATION BUILDER
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                cornerRadius = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CUSTOM LLM / OLLAMA / vLLM ENDPOINT BUILDER",
                            style = MaterialTheme.typography.titleMedium,
                            color = OrionPrimaryCyan
                        )
                        Text(
                            text = "Connect self-hosted local servers or secure backend gateways without embedding private keys in the APK.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    Button(
                        onClick = { showCustomEndpointForm = !showCustomEndpointForm },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionSecondaryViolet.copy(alpha = 0.25f),
                            contentColor = OrionTextPrimary
                        ),
                        modifier = Modifier.testTag("toggle_custom_endpoint_form_button")
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showCustomEndpointForm) "Hide" else "Configure")
                    }
                }

                AnimatedVisibility(visible = showCustomEndpointForm) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiProviderType.entries.forEach { provider ->
                                val selected = customProviderId == provider.providerId
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) OrionPrimaryCyan.copy(alpha = 0.2f) else OrionSecondaryBackground,
                                    border = BorderStroke(1.dp, if (selected) OrionPrimaryCyan else OrionGlassBorder),
                                    modifier = Modifier.clickable {
                                        customProviderId = provider.providerId
                                        customBaseUrl = provider.defaultEndpointHint
                                        customIsLocal = provider in setOf(
                                            AiProviderType.OLLAMA,
                                            AiProviderType.VLLM,
                                            AiProviderType.CUSTOM
                                        )
                                    }
                                ) {
                                    Text(
                                        text = provider.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) OrionPrimaryCyan else OrionTextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = customModelId,
                            onValueChange = { customModelId = it },
                            label = { Text("Model Identifier (exact ID sent in JSON payload)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_model_id_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrionPrimaryCyan,
                                unfocusedBorderColor = OrionGlassBorder
                            )
                        )

                        OutlinedTextField(
                            value = customDisplayName,
                            onValueChange = { customDisplayName = it },
                            label = { Text("Display Label") },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrionPrimaryCyan,
                                unfocusedBorderColor = OrionGlassBorder
                            )
                        )

                        OutlinedTextField(
                            value = customBaseUrl,
                            onValueChange = { customBaseUrl = it },
                            label = { Text("Endpoint URL (OpenAI / Ollama / vLLM / Proxy Route)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_endpoint_url_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrionPrimaryCyan,
                                unfocusedBorderColor = OrionGlassBorder
                            )
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            CapabilityToggle("Streaming", customSupportsStreaming) { customSupportsStreaming = it }
                            CapabilityToggle("Vision", customSupportsVision) { customSupportsVision = it }
                            CapabilityToggle("Tool Calling", customSupportsTools) { customSupportsTools = it }
                            CapabilityToggle("Structured JSON", customSupportsStructured) { customSupportsStructured = it }
                            CapabilityToggle("Local Inference", customIsLocal) { customIsLocal = it }
                        }

                        Button(
                            onClick = {
                                viewModel.saveCustomModelEndpoint(
                                    modelId = customModelId,
                                    providerId = customProviderId,
                                    displayName = customDisplayName,
                                    baseUrl = customBaseUrl,
                                    supportsStreaming = customSupportsStreaming,
                                    supportsVision = customSupportsVision,
                                    supportsTools = customSupportsTools,
                                    supportsStructuredOutput = customSupportsStructured,
                                    isLocalInference = customIsLocal
                                )
                                showCustomEndpointForm = false
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionPrimaryCyan,
                                contentColor = Color(0xFF031421)
                            ),
                            modifier = Modifier.testTag("save_custom_endpoint_button")
                        ) {
                            Text("Save & Activate Endpoint")
                        }
                    }
                }
            }
        }

        // 4. PROVIDER FILTER BAR
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterItems = listOf("ALL" to "All Providers (${catalog.size})") +
                    AiProviderType.entries.map { it.providerId to it.displayName }

                filterItems.forEach { (id, label) ->
                    val active = selectedProviderFilter == id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) OrionPrimaryCyan.copy(alpha = 0.2f) else OrionSecondaryBackground,
                        border = BorderStroke(1.dp, if (active) OrionPrimaryCyan else OrionGlassBorder),
                        modifier = Modifier.clickable { selectedProviderFilter = id }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) OrionPrimaryCyan else OrionTextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // 5. MULTI-MODEL CATALOG CARDS
        items(filteredModels, key = { it.modelId }) { descriptor ->
            ModelDescriptorCard(
                descriptor = descriptor,
                isSelected = descriptor.modelId == activeModel.modelId,
                onSelect = { viewModel.selectActiveModel(descriptor.modelId) },
                onTestConnection = { viewModel.testModelConnection(descriptor) },
                onDeleteCustom = if (descriptor.isCustomConfigured) {
                    { viewModel.deleteCustomEndpoint(descriptor.modelId) }
                } else null
            )
        }
    }
}

@Composable
private fun CapabilityToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable { onCheckedChange(!checked) }
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = OrionTextPrimary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelDescriptorCard(
    descriptor: AiModelDescriptor,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onTestConnection: () -> Unit,
    onDeleteCustom: (() -> Unit)?
) {
    OrionGlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp),
        isHighlighted = isSelected,
        cornerRadius = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = descriptor.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        color = OrionTextPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OrionStatusBadge(
                        text = descriptor.provider.displayName,
                        color = if (isSelected) OrionStatusVerified else OrionPrimaryCyan
                    )
                }
                Text(
                    text = "ID: ${descriptor.modelId} • ${descriptor.parameterSummary} • Context: ${descriptor.contextWindowTokens / 1000}K tokens",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionTextSecondary
                )
            }
            if (onDeleteCustom != null) {
                IconButton(onClick = onDeleteCustom) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Remove custom endpoint",
                        tint = OrionStatusError
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = descriptor.description,
            style = MaterialTheme.typography.bodyMedium,
            color = OrionTextSecondary
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Endpoint: ${descriptor.endpointUrl}",
            style = MaterialTheme.typography.labelSmall,
            color = OrionPrimaryCyan
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Capability Detection Badges
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OrionCapabilityChip("Text Generation", descriptor.capabilities.textGeneration)
            OrionCapabilityChip("Streaming", descriptor.capabilities.streaming)
            OrionCapabilityChip("Vision", descriptor.capabilities.vision, OrionSecondaryViolet)
            OrionCapabilityChip("Tool Calling", descriptor.capabilities.toolCalling, OrionStatusVerified)
            OrionCapabilityChip("Structured JSON", descriptor.capabilities.structuredOutput, OrionPrimaryCyan)
            OrionCapabilityChip("Local Inference", descriptor.capabilities.localInference, OrionStatusWarning)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onSelect,
                enabled = !isSelected,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSelected) OrionStatusVerified else OrionPrimaryCyan,
                    contentColor = Color(0xFF031421)
                ),
                modifier = Modifier.testTag("select_model_${descriptor.modelId}")
            ) {
                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isSelected) "Active Locked Model" else "Activate Model")
            }

            OutlinedButton(
                onClick = onTestConnection,
                border = BorderStroke(1.dp, OrionPrimaryCyan),
                modifier = Modifier.testTag("test_model_${descriptor.modelId}")
            ) {
                Icon(
                    imageVector = Icons.Default.NetworkCheck,
                    contentDescription = null,
                    tint = OrionPrimaryCyan
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Test Connection", color = OrionPrimaryCyan)
            }
        }
    }
}
