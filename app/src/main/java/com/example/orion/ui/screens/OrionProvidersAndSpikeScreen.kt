package com.example.orion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.ui.OrionAgentViewModel

@Composable
fun OrionProvidersAndSpikeScreen(
    viewModel: OrionAgentViewModel
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val configuredProviders by viewModel.configuredProviders.collectAsStateWithLifecycle()
    val spikeHealth by viewModel.spikeHealthResult.collectAsStateWithLifecycle()
    val isCheckingSpike by viewModel.isCheckingSpikeHealth.collectAsStateWithLifecycle()
    val providerHealth by viewModel.providerHealthStatus.collectAsStateWithLifecycle()
    val isCheckingProvider by viewModel.isCheckingProviderHealth.collectAsStateWithLifecycle()

    var spikeEndpoint by remember(prefs.spikeEndpointUrl) { mutableStateOf(prefs.spikeEndpointUrl) }
    var spikeModel by remember(prefs.spikeModelId) { mutableStateOf(prefs.spikeModelId) }
    var spikeContext by remember(prefs.spikeContextTokenLimit) { mutableStateOf(prefs.spikeContextTokenLimit.toString()) }
    var spikeTokenInput by remember { mutableStateOf("") }

    var selectedProvider by remember(prefs.reasoningProviderId) {
        mutableStateOf(BridgeProviderType.fromId(prefs.reasoningProviderId))
    }
    var providerModel by remember(selectedProvider, prefs.reasoningModelId) {
        mutableStateOf(
            if (selectedProvider.id == prefs.reasoningProviderId) prefs.reasoningModelId
            else selectedProvider.defaultModel
        )
    }
    var providerEndpoint by remember(selectedProvider, prefs.reasoningEndpointUrl) {
        mutableStateOf(
            if (selectedProvider.id == prefs.reasoningProviderId) prefs.reasoningEndpointUrl
            else selectedProvider.defaultEndpoint
        )
    }
    var providerApiKey by remember(selectedProvider) { mutableStateOf("") }
    var enableStreaming by remember(prefs.enableStreamingResponses) { mutableStateOf(prefs.enableStreamingResponses) }

    LaunchedEffect(selectedProvider) {
        if (selectedProvider.id != prefs.reasoningProviderId) {
            providerModel = if (selectedProvider == BridgeProviderType.SPIKE) prefs.spikeModelId else selectedProvider.defaultModel
            providerEndpoint = if (selectedProvider == BridgeProviderType.SPIKE) prefs.spikeEndpointUrl else selectedProvider.defaultEndpoint
        }
    }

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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AI Brains & SPIKE LLM",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onBackground
                    )
                    Text(
                        text = "Active Brain: ${BridgeProviderType.fromId(prefs.reasoningProviderId).displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.primaryContainer,
                    border = BorderStroke(1.dp, colors.outline)
                ) {
                    Text(
                        text = prefs.reasoningModelId.take(18),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Dedicated SPIKE Personal LLM Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spike_integration_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = "SPIKE Personal LLM",
                            tint = colors.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SPIKE — Personal Reasoning Brain",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Text(
                                text = "SPIKE reasons & plans • ORION executes via MCP • Original weights lock: ${if (prefs.preserveOriginalWeightsLock) "ON" else "OFF"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = spikeEndpoint,
                        onValueChange = { spikeEndpoint = it },
                        label = { Text("SPIKE Inference Endpoint URL") },
                        placeholder = { Text("http://127.0.0.1:8000/v1/chat/completions") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("spike_endpoint_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = spikeModel,
                            onValueChange = { spikeModel = it },
                            label = { Text("SPIKE Model ID") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("spike_model_input")
                        )
                        OutlinedTextField(
                            value = spikeContext,
                            onValueChange = { spikeContext = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Context Tokens") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("spike_context_input")
                        )
                    }

                    OutlinedTextField(
                        value = spikeTokenInput,
                        onValueChange = { spikeTokenInput = it },
                        label = { Text("Optional SPIKE Auth Token (Keystore Encrypted)") },
                        placeholder = { Text("Leave blank for local unauthenticated server") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.saveSpikeInferenceConfig(
                                    endpointUrl = spikeEndpoint,
                                    modelId = spikeModel,
                                    contextTokenLimitInput = spikeContext,
                                    apiKeyInput = spikeTokenInput
                                )
                                spikeTokenInput = ""
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_spike_config_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save SPIKE")
                        }
                        OutlinedButton(
                            onClick = { viewModel.checkSpikeHealth() },
                            enabled = !isCheckingSpike,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("check_spike_health_button")
                        ) {
                            if (isCheckingSpike) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Health Check")
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.activateSpikeAsPrimaryProvider() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activate_spike_brain_button")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Set SPIKE as Active Automation Brain")
                    }

                    spikeHealth?.let { status ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (status.reachable) colors.tertiary.copy(alpha = 0.14f) else colors.error.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (status.reachable) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = if (status.reachable) colors.tertiary else colors.error
                                )
                                Text(
                                    text = status.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Unified Multi-Model AI Provider Configuration Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("multi_model_providers_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Multi-Model AI Provider Switcher",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = "Switch seamlessly across SPIKE, OpenAI, Google Gemini, Anthropic Claude, Ollama, or Custom OpenAI-compatible gateways. Keys are encrypted in Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        viewModel.providerTypes.forEach { provider ->
                            val isSelected = selectedProvider == provider
                            val hasKey = provider.id in configuredProviders || provider.isLocalModel
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedProvider = provider },
                                label = { Text("${provider.id}${if (hasKey) " •" else ""}") },
                                modifier = Modifier.testTag("provider_chip_${provider.id.lowercase()}")
                            )
                        }
                    }

                    // Capability tags for selected provider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CapabilityPill(if (selectedProvider.isLocalModel) "Local / Private" else "Cloud API")
                        if (selectedProvider.supportsVision) CapabilityPill("Vision")
                        if (selectedProvider.supportsStreaming) CapabilityPill("Streaming")
                        CapabilityPill("Structured Tools")
                    }

                    OutlinedTextField(
                        value = providerModel,
                        onValueChange = { providerModel = it },
                        label = { Text("${selectedProvider.displayName} Model ID") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_model_input")
                    )

                    OutlinedTextField(
                        value = providerEndpoint,
                        onValueChange = { providerEndpoint = it },
                        label = { Text("Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_endpoint_input")
                    )

                    OutlinedTextField(
                        value = providerApiKey,
                        onValueChange = { providerApiKey = it },
                        label = {
                            val stored = selectedProvider.id in configuredProviders
                            Text(if (stored) "API Key (Encrypted in Keystore — enter to replace)" else "API Key (Encrypted in Keystore)")
                        },
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_apikey_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stream Reasoning Tokens",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Show live incremental deltas when supported by provider",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = enableStreaming,
                            onCheckedChange = { enableStreaming = it }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.saveProviderConfig(
                                    providerId = selectedProvider.id,
                                    modelId = providerModel,
                                    endpointUrl = providerEndpoint,
                                    apiKeyInput = providerApiKey,
                                    ownershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
                                    enableStreaming = enableStreaming
                                )
                                providerApiKey = ""
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_provider_config_button")
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save & Activate")
                        }
                        OutlinedButton(
                            onClick = { viewModel.checkSelectedProviderHealth() },
                            enabled = !isCheckingProvider,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("check_provider_health_button")
                        ) {
                            if (isCheckingProvider) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Test Health")
                        }
                    }

                    if (selectedProvider.id in configuredProviders) {
                        OutlinedButton(
                            onClick = { viewModel.clearProviderApiKey(selectedProvider.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Remove Stored Key for ${selectedProvider.id}")
                        }
                    }

                    providerHealth?.let { status ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (status.healthy) colors.tertiary.copy(alpha = 0.14f) else colors.error.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = status.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CapabilityPill(label: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
