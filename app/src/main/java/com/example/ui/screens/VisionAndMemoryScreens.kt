package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.ScreenSearchDesktop
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.OrionSection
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

@Composable
fun VisionPerceptionScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startLiveMediaProjection(result.resultCode, data)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.attachImageAndRunOcr(uri)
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
        // 1. HEADER & MEDIAPROJECTION CONSENT CONTROLS
        item {
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = visionState.isLiveMediaProjectionActive,
                cornerRadius = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ANDROID DEVICE PERCEPTION & ML KIT OCR",
                            style = MaterialTheme.typography.titleLarge,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Perception is strictly separated from action execution.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    OrionStatusBadge(
                        text = if (visionState.isLiveMediaProjectionActive) "LIVE CAPTURE ON" else "CAPTURE OFF",
                        color = if (visionState.isLiveMediaProjectionActive) OrionStatusVerified else OrionTextSecondary
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = visionState.statusNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionPrimaryCyan
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!visionState.isLiveMediaProjectionActive) {
                        Button(
                            onClick = {
                                val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionPrimaryCyan,
                                contentColor = Color(0xFF031421)
                            ),
                            modifier = Modifier.testTag("start_media_projection_button")
                        ) {
                            Icon(imageVector = Icons.Default.Visibility, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start MediaProjection")
                        }
                    } else {
                        Button(
                            onClick = { viewModel.stopLiveMediaProjection() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusError,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("stop_media_projection_button")
                        ) {
                            Icon(imageVector = Icons.Default.StopCircle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.vision_stop_capture))
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        border = BorderStroke(1.dp, OrionSecondaryViolet),
                        modifier = Modifier.testTag("import_screenshot_ocr_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = OrionSecondaryViolet
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Screenshot OCR", color = OrionTextPrimary)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { viewModel.runCalibrationOcrDiagnostic() },
                    border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("run_calibration_ocr_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenSearchDesktop,
                        contentDescription = null,
                        tint = OrionPrimaryCyan
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Run On-Device ML Kit OCR & UI Element Calibration Sample",
                        color = OrionPrimaryCyan
                    )
                }
            }
        }

        // 2. SCREEN-STATE COMPARISON & TELEMETRY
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
                    Text(
                        text = "SCREEN-STATE SIGNATURE & DIFF ENGINE",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionPrimaryCyan
                    )
                    OrionCapabilityChip(
                        label = "Frames Indexed: ${visionState.capturedFrameCount}",
                        accentColor = OrionStatusVerified
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Signature Hash: ${visionState.screenStateSignature} • Source: ${visionState.lastCaptureSource}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = visionState.stateComparisonSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
        }

        // 3. EXTRACTED OCR TEXT BUFFER & BRIDGE TO CHAT / AGENT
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
                    Text(
                        text = "GOOGLE ML KIT OCR RECOGNIZED TEXT",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionPrimaryCyan
                    )
                    OrionStatusBadge(
                        text = "${visionState.detectedUiElements.size} UI NODES",
                        color = OrionSecondaryViolet
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OrionSecondaryBackground,
                    border = BorderStroke(1.dp, OrionGlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = visionState.latestOcrText.ifBlank {
                            "No screen frame analyzed yet. Tap 'Start MediaProjection', 'Screenshot OCR', or 'Run On-Device ML Kit OCR Calibration Sample' above."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionTextPrimary,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (visionState.latestOcrText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { viewModel.sendOcrContextToChat() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionPrimaryCyan,
                                contentColor = Color(0xFF031421)
                            ),
                            modifier = Modifier.testTag("send_ocr_to_chat_button")
                        ) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send to Chat")
                        }
                        OutlinedButton(
                            onClick = { viewModel.dispatchOcrToAgentTask() },
                            border = BorderStroke(1.dp, OrionSecondaryViolet),
                            modifier = Modifier.testTag("dispatch_ocr_to_agent_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = OrionSecondaryViolet
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Dispatch Agent Task", color = OrionTextPrimary)
                        }
                    }
                }
            }
        }

        // 4. SEMANTIC UI ELEMENT IDENTIFICATION HIERARCHY
        if (visionState.detectedUiElements.isNotEmpty()) {
            item {
                Text(
                    text = "COMPONENT 8: IDENTIFIED SEMANTIC UI ELEMENTS",
                    style = MaterialTheme.typography.labelMedium,
                    color = OrionPrimaryCyan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                )
            }

            items(visionState.detectedUiElements, key = { it.id }) { element ->
                OrionGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OrionStatusBadge(
                            text = element.roleLabel,
                            color = when (element.roleLabel) {
                                "ACTION_BUTTON" -> OrionStatusVerified
                                "URL_LINK" -> OrionPrimaryCyan
                                "INPUT_FIELD" -> OrionStatusWarning
                                else -> OrionSecondaryViolet
                            }
                        )
                        Text(
                            text = "${element.boundingBoxSummary} • Conf ${(element.confidence * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = element.textContent,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OrionTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun MemoryVaultScreen(
    viewModel: OrionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val searchQuery by viewModel.memorySearchQuery.collectAsStateWithLifecycle()
    val memoryFacts by viewModel.filteredMemoryFacts.collectAsStateWithLifecycle()
    val conversations by viewModel.filteredConversationsInMemory.collectAsStateWithLifecycle()
    val activeModel by viewModel.activeModelDescriptor.collectAsStateWithLifecycle()

    var showAddMemoryForm by remember { mutableStateOf(false) }
    var newMemoryTitle by remember { mutableStateOf("") }
    var newMemoryContent by remember { mutableStateOf("") }
    var newMemoryCategory by remember { mutableStateOf("MODEL_LINKED") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(OrionBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 1. HEADER, SEARCH & EXPORT/DELETE CONTROLS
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ORION MEMORY VAULT & CONVERSATION RECORDS",
                            style = MaterialTheme.typography.titleLarge,
                            color = OrionTextPrimary
                        )
                        Text(
                            text = "Room SQLite & DataStore • Model-Linked Context (${activeModel.displayName})",
                            style = MaterialTheme.typography.bodySmall,
                            color = OrionTextSecondary
                        )
                    }
                    OrionStatusBadge(
                        text = "${memoryFacts.size} FACTS",
                        color = OrionPrimaryCyan
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.updateMemorySearchQuery(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_search_input"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search Memory Vault",
                            tint = OrionPrimaryCyan
                        )
                    },
                    placeholder = {
                        Text(
                            text = "Search memory facts, conversation history, or provider (GEMINI, ANTHROPIC, OPENAI)…",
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

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showAddMemoryForm = !showAddMemoryForm },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrionPrimaryCyan,
                            contentColor = Color(0xFF031421)
                        ),
                        modifier = Modifier.testTag("add_memory_fact_toggle_button")
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Memory")
                    }

                    OutlinedButton(
                        onClick = { viewModel.exportMemoryVaultJson(context) },
                        border = BorderStroke(1.dp, OrionStatusVerified),
                        modifier = Modifier.testTag("export_memory_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = null,
                            tint = OrionStatusVerified
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export JSON", color = OrionStatusVerified)
                    }

                    if (memoryFacts.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { viewModel.purgeAllMemoryFacts() },
                            border = BorderStroke(1.dp, OrionStatusError),
                            modifier = Modifier.testTag("purge_all_memories_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = null,
                                tint = OrionStatusError
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Purge", color = OrionStatusError)
                        }
                    }
                }

                AnimatedVisibility(visible = showAddMemoryForm) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("MODEL_LINKED", "PREFERENCE", "WORKFLOW", "DEVICE_CONTEXT").forEach { cat ->
                                val selected = newMemoryCategory == cat
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) OrionPrimaryCyan.copy(alpha = 0.2f) else OrionSecondaryBackground,
                                    border = BorderStroke(1.dp, if (selected) OrionPrimaryCyan else OrionGlassBorder),
                                    modifier = Modifier.clickable { newMemoryCategory = cat }
                                ) {
                                    Text(
                                        text = cat,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) OrionPrimaryCyan else OrionTextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = newMemoryTitle,
                            onValueChange = { newMemoryTitle = it },
                            label = { Text("Memory Title") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_memory_title_input")
                        )

                        OutlinedTextField(
                            value = newMemoryContent,
                            onValueChange = { newMemoryContent = it },
                            label = { Text("Memory Directive / Fact Content") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_memory_content_input")
                        )

                        Button(
                            onClick = {
                                viewModel.addMemoryFact(
                                    title = newMemoryTitle,
                                    content = newMemoryContent,
                                    category = newMemoryCategory
                                )
                                newMemoryTitle = ""
                                newMemoryContent = ""
                                showAddMemoryForm = false
                            },
                            enabled = newMemoryTitle.isNotBlank() && newMemoryContent.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrionStatusVerified,
                                contentColor = Color(0xFF032117)
                            ),
                            modifier = Modifier.testTag("save_new_memory_button")
                        ) {
                            Text("Save to Room Vault (Linked to ${activeModel.displayName})")
                        }
                    }
                }
            }
        }

        // 2. MODEL-LINKED MEMORY FACTS
        item {
            Text(
                text = "PERSISTENT MEMORY FACTS (${memoryFacts.size})",
                style = MaterialTheme.typography.labelMedium,
                color = OrionPrimaryCyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
            )
        }

        items(memoryFacts, key = { it.id }) { fact ->
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = fact.isPinned,
                cornerRadius = 14.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OrionStatusBadge(
                            text = fact.category,
                            color = OrionPrimaryCyan
                        )
                        OrionCapabilityChip(
                            label = "${fact.linkedProviderId} • ${fact.linkedModelId}",
                            accentColor = OrionSecondaryViolet
                        )
                    }
                    Row {
                        IconButton(
                            onClick = { viewModel.toggleMemoryPin(fact) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Pin or Unpin Memory",
                                tint = if (fact.isPinned) OrionStatusVerified else OrionTextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.deleteMemoryFact(fact.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Memory Fact",
                                tint = OrionStatusError,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = fact.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = OrionTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = fact.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OrionTextSecondary
                )
            }
        }

        // 3. AI-PROVIDER-ONLY CHAT HISTORY ENFORCEMENT CARD (Zero Local DB Chat Storage)
        item {
            Spacer(modifier = Modifier.height(6.dp))
            OrionGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
                isHighlighted = true,
                cornerRadius = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AI-PROVIDER-ONLY CHAT HISTORY POLICY",
                        style = MaterialTheme.typography.labelMedium,
                        color = OrionStatusVerified
                    )
                    OrionStatusBadge(
                        text = "${conversations.size} LOCAL DB CHATS",
                        color = OrionStatusVerified
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Zero local Room SQLite chat history is stored on this device. All conversation history is saved exclusively inside your connected AI provider session or official mobile app (Google Gemini, Anthropic Claude, OpenAI ChatGPT).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OrionTextPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("GEMINI") },
                        border = BorderStroke(1.dp, OrionPrimaryCyan)
                    ) {
                        Text("Gemini History", color = OrionPrimaryCyan)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("ANTHROPIC") },
                        border = BorderStroke(1.dp, OrionSecondaryViolet)
                    ) {
                        Text("Claude History", color = OrionSecondaryViolet)
                    }
                    OutlinedButton(
                        onClick = { viewModel.launchOfficialProviderAppWithOverlay("OPENAI") },
                        border = BorderStroke(1.dp, OrionStatusVerified)
                    ) {
                        Text("ChatGPT History", color = OrionStatusVerified)
                    }
                }
            }
        }
    }
}
