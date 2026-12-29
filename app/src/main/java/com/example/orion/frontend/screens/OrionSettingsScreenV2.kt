package com.example.orion.frontend.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionIconContainer
import com.example.orion.frontend.components.OrionInlineStateBanner
import com.example.orion.frontend.components.OrionScreenHeader
import com.example.orion.frontend.components.OrionSecondaryButton
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.components.OrionStatusPill
import com.example.orion.frontend.state.OrionDeviceTelemetry
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.mcp.McpServerRuntimeState
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.components.OrionNeoSegmentedChip
import com.example.ui.components.neumorphicInset
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionMonoCaptionStyle

@Composable
fun OrionSettingsScreenV2(
    themeMode: String,
    mcpState: McpServerRuntimeState,
    telemetry: OrionDeviceTelemetry,
    isRunningSelfTest: Boolean = false,
    selfTestResult: String? = null,
    onSelectTheme: (String) -> Unit,
    onOpenMcpSettings: () -> Unit,
    onOpenInspector: () -> Unit,
    onRunConformanceTest: () -> Unit,
    onClearLocalLogs: () -> Unit,
    onDeleteAllLocalData: () -> Unit,
    onCheckUpdates: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val neo = LocalOrionNeoColors.current
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
    }.getOrDefault("1.0")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            OrionScreenHeader(
                title = "Settings",
                subtitle = "Appearance, network & privacy",
                leading = if (onBack != null) {
                    {
                        OrionNeoIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                            testTag = "settings_back_button"
                        )
                    }
                } else null
            )
        }

        // Theme Selector (sculpted tactile keycaps)
        item { OrionSectionHeader(title = "Appearance") }
        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neumorphicInset(cornerRadius = 17.dp, depth = 3.dp)
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("DARK", "Dark", Icons.Rounded.DarkMode),
                        Triple("LIGHT", "Light", Icons.Rounded.LightMode),
                        Triple("SYSTEM", "Auto", Icons.Rounded.AutoMode),
                    ).forEach { (mode, label, icon) ->
                        val selected = themeMode.equals(mode, ignoreCase = true)
                        OrionNeoSegmentedChip(
                            label = label,
                            icon = icon,
                            selected = selected,
                            onClick = { onSelectTheme(mode) },
                            modifier = Modifier.weight(1f),
                            testTag = "theme_chip_${mode.lowercase()}"
                        )
                    }
                }
            }
        }

        // Device Engine Status
        item { OrionSectionHeader(title = "Device Engine") }
        item {
            OrionCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = telemetry.deviceModel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    OrionStatusPill(
                        label = when {
                            mcpState.emergencyStopped -> "Halted"
                            mcpState.isPublicBridgeLive -> "Connected"
                            mcpState.hasPublicGateway -> "Linking"
                            else -> "Setup"
                        },
                        tone = when {
                            mcpState.emergencyStopped -> OrionStatusTone.ERROR
                            mcpState.isPublicBridgeLive -> OrionStatusTone.VERIFIED
                            else -> OrionStatusTone.WARNING
                        }
                    )
                }
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
                SettingsDetailRow("Android", "${telemetry.androidVersion} (API ${telemetry.apiLevel})")
                SettingsDetailRow(
                    "Keystore",
                    if (telemetry.hardwareKeystoreBacked) "Hardware-backed" else "Software"
                )
                SettingsDetailRow(
                    "Storage",
                    if (telemetry.sqlCipherEncrypted) "SQLCipher Encrypted" else "Standard"
                )
            }
        }

        // Network Settings
        item { OrionSectionHeader(title = "Public Gateway") }
        item {
            OrionCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionIconContainer(
                        icon = Icons.Rounded.Lan,
                        contentDescription = null,
                        tint = neo.accent,
                        size = 38.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mcpState.displayHostLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (mcpState.hasPublicGateway) {
                                "Public HTTPS MCP · ${telemetry.networkLabel}"
                            } else {
                                "HTTPS gateway required · ${telemetry.networkLabel}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neumorphicInset(cornerRadius = 12.dp, depth = 2.5.dp)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = mcpState.publicMcpEndpoint.ifBlank { "No public HTTPS URL configured" },
                        style = OrionMonoCaptionStyle,
                        color = if (mcpState.isPublicBridgeLive) neo.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionSecondaryButton(
                        text = "Configure",
                        icon = Icons.Rounded.Lan,
                        onClick = onOpenMcpSettings,
                        modifier = Modifier.weight(1f),
                        testTag = "settings_network_configure_button"
                    )
                    OrionSecondaryButton(
                        text = if (isRunningSelfTest) "Testing…" else "Test",
                        icon = Icons.Rounded.VerifiedUser,
                        onClick = onRunConformanceTest,
                        enabled = !isRunningSelfTest,
                        modifier = Modifier.weight(1f),
                        testTag = "settings_network_test_button"
                    )
                }
                Spacer(modifier = Modifier.height(9.dp))
                OrionSecondaryButton(
                    text = "Open MCP Inspector",
                    icon = Icons.Rounded.Terminal,
                    onClick = onOpenInspector,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "settings_network_inspector_button"
                )
                if (isRunningSelfTest) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OrionInlineStateBanner(
                        message = "Running live endpoint check…",
                        tone = OrionStatusTone.WARNING,
                        isLoading = true
                    )
                } else if (!selfTestResult.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val ok = selfTestResult.startsWith("All ", ignoreCase = true)
                    OrionInlineStateBanner(
                        message = selfTestResult,
                        tone = if (ok) OrionStatusTone.VERIFIED else OrionStatusTone.ERROR
                    )
                }
            }
        }

        // Local Privacy Controls
        item { OrionSectionHeader(title = "Data & Privacy") }
        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                Text(
                    text = "All logs and configuration stay strictly on this device. No cloud sync or chat history stored.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionSecondaryButton(
                        text = "Clear Logs",
                        icon = Icons.Rounded.DeleteSweep,
                        onClick = onClearLocalLogs,
                        enabled = mcpState.recentWireLogs.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        testTag = "settings_clear_logs_button"
                    )
                    OrionSecondaryButton(
                        text = "Reset Data",
                        icon = Icons.Rounded.DeleteForever,
                        onClick = onDeleteAllLocalData,
                        modifier = Modifier.weight(1f),
                        testTag = "settings_delete_all_data_button"
                    )
                }
            }
        }

        // About (minimal & uncluttered)
        item { OrionSectionHeader(title = "About") }
        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OrionIconContainer(
                        icon = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = neo.accent,
                        size = 38.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Orion",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Version $versionName",
                            style = OrionMonoCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionSecondaryButton(
                        text = "Updates",
                        icon = Icons.Rounded.SystemUpdate,
                        onClick = onCheckUpdates,
                        modifier = Modifier.weight(1f),
                        testTag = "settings_check_updates_button"
                    )
                    OrionSecondaryButton(
                        text = "Replay Intro",
                        icon = Icons.Rounded.PlayCircleOutline,
                        onClick = onReplayOnboarding,
                        modifier = Modifier.weight(1f),
                        testTag = "settings_replay_onboarding_button"
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun SettingsDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = OrionMonoCaptionStyle.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
