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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.ChatMessageEntity
import com.example.overlay.OrionOverlayService
import com.example.ui.OrionSection
import com.example.ui.OrionViewModel
import com.example.ui.components.MobileOsControlDeck
import com.example.ui.components.OrionEnergyOrb
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionBackground
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionTextMuted
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary
import com.example.voice.VoiceEngineMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeWorkspaceScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val messages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val attachedImageUri by viewModel.attachedImageUri.collectAsStateWithLifecycle()
    val isStreaming by viewModel.isStreamingChat.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingPreviewText.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val autoClipboardBridgeEnabled by viewModel.autoClipboardBridgeEnabled.collectAsStateWithLifecycle()
    val lastBridgeExecutionLog by viewModel.lastBridgeExecutionLog.collectAsStateWithLifecycle()
    val githubWorkspace by viewModel.githubWorkspace.collectAsStateWithLifecycle()
    val localWorkflowSteps by viewModel.localWorkflowSteps.collectAsStateWithLifecycle()
    val browserCodingUrl by viewModel.browserCodingUrl.collectAsStateWithLifecycle()

    var showCodingBridgeSheet by remember { mutableStateOf(false) }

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

    val toggleVoice = {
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

    val toggleFloatingOverlay: () -> Unit = {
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
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        OrionAmbientGlowBlue.copy(alpha = 0.34f),
                        Color.Transparent
                    ),
                    center = Offset(540f, 180f),
                    radius = 900f
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. MINIMALIST TOP HEADER (Circular Menu/Models • Clean Centered Title • Circular Overlay Toggle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CircularGlassIconButton(
                    icon = Icons.Default.GridView,
                    contentDescription = "Select AI Model",
                    onClick = { viewModel.navigateToSection(OrionSection.MODELS) },
                    modifier = Modifier.testTag("header_model_indicator")
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { viewModel.navigateToSection(OrionSection.MODELS) }
                ) {
                    Text(
                        text = if (messages.isEmpty()) "Orion" else "Active Bridge",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        ),
                        color = OrionTextPrimary
                    )
                    Text(
                        text = activeModel.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionPrimaryCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (messages.isNotEmpty()) {
                        CircularGlassIconButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "New Session",
                            onClick = { viewModel.startNewConversation() },
                            modifier = Modifier.testTag("new_conversation_button")
                        )
                    }
                    CircularGlassIconButton(
                        icon = Icons.Default.BubbleChart,
                        contentDescription = stringResource(R.string.launch_floating_orb),
                        isActive = overlayState.isRunning,
                        onClick = toggleFloatingOverlay,
                        modifier = Modifier.testTag("toggle_floating_overlay_button")
                    )
                }
            }

            // 2. MAIN MINIMALIST CONTENT AREA
            if (messages.isEmpty() && !isStreaming) {
                // SERENE REFERENCE IDLE STAGE (Orb + Editorial Greeting + Clean Bento Cards)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .testTag("home_workspace_list"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp)
                ) {
                    // Flowing Blue Orion Orb & Voice Status
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (voiceState.mode == VoiceEngineMode.LISTENING) {
                                    "Go ahead, I'm listening..."
                                } else {
                                    "Hello, Operator"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = OrionTextSecondary
                            )
                            Spacer(modifier = Modifier.height(10.dp))

                            OrionEnergyOrb(
                                state = orbState,
                                size = 196.dp,
                                onClick = toggleVoice
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = if (voiceState.mode == VoiceEngineMode.LISTENING && voiceState.partialTranscript.isNotBlank()) {
                                    voiceState.partialTranscript
                                } else {
                                    "How can I help you?"
                                },
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.5).sp
                                ),
                                color = OrionTextPrimary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // Clean Asymmetric 2-Column Bento Cards (Matching Reference 1 Left)
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(164.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Left Hero Cobalt Card: Browser & Local Coding Studio
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                Color(0xFF4C7BFF),
                                                Color(0xFF284CC9)
                                            )
                                        )
                                    )
                                    .clickable { showCodingBridgeSheet = true }
                                    .padding(16.dp)
                                    .testTag("open_coding_studio_card")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Code,
                                            contentDescription = "Code in Browser",
                                            tint = Color.White,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }

                                    Column {
                                        Text(
                                            text = "Code & Run\nWorkflows",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 20.sp
                                            ),
                                            color = Color.White
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Browser IDE & GitHub",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.80f)
                                        )
                                    }
                                }
                            }

                            // Right Column: 2 Stacked Minimal Dark Glass Cards
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MinimalQuickActionCard(
                                    title = "GitHub App",
                                    icon = Icons.Default.Terminal,
                                    onClick = { viewModel.launchOfficialProviderAppWithOverlay("GITHUB") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .testTag("quick_github_app_card")
                                )
                                MinimalQuickActionCard(
                                    title = if (overlayState.isRunning) "Bridge Active" else "Floating Bridge",
                                    icon = Icons.Default.BubbleChart,
                                    isActive = overlayState.isRunning,
                                    onClick = toggleFloatingOverlay,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .testTag("quick_floating_bridge_card")
                                )
                            }
                        }
                    }

                    // Quiet AI App Bridge Strip (ChatGPT • Gemini • Claude — Zero Local DB Chat Storage)
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Connected AI Apps",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OrionTextSecondary
                                )
                                Text(
                                    text = "Provider history only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionTextMuted
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                listOf(
                                    Triple("OPENAI", "ChatGPT", OrionStatusVerified),
                                    Triple("GEMINI", "Gemini", OrionPrimaryCyan),
                                    Triple("ANTHROPIC", "Claude", Color(0xFF9C8CFF))
                                ).forEach { (providerId, label, dotColor) ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = OrionSecondaryBackground,
                                        border = BorderStroke(1.dp, OrionGlassBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("launch_companion_$providerId")
                                            .clickable {
                                                viewModel.launchOfficialProviderAppWithOverlay(providerId)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor)
                                            )
                                            Spacer(modifier = Modifier.width(7.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = OrionTextPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // CLEAN MINIMAL CHAT & WORKFLOW FEED (Matching Reference 2 Right Screen)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .testTag("home_workspace_list"),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(messages, key = { it.id }) { message ->
                        MinimalMessageBubble(
                            message = message,
                            onSpeak = { viewModel.speakMessageContent(message.content) }
                        )
                    }

                    if (isStreaming) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = OrionSecondaryBackground,
                                border = BorderStroke(1.dp, OrionElectricBlue.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = activeModel.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OrionPrimaryCyan
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = streamingText.ifBlank { "Executing local Android workflow..." },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OrionTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. SLEEK MINIMAL BOTTOM PILL COMPOSER (Exact Reference 2 Styling: [+]  [ Message...  🎙️ ]  [➤])
            AnimatedVisibility(visible = attachedImageUri != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Screenshot attached for OCR",
                        style = MaterialTheme.typography.labelSmall,
                        color = OrionStatusVerified
                    )
                    IconButton(
                        onClick = { viewModel.clearAttachedImage() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove attachment",
                            tint = OrionTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Circular '+' Button -> Opens Clean Coding / Browser / Attachment Sheet
                CircularGlassIconButton(
                    icon = Icons.Default.Add,
                    contentDescription = "Open Coding & Workflow Tools",
                    onClick = { showCodingBridgeSheet = true },
                    modifier = Modifier.testTag("attach_image_button")
                )

                // Pill Input Capsule with Mic inside
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(OrionSecondaryBackground)
                        .border(1.dp, OrionGlassBorder, RoundedCornerShape(24.dp))
                        .padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (composerText.isEmpty()) {
                            Text(
                                text = "Message or run workflow...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = OrionTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = composerText,
                            onValueChange = { viewModel.updateComposerText(it) },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = OrionTextPrimary
                            ),
                            cursorBrush = SolidColor(OrionElectricBlue),
                            maxLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("composer_input_field")
                        )
                    }

                    IconButton(
                        onClick = toggleVoice,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("voice_input_button")
                    ) {
                        Icon(
                            imageVector = if (voiceState.mode == VoiceEngineMode.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = stringResource(R.string.voice_input),
                            tint = if (voiceState.mode == VoiceEngineMode.LISTENING) OrionStatusError else OrionTextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                // Vibrant Royal-Blue Circular Send Button (Matching Reference 2!)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (composerText.isNotBlank() && !isStreaming) OrionElectricBlue
                            else OrionElectricBlue.copy(alpha = 0.85f)
                        )
                        .clickable {
                            if (composerText.isNotBlank() && !isStreaming) {
                                viewModel.sendChatMessage()
                            } else {
                                toggleVoice()
                            }
                        }
                        .testTag("send_message_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (composerText.isNotBlank()) Icons.AutoMirrored.Filled.Send else Icons.Default.Mic,
                        contentDescription = stringResource(R.string.send_message),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    // CLEAN ON-DEMAND SHEET FOR LOCAL BROWSER CODING, GITHUB APP WRITING & OCR ATTACHMENT
    if (showCodingBridgeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCodingBridgeSheet = false },
            sheetState = sheetState,
            containerColor = OrionBackground,
            contentColor = OrionTextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Local Coding & Workflow Studio",
                        style = MaterialTheme.typography.titleMedium,
                        color = OrionTextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrionSecondaryBackground,
                        border = BorderStroke(1.dp, OrionGlassBorder),
                        modifier = Modifier.clickable {
                            showCodingBridgeSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = "Attach Screenshot",
                                tint = OrionPrimaryCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Screenshot OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionTextPrimary
                            )
                        }
                    }
                }

                MobileOsControlDeck(
                    activeModelId = activeModel.modelId,
                    activeModelDisplayName = activeModel.displayName,
                    autonomousModeEnabled = prefs.autonomousMobileOperatorMode,
                    autoClipboardBridgeEnabled = autoClipboardBridgeEnabled,
                    lastBridgeExecutionLog = lastBridgeExecutionLog,
                    githubWorkspace = githubWorkspace,
                    localWorkflowSteps = localWorkflowSteps,
                    browserCodingUrl = browserCodingUrl,
                    onSelectModel = { viewModel.selectActiveModel(it) },
                    onToggleAutonomousMode = { viewModel.updateAutonomousOperatorMode(it) },
                    onToggleAutoClipboardBridge = { viewModel.toggleAutoClipboardBridge(it) },
                    onExecuteMobileCommand = { command ->
                        viewModel.executeFreeFormBridgeDirective(command)
                    },
                    onLaunchOfficialProviderWithOverlay = { providerId ->
                        showCodingBridgeSheet = false
                        viewModel.launchOfficialProviderAppWithOverlay(providerId)
                    },
                    onRunClipboardAiCommand = {
                        viewModel.executeClipboardAiCommand()
                    },
                    onUpdateGitHubFields = { repo, branch, path, token, msg, code ->
                        viewModel.updateGitHubWorkspaceFields(repo, branch, path, token, msg, code)
                    },
                    onFetchGitHubFile = { viewModel.fetchLiveFileFromGitHub() },
                    onCommitGitHubFile = { viewModel.commitCodeDirectlyToGitHub() },
                    onOpenInGitHubAppOrWebIde = { preferWebIde ->
                        viewModel.openInGitHubAppOrWebIde(preferWebIde = preferWebIde)
                    },
                    onAiGenerateCodeIntoBuffer = { instruction ->
                        viewModel.generateCodeWithActiveAiIntoGitHubBuffer(instruction)
                    },
                    onUpdateBrowserUrl = { url ->
                        viewModel.updateBrowserCodingUrl(url)
                    }
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun CircularGlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (isActive) OrionElectricBlue.copy(alpha = 0.24f) else OrionSecondaryBackground)
            .border(
                width = 1.dp,
                color = if (isActive) OrionElectricBlue else OrionGlassBorder,
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isActive) OrionPrimaryCyan else OrionTextPrimary,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun MinimalQuickActionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    isActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = OrionSecondaryBackground,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) OrionElectricBlue else OrionGlassBorder
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (isActive) OrionPrimaryCyan else OrionTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = OrionTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(OrionElectricBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun MinimalMessageBubble(
    message: ChatMessageEntity,
    onSpeak: () -> Unit
) {
    val isUser = message.role == "USER"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(OrionElectricBlue.copy(alpha = 0.22f))
                    .border(1.dp, OrionElectricBlue.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Orion",
                    tint = OrionPrimaryCyan,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (isUser) OrionElevatedSurface else OrionSecondaryBackground,
            border = BorderStroke(1.dp, OrionGlassBorder),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = OrionTextPrimary
                )
                if (!isUser) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = message.modelId,
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextMuted
                        )
                        IconButton(
                            onClick = onSpeak,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Speak",
                                tint = OrionTextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
