package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AiModelDescriptor
import com.example.model.AiProviderType
import com.example.ui.OrionSection
import com.example.ui.OrionViewModel
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

/**
 * Ultra-Clean 2-Column Model Selector Grid inspired directly by Reference 1 ("Select Model & Tool").
 */
@Composable
fun ModelsCatalogScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val catalog by viewModel.modelCatalog.collectAsStateWithLifecycle()
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()
    val testBanner by viewModel.connectionTestBanner.collectAsStateWithLifecycle()

    var showCustomEndpointForm by remember { mutableStateOf(false) }
    var customModelId by remember { mutableStateOf("custom-local-llm") }
    var customDisplayName by remember { mutableStateOf("Local Ollama / vLLM") }
    var customBaseUrl by remember { mutableStateOf("http://127.0.0.1:11434/v1/chat/completions") }

    val modelRows = remember(catalog) { catalog.chunked(2) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        OrionAmbientGlowBlue.copy(alpha = 0.28f),
                        Color.Transparent
                    ),
                    center = Offset(540f, 120f),
                    radius = 820f
                )
            )
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Minimalist Top Header (< Back | Select Model | + Custom)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(OrionSecondaryBackground)
                            .border(1.dp, OrionGlassBorder, CircleShape)
                            .clickable { viewModel.navigateToSection(OrionSection.HOME) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = OrionTextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Text(
                        text = "Select Model",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp
                        ),
                        color = OrionTextPrimary
                    )

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (showCustomEndpointForm) OrionElectricBlue else OrionSecondaryBackground)
                            .border(1.dp, OrionGlassBorder, CircleShape)
                            .clickable { showCustomEndpointForm = !showCustomEndpointForm }
                            .testTag("toggle_custom_endpoint_form_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Custom Endpoint",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Collapsible Clean Custom Endpoint Form
            item {
                AnimatedVisibility(visible = showCustomEndpointForm) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = OrionSecondaryBackground,
                        border = BorderStroke(1.dp, OrionElectricBlue.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Connect Custom Endpoint (Ollama / vLLM / REST)",
                                style = MaterialTheme.typography.labelLarge,
                                color = OrionPrimaryCyan
                            )
                            OutlinedTextField(
                                value = customDisplayName,
                                onValueChange = { customDisplayName = it },
                                label = { Text("Display Name") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionElectricBlue,
                                    unfocusedBorderColor = OrionGlassBorder
                                )
                            )
                            OutlinedTextField(
                                value = customModelId,
                                onValueChange = { customModelId = it },
                                label = { Text("Model ID") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_model_id_input"),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionElectricBlue,
                                    unfocusedBorderColor = OrionGlassBorder
                                )
                            )
                            OutlinedTextField(
                                value = customBaseUrl,
                                onValueChange = { customBaseUrl = it },
                                label = { Text("Endpoint URL") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_endpoint_url_input"),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrionElectricBlue,
                                    unfocusedBorderColor = OrionGlassBorder
                                )
                            )
                            Button(
                                onClick = {
                                    viewModel.saveCustomModelEndpoint(
                                        modelId = customModelId,
                                        providerId = AiProviderType.OLLAMA.providerId,
                                        displayName = customDisplayName,
                                        baseUrl = customBaseUrl,
                                        supportsStreaming = true,
                                        supportsVision = false,
                                        supportsTools = true,
                                        supportsStructuredOutput = true,
                                        isLocalInference = true
                                    )
                                    showCustomEndpointForm = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OrionElectricBlue,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("save_custom_endpoint_button")
                            ) {
                                Text("Save & Activate")
                            }
                        }
                    }
                }
            }

            // Optional compact connection test result pill
            if (testBanner != null) {
                item {
                    val result = testBanner!!
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OrionSecondaryBackground,
                        border = BorderStroke(
                            1.dp,
                            if (result.success) OrionStatusVerified else OrionStatusWarning
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .clickable { viewModel.dismissConnectionBanner() }
                    ) {
                        Text(
                            text = "${result.diagnosticMessage} (${result.latencyMs}ms) • Tap to dismiss",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Clean 2-Column Model Cards Grid (Matching Reference 1 Right)
            items(modelRows) { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { descriptor ->
                        MinimalModelGridCard(
                            descriptor = descriptor,
                            isSelected = descriptor.modelId == activeModel.modelId,
                            onSelect = { viewModel.selectActiveModel(descriptor.modelId) },
                            onDeleteCustom = if (descriptor.isCustomConfigured) {
                                { viewModel.deleteCustomEndpoint(descriptor.modelId) }
                            } else null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun providerIconAndAccent(provider: AiProviderType): Pair<ImageVector, Color> = when (provider) {
    AiProviderType.GEMINI -> Icons.Default.AutoAwesome to OrionPrimaryCyan
    AiProviderType.OPENAI -> Icons.Default.Hub to OrionStatusVerified
    AiProviderType.ANTHROPIC -> Icons.Default.Psychology to Color(0xFFFF9F68)
    AiProviderType.DEEPSEEK -> Icons.Default.Bolt to Color(0xFF6B9EFF)
    AiProviderType.OLLAMA, AiProviderType.VLLM -> Icons.Default.Terminal to OrionStatusWarning
    AiProviderType.QWEN, AiProviderType.LLAMA, AiProviderType.MISTRAL -> Icons.Default.Code to Color(0xFFA78BFA)
    else -> Icons.Default.Memory to OrionTextSecondary
}

@Composable
private fun MinimalModelGridCard(
    descriptor: AiModelDescriptor,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDeleteCustom: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val (icon, accent) = providerIconAndAccent(descriptor.provider)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isSelected) OrionElevatedSurface else OrionSecondaryBackground,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) OrionElectricBlue else OrionGlassBorder
        ),
        modifier = modifier
            .height(144.dp)
            .testTag("select_model_${descriptor.modelId}")
            .clickable(onClick = onSelect)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = descriptor.displayName,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Active Model",
                        tint = OrionElectricBlue,
                        modifier = Modifier.size(20.dp)
                    )
                } else if (onDeleteCustom != null) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete Endpoint",
                        tint = OrionStatusError,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onDeleteCustom)
                    )
                }
            }

            Column {
                Text(
                    text = descriptor.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    ),
                    color = OrionTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = descriptor.description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp
                    ),
                    color = OrionTextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
