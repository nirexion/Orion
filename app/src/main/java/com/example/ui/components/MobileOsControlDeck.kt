package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Launch
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

data class MobileOsQuickAction(
    val id: String,
    val category: String,
    val label: String,
    val commandGoal: String,
    val icon: ImageVector,
    val accent: Color
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileOsControlDeck(
    activeModelId: String,
    activeModelDisplayName: String,
    autonomousModeEnabled: Boolean,
    onSelectModel: (String) -> Unit,
    onToggleAutonomousMode: (Boolean) -> Unit,
    onExecuteMobileCommand: (String) -> Unit,
    onLaunchOfficialProviderWithOverlay: (String) -> Unit = {},
    onRunClipboardAiCommand: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf("ALL") }

    val flagshipBrainedModels = listOf(
        Triple("gemini-4-hydrogen", "Gemini 4", "Google"),
        Triple("claude-3-5-sonnet-latest", "Claude 3.5", "Anthropic"),
        Triple("gpt-4o", "ChatGPT-4o", "OpenAI"),
        Triple("deepseek-r1", "DeepSeek-R1", "DeepSeek"),
        Triple("ollama-llama3.2-vision", "Ollama Local", "LAN")
    )

    val mobileActions = remember {
        listOf(
            MobileOsQuickAction(
                id = "torch_on",
                category = "HARDWARE",
                label = "Flashlight ON",
                commandGoal = "Turn on physical flashlight torch",
                icon = Icons.Default.FlashlightOn,
                accent = OrionStatusWarning
            ),
            MobileOsQuickAction(
                id = "torch_off",
                category = "HARDWARE",
                label = "Flashlight OFF",
                commandGoal = "Turn off physical flashlight torch",
                icon = Icons.Default.FlashlightOn,
                accent = OrionTextSecondary
            ),
            MobileOsQuickAction(
                id = "vol_up",
                category = "HARDWARE",
                label = "Volume Up",
                commandGoal = "Raise mobile media volume up",
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "vol_down",
                category = "HARDWARE",
                label = "Volume Down",
                commandGoal = "Lower mobile media volume down",
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                accent = OrionSecondaryViolet
            ),
            MobileOsQuickAction(
                id = "wifi_panel",
                category = "HARDWARE",
                label = "Wi-Fi Panel",
                commandGoal = "Open Wi-Fi connectivity settings panel",
                icon = Icons.Default.Wifi,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "bt_panel",
                category = "HARDWARE",
                label = "Bluetooth",
                commandGoal = "Open Bluetooth settings panel",
                icon = Icons.Default.Bluetooth,
                accent = OrionSecondaryViolet
            ),
            MobileOsQuickAction(
                id = "telemetry",
                category = "HARDWARE",
                label = "Battery & RAM",
                commandGoal = "Inspect mobile battery, RAM, and storage telemetry",
                icon = Icons.Default.BatteryChargingFull,
                accent = OrionStatusVerified
            ),
            MobileOsQuickAction(
                id = "open_chatgpt",
                category = "APPS",
                label = "Open ChatGPT",
                commandGoal = "Open ChatGPT mobile app",
                icon = Icons.Default.Launch,
                accent = OrionStatusVerified
            ),
            MobileOsQuickAction(
                id = "open_claude",
                category = "APPS",
                label = "Open Claude",
                commandGoal = "Open Claude mobile app",
                icon = Icons.Default.Launch,
                accent = OrionSecondaryViolet
            ),
            MobileOsQuickAction(
                id = "open_gemini",
                category = "APPS",
                label = "Open Gemini",
                commandGoal = "Open Gemini mobile app",
                icon = Icons.Default.Launch,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "open_youtube",
                category = "APPS",
                label = "Open YouTube",
                commandGoal = "Open YouTube mobile app",
                icon = Icons.Default.Launch,
                accent = OrionStatusWarning
            ),
            MobileOsQuickAction(
                id = "dial_call",
                category = "COMMS",
                label = "Dial Phone",
                commandGoal = "Call +1-555-0199 in phone dialer",
                icon = Icons.Default.Phone,
                accent = OrionStatusVerified
            ),
            MobileOsQuickAction(
                id = "send_sms",
                category = "COMMS",
                label = "Compose SMS",
                commandGoal = "Send text message to +1-555-0199: Orion AI Agent check-in",
                icon = Icons.Default.Sms,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "send_email",
                category = "COMMS",
                label = "Compose Email",
                commandGoal = "Send email to team@nirexion.io about Orion mobile operation status",
                icon = Icons.Default.Email,
                accent = OrionSecondaryViolet
            ),
            MobileOsQuickAction(
                id = "schedule_calendar",
                category = "TIME & MAPS",
                label = "Calendar Event",
                commandGoal = "Schedule calendar meeting for Orion AI Architecture Sync",
                icon = Icons.Default.CalendarMonth,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "set_alarm",
                category = "TIME & MAPS",
                label = "7:30 AM Alarm",
                commandGoal = "Set morning alarm for 7:30 am",
                icon = Icons.Default.Alarm,
                accent = OrionStatusWarning
            ),
            MobileOsQuickAction(
                id = "set_timer",
                category = "TIME & MAPS",
                label = "2m Focus Timer",
                commandGoal = "Set a 2 minute focus timer",
                icon = Icons.Default.Timer,
                accent = OrionStatusVerified
            ),
            MobileOsQuickAction(
                id = "maps_nav",
                category = "TIME & MAPS",
                label = "Maps Navigate",
                commandGoal = "Navigate to Golden Gate Bridge on Maps",
                icon = Icons.Default.Map,
                accent = OrionPrimaryCyan
            ),
            MobileOsQuickAction(
                id = "open_camera",
                category = "TIME & MAPS",
                label = "Launch Camera",
                commandGoal = "Open camera to take a photo",
                icon = Icons.Default.CameraAlt,
                accent = OrionSecondaryViolet
            ),
            MobileOsQuickAction(
                id = "screen_ocr",
                category = "TIME & MAPS",
                label = "Read Screen OCR",
                commandGoal = "Read screen OCR and stage summary in clipboard",
                icon = Icons.Default.Visibility,
                accent = OrionStatusVerified
            )
        )
    }

    val displayedActions = remember(selectedCategory, mobileActions) {
        if (selectedCategory == "ALL") mobileActions
        else mobileActions.filter { it.category == selectedCategory }
    }

    OrionGlassPanel(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        // 1. Connected AI Brain Quick Switcher (Gemini / Claude / ChatGPT / DeepSeek / Ollama)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI MOBILE OPERATOR CONTROL DECK",
                    style = MaterialTheme.typography.labelLarge,
                    color = OrionPrimaryCyan
                )
                Text(
                    text = "Active Brain: $activeModelDisplayName • Full Android OS Capabilities",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Auto-OS",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (autonomousModeEnabled) OrionStatusVerified else OrionTextSecondary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = autonomousModeEnabled,
                    onCheckedChange = onToggleAutonomousMode,
                    modifier = Modifier.testTag("autonomous_operator_switch")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Instant Model Switcher Pills (Gemini, Claude, ChatGPT, DeepSeek, Ollama)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            flagshipBrainedModels.forEach { (modelId, shortName, vendor) ->
                val isSelected = activeModelId == modelId
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) OrionPrimaryCyan.copy(alpha = 0.22f) else OrionSecondaryBackground,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) OrionPrimaryCyan else OrionGlassBorder
                    ),
                    modifier = Modifier
                        .testTag("quick_brain_$modelId")
                        .clickable { onSelectModel(modelId) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$shortName ($vendor)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) OrionPrimaryCyan else OrionTextPrimary
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Official AI Provider App Companion Launchers (Native Provider History + Overlay Active) & Clipboard Command Runner
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = OrionSecondaryBackground.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "AI PROVIDER CHAT HISTORY ONLY (ZERO LOCAL DB STORAGE)",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionStatusVerified
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Open your official AI app so chat history saves exclusively in your Google, Anthropic, or OpenAI account while Orion's Floating Overlay operates the phone:",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("GEMINI", "Gemini App + Overlay", OrionPrimaryCyan),
                        Triple("ANTHROPIC", "Claude App + Overlay", OrionSecondaryViolet),
                        Triple("OPENAI", "ChatGPT App + Overlay", OrionStatusVerified)
                    ).forEach { (providerId, label, accent) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accent),
                            modifier = Modifier
                                .testTag("launch_companion_$providerId")
                                .clickable { onLaunchOfficialProviderWithOverlay(providerId) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Launch,
                                    contentDescription = label,
                                    tint = accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OrionTextPrimary
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = OrionStatusWarning.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, OrionStatusWarning),
                        modifier = Modifier
                            .testTag("run_clipboard_ai_command_button")
                            .clickable { onRunClipboardAiCommand() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "▶ Run Copied AI Command",
                                style = MaterialTheme.typography.labelSmall,
                                color = OrionStatusWarning
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Mobile OS Capability Category Filter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "ALL" to "All OS Capabilities (20)",
                "HARDWARE" to "Hardware & System",
                "APPS" to "Apps & AI Launchers",
                "COMMS" to "Dial, SMS & Email",
                "TIME & MAPS" to "Calendar, Alarms, Maps & Camera"
            ).forEach { (catId, label) ->
                val active = selectedCategory == catId
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) OrionSecondaryViolet.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.04f),
                    border = BorderStroke(1.dp, if (active) OrionSecondaryViolet else OrionGlassBorder),
                    modifier = Modifier.clickable { selectedCategory = catId }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) OrionTextPrimary else OrionTextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 3. One-Tap Mobile OS Operation Grid
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            displayedActions.forEach { action ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OrionSecondaryBackground,
                    border = BorderStroke(1.dp, action.accent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .testTag("mobile_os_action_${action.id}")
                        .clickable { onExecuteMobileCommand(action.commandGoal) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = action.label,
                            tint = action.accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextPrimary
                        )
                    }
                }
            }
        }
    }
}
