package com.example.orion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.AiConnectorTarget
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionAssistantBadge
import com.example.ui.components.OrionEmblemIcon
import com.example.ui.components.OrionGlassPanel
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusVerified

@Composable
fun OrionModelsScreen(
    viewModel: OrionAgentViewModel,
    onBack: () -> Unit,
    onOpenConnectorSheet: (AiConnectorTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    var showAdvancedConfig by remember { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("models_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.onBackground
                    )
                }
                Text(
                    text = "AI Connectors",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.onBackground
                )
            }

            // 1. Official AI Connectors (via MCP)
            Text(
                text = "Official AI Assistants (via MCP)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurfaceVariant
            )

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
            ) {
                AiConnectorTarget.entries.forEachIndexed { idx, target ->
                    val providerKey = when (target) {
                        AiConnectorTarget.CHATGPT -> "OPENAI"
                        AiConnectorTarget.CLAUDE -> "ANTHROPIC"
                        AiConnectorTarget.GEMINI -> "GEMINI"
                    }
                    val isMcpConnected = mcpState.oauthActiveClients.any {
                        it.clientName.contains(target.displayName, ignoreCase = true)
                    } || mcpState.connectedClients.any {
                        it.clientName.contains(target.displayName, ignoreCase = true) ||
                            it.clientName.contains(providerKey, ignoreCase = true)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenConnectorSheet(target) }
                            .padding(vertical = 12.dp, horizontal = 4.dp)
                            .testTag("models_row_${target.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrionAssistantBadge(name = target.displayName, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface
                            )
                            Text(
                                text = when {
                                    isMcpConnected -> "Connected via MCP"
                                    mcpState.isRunning -> "MCP Server Ready • Tap Setup"
                                    else -> "Not Connected • Tap Setup"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    isMcpConnected -> OrionStatusVerified
                                    mcpState.isRunning -> OrionPrimaryCyan
                                    else -> colors.onSurfaceVariant
                                }
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = "Configure ${target.displayName}",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (idx < AiConnectorTarget.entries.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.outline.copy(alpha = 0.25f))
                        )
                    }
                }
            }

            // 2. Advanced Options
            Text(
                text = "Advanced Options",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurfaceVariant
            )

            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showAdvancedConfig = !showAdvancedConfig }
                        .padding(vertical = 12.dp, horizontal = 4.dp)
                        .testTag("models_custom_endpoint_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(OrionSecondaryViolet.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = null,
                            tint = OrionSecondaryViolet,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Custom Endpoint",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Text(
                            text = "Add your own model (OpenAI-compatible)",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.AddCircleOutline,
                        contentDescription = "Add custom model",
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.outline.copy(alpha = 0.25f))
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showAdvancedConfig = !showAdvancedConfig }
                        .padding(vertical = 12.dp, horizontal = 4.dp)
                        .testTag("models_local_models_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(OrionPrimaryCyan.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Local Models (SPIKE / Ollama)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface
                        )
                        Text(
                            text = prefs.spikeModelId.ifBlank { "Run on your device or Colab" },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                        contentDescription = "Open local model configuration",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Expandable Full Provider & SPIKE Configurator (reuses existing backend-wired screen)
            AnimatedVisibility(visible = showAdvancedConfig) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(620.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.surface.copy(alpha = 0.6f))
                ) {
                    OrionProvidersAndSpikeScreen(viewModel = viewModel)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 3. Powered by MCP Banner Card
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = mcpState.isRunning,
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OrionEmblemIcon(size = 44.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Orion Bridge",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.onSurface
                        )
                        Text(
                            text = "Zero-chat MCP Bridge • Keys sealed in Android Keystore",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
