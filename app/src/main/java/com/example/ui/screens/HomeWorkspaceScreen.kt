package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.ChatMessageEntity
import com.example.overlay.OrionOverlayService
import com.example.ui.OrionSection
import com.example.ui.OrionViewModel
import com.example.ui.components.MobileOsControlDeck
import com.example.ui.components.OrionCapabilityChip
import com.example.ui.components.OrionEnergyOrb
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
import com.example.voice.VoiceEngineMode

@Composable
fun HomeWorkspaceScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val attachedImageUri by viewModel.attachedImageUri.collectAsStateWithLifecycle()
    val isStreaming by viewModel.isStreamingChat.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingPreviewText.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val telemetry by viewModel.runtimeTelemetry.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.attachImageAndRunOcr(uri)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleVoiceListening()
        }
    }

    val contextualSuggestions = listOf(
        "Explain how Flash vs Pro execution profiles operate",
        "Search Android developer docs for MediaProjection OCR",
        "Set a 2 minute focus timer via Artemis runtime",
        "Inspect current screen OCR and stage summary in clipboard"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. TOP WORKSPACE HEADER (Brand, Active Model Lock, Connection Status, Overlay & Settings)
        OrionGlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp),
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = OrionPrimaryCyan.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Orion Symbol",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "ORION",
                                style = MaterialTheme.typography.titleLarge,
                                color = OrionTextPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OrionStatusBadge(
                                text = "${prefs.selectedProfile} PROFILE",
                                color = if (prefs.selectedProfile == "PRO") OrionSecondaryViolet else OrionPrimaryCyan
                            )
                        }
                        Text(
                            text = "${activeModel.provider.displayName} • ${activeModel.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .testTag("header_model_indicator")
                                .clickable { viewModel.navigateToSection(OrionSection.MODELS) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Floating Orion Assistant Quick Launch Button
                    IconButton(
                        onClick = {
                            if (overlayState.isRunning) {
                                OrionOverlayService.stopOverlay(context)
                            } else if (OrionOverlayService.canDrawOverlays(context)) {
                                OrionOverlayService.startOverlay(context)
                            } else {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                runCatching { context.startActivity(intent) }
                            }
                        },
                        modifier = Modifier.testTag("toggle_floating_overlay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.BubbleChart,
                            contentDescription = stringResource(R.string.launch_floating_orb),
                            tint = if (overlayState.isRunning) OrionStatusVerified else OrionPrimaryCyan
                        )
                    }

                    IconButton(
                        onClick = { viewModel.navigateToSection(OrionSection.SETTINGS) },
                        modifier = Modifier.testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings and Permissions",
                            tint = OrionTextSecondary
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 2. MAIN WORKSPACE CONTENT (Scrollable LazyColumn)
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 840.dp)
                .testTag("home_workspace_list"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            // Firebase / Gateway Notice Banner
            item {
                OrionGlassPanel(
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = "Gateway Mode Indicator",
                            tint = OrionStatusWarning,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.firebase_disabled_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                }
            }

            // Centerpiece 3D-Style Animated Orion Energy Orb & Active Telemetry
            item {
                OrionGlassPanel(
                    isHighlighted = orbState != com.example.ui.components.OrionOrbState.IDLE,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        OrionEnergyOrb(
                            state = orbState,
                            size = 142.dp,
                            onClick = {
                                val hasMicPerm = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMicPerm) {
                                    viewModel.toggleVoiceListening()
                                } else {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        OrionStatusBadge(
                            text = "${orbState.label} • ${activeModel.modelId}",
                            color = OrionPrimaryCyan
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = if (voiceState.mode == VoiceEngineMode.LISTENING && voiceState.partialTranscript.isNotBlank()) {
                                "“${voiceState.partialTranscript}”"
                            } else {
                                "Orion Neural Environment Active. Tap the orb for voice interaction or dispatch a task below."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextSecondary
                        )

                        // Active Agent Task Telemetry Strip
                        if (telemetry.status != "IDLE") {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = OrionSecondaryBackground,
                                border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.navigateToSection(OrionSection.AGENT) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "ACTIVE AGENT TASK [${telemetry.profile} • ${telemetry.status}]",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OrionPrimaryCyan
                                        )
                                        Text(
                                            text = "${telemetry.currentComponent} (Step ${telemetry.currentStepOrder}/${telemetry.totalSteps})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OrionTextPrimary
                                        )
                                    }
                                    OrionCapabilityChip(
                                        label = "Inspect Trace",
                                        accentColor = OrionSecondaryViolet
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Connected AI Mobile Operator Control Deck (Gemini, Claude, ChatGPT + 20 Mobile OS Actions)
            item {
                MobileOsControlDeck(
                    activeModelId = activeModel.modelId,
                    activeModelDisplayName = activeModel.displayName,
                    autonomousModeEnabled = prefs.autonomousMobileOperatorMode,
                    onSelectModel = { viewModel.selectActiveModel(it) },
                    onToggleAutonomousMode = { viewModel.updateAutonomousOperatorMode(it) },
                    onExecuteMobileCommand = { command ->
                        viewModel.sendChatMessage(command)
                    },
                    onLaunchOfficialProviderWithOverlay = { providerId ->
                        viewModel.launchOfficialProviderAppWithOverlay(providerId)
                    },
                    onRunClipboardAiCommand = {
                        viewModel.executeClipboardAiCommand()
                    }
                )
            }

            // Contextual AI Suggestions & Recent Conversations Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CONTEXTUAL SUGGESTIONS",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrionPrimaryCyan
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .testTag("new_conversation_button")
                                .clickable { viewModel.startNewConversation() }
                                .padding(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "New Session",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "New Session",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionPrimaryCyan
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        contextualSuggestions.forEachIndexed { idx, suggestion ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = OrionSecondaryBackground.copy(alpha = 0.9f),
                                border = BorderStroke(1.dp, OrionGlassBorder),
                                modifier = Modifier
                                    .testTag("suggestion_chip_$idx")
                                    .clickable { viewModel.sendChatMessage(suggestion) }
                            ) {
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OrionTextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    if (conversations.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            conversations.take(6).forEach { conv ->
                                val isSelected = conv.id == (activeConversationId ?: conversations.firstOrNull()?.id)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) OrionPrimaryCyan.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.03f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) OrionPrimaryCyan else OrionGlassBorder
                                    ),
                                    modifier = Modifier.clickable { viewModel.selectConversation(conv.id) }
                                ) {
                                    Text(
                                        text = "${conv.title.take(24)} (${conv.providerId})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) OrionPrimaryCyan else OrionTextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Conversation Messages
            items(messages, key = { it.id }) { message ->
                ChatMessageCard(
                    message = message,
                    onSpeak = { viewModel.speakMessageContent(message.content) },
                    onPromoteToAgentTask = { viewModel.promotePromptToAgentTask(message.content) }
                )
            }

            // Live Streaming Response Bubble
            if (isStreaming) {
                item {
                    OrionGlassPanel(
                        isHighlighted = true,
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OrionStatusBadge(
                                text = "STREAMING • ${activeModel.displayName}",
                                color = OrionPrimaryCyan
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = streamingText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = OrionTextPrimary
                        )
                    }
                }
            }
        }

        // 3. BOTTOM PREMIUM TRANSLUCENT MESSAGE COMPOSER
        OrionGlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp),
            isHighlighted = composerText.isNotBlank(),
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        ) {
            AnimatedVisibility(visible = attachedImageUri != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OrionStatusBadge(
                        text = "Screenshot Attached & OCR Ready",
                        color = OrionStatusVerified
                    )
                    IconButton(
                        onClick = { viewModel.clearAttachedImage() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove attachment",
                            tint = OrionTextSecondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Attachment Button (Zero-permission Android Photo Picker)
                IconButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.testTag("attach_image_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AttachFile,
                        contentDescription = stringResource(R.string.attach_screen),
                        tint = OrionPrimaryCyan
                    )
                }

                // Voice Input Button
                IconButton(
                    onClick = {
                        val hasMicPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMicPerm) {
                            viewModel.toggleVoiceListening()
                        } else {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.testTag("voice_input_button")
                ) {
                    Icon(
                        imageVector = if (voiceState.mode == VoiceEngineMode.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = stringResource(R.string.voice_input),
                        tint = if (voiceState.mode == VoiceEngineMode.LISTENING) OrionStatusError else OrionSecondaryViolet
                    )
                }

                OutlinedTextField(
                    value = composerText,
                    onValueChange = { viewModel.updateComposerText(it) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("composer_input_field"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.composer_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = OrionTextSecondary
                        )
                    },
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OrionPrimaryCyan,
                        unfocusedBorderColor = OrionGlassBorder,
                        focusedTextColor = OrionTextPrimary,
                        unfocusedTextColor = OrionTextPrimary,
                        cursorColor = OrionPrimaryCyan
                    ),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Send Message Button
                IconButton(
                    onClick = { viewModel.sendChatMessage() },
                    enabled = composerText.isNotBlank() && !isStreaming,
                    modifier = Modifier
                        .testTag("send_message_button")
                        .background(
                            color = if (composerText.isNotBlank()) OrionPrimaryCyan else OrionSecondaryBackground,
                            shape = CircleShape
                        )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.send_message),
                        tint = if (composerText.isNotBlank()) Color(0xFF031421) else OrionTextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Composer Footer: Model Indicator + Dispatch directly to Agent Runtime button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { viewModel.navigateToSection(OrionSection.MODELS) }
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = "Active Model",
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Locked Model: ${activeModel.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionTextSecondary
                    )
                }

                if (composerText.isNotBlank()) {
                    Button(
                        onClick = {
                            val goal = composerText
                            viewModel.updateComposerText("")
                            viewModel.promotePromptToAgentTask(goal)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionSecondaryViolet.copy(alpha = 0.24f),
                            contentColor = OrionTextPrimary
                        ),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("run_as_agent_task_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Execute in Agent (${prefs.selectedProfile})",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageCard(
    message: ChatMessageEntity,
    onSpeak: () -> Unit,
    onPromoteToAgentTask: () -> Unit
) {
    val isUser = message.role == "USER"
    OrionGlassPanel(
        isHighlighted = !isUser,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrionStatusBadge(
                text = if (isUser) "OPERATOR" else "ORION • ${message.modelId}",
                color = if (isUser) OrionSecondaryViolet else OrionPrimaryCyan
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (message.latencyMs > 0L) {
                    Text(
                        text = "${message.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionTextSecondary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                IconButton(
                    onClick = onSpeak,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Speak message via TTS",
                        tint = OrionPrimaryCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (!message.ocrSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            OrionCapabilityChip(
                label = "Included Screen OCR Context (${message.ocrSummary.length} chars)",
                accentColor = OrionStatusVerified
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = message.content,
            style = MaterialTheme.typography.bodyLarge,
            color = OrionTextPrimary
        )

        if (isUser) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OrionPrimaryCyan.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.35f)),
                    modifier = Modifier.clickable(onClick = onPromoteToAgentTask)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Run as Artemis Task",
                            tint = OrionPrimaryCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Dispatch to Artemis Agent",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionPrimaryCyan
                        )
                    }
                }
            }
        }
    }
}
