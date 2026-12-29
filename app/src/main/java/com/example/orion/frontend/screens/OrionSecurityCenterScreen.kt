package com.example.orion.frontend.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionCompactEmptyStrip
import com.example.orion.frontend.components.OrionDangerButton
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionIconContainer
import com.example.orion.frontend.components.OrionPrimaryButton
import com.example.orion.frontend.components.OrionScreenHeader
import com.example.orion.frontend.components.OrionSecondaryButton
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.components.OrionStatusPill
import com.example.orion.frontend.components.statusToneColor
import com.example.orion.frontend.state.OrionDeviceTelemetry
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.frontend.state.formatRelativeTime
import com.example.orion.mcp.McpServerRuntimeState
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.components.OrionNeoToggleSwitch
import com.example.ui.theme.OrionMonoCaptionStyle

private data class ControllableToolSpec(
    val key: String,
    val title: String,
)

private val ControllableTools = listOf(
    ControllableToolSpec("observe_screen", "Screen Observation"),
    ControllableToolSpec("tap_element", "Tap UI Elements"),
    ControllableToolSpec("type_text", "Type Text"),
    ControllableToolSpec("open_app", "Launch Apps"),
    ControllableToolSpec("open_url", "Open HTTPS URLs"),
    ControllableToolSpec("get_clipboard", "Read Clipboard"),
    ControllableToolSpec("set_clipboard", "Write Clipboard"),
    ControllableToolSpec("open_dialer", "Dialer Draft"),
    ControllableToolSpec("compose_sms", "SMS Draft"),
    ControllableToolSpec("compose_email", "Email Draft"),
    ControllableToolSpec("execute_workflow", "Multi-Step Workflow"),
)

@Composable
fun OrionSecurityCenterScreen(
    mcpState: McpServerRuntimeState,
    telemetry: OrionDeviceTelemetry,
    requireApprovalForSensitive: Boolean,
    onToggleMasterAutomation: (Boolean) -> Unit,
    onToggleRequireApproval: (Boolean) -> Unit,
    onToggleToolPermission: (String, Boolean) -> Unit,
    onEmergencyStop: () -> Unit,
    onReleaseEmergencyStop: () -> Unit,
    onRevokeSession: (String) -> Unit,
    onRevokeAllLocalSessions: () -> Unit,
    onRotatePairingToken: () -> Unit,
    onDecideLocalApproval: (Boolean) -> Unit,
    onDeleteAllLocalData: () -> Unit,
    onOpenDeviceControl: () -> Unit,
) {
    var toolsExpanded by remember { mutableStateOf(false) }
    val allowedToolCount = remember(mcpState.revokedTools) {
        ControllableTools.count { it.key !in mcpState.revokedTools }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            OrionScreenHeader(
                title = "Security",
                subtitle = "Approvals, guardrails & kill switch"
            )
        }

        // Emergency Stop Hero Card
        item {
            val halted = mcpState.emergencyStopped
            val accent = statusToneColor(if (halted) OrionStatusTone.ERROR else OrionStatusTone.WARNING)
            OrionCard(
                accentBorder = accent,
                contentPadding = PaddingValues(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        OrionIconContainer(
                            icon = Icons.Rounded.Dangerous,
                            contentDescription = null,
                            tint = accent,
                            size = 42.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Emergency Stop",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (halted) "Automation halted" else "Stops server & active tasks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OrionStatusPill(
                        label = if (halted) "Halted" else "Armed",
                        tone = if (halted) OrionStatusTone.ERROR else OrionStatusTone.VERIFIED
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                if (halted) {
                    OrionPrimaryButton(
                        text = "Release Halt",
                        icon = Icons.Rounded.CheckCircle,
                        onClick = onReleaseEmergencyStop,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "security_release_kill_switch_button"
                    )
                } else {
                    OrionDangerButton(
                        text = "Activate Emergency Stop",
                        icon = Icons.Rounded.Dangerous,
                        onClick = onEmergencyStop,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "security_emergency_stop_button"
                    )
                }
            }
        }

        // Pending T2 Approval (Local)
        val localPending = mcpState.pendingApproval
        if (localPending != null) {
            item { OrionSectionHeader(title = "Pending Approval") }
            item {
                OrionCard(
                    accentBorder = statusToneColor(OrionStatusTone.WARNING),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    OrionStatusPill(label = "T2 Request", tone = OrionStatusTone.WARNING, pulsing = true)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${localPending.clientName} → ${localPending.toolName}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${localPending.reason}\n${localPending.targetSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OrionPrimaryButton(
                            text = "Approve Once",
                            icon = Icons.Rounded.CheckCircle,
                            onClick = { onDecideLocalApproval(true) },
                            modifier = Modifier.weight(1f),
                            testTag = "security_local_approve_button"
                        )
                        OrionSecondaryButton(
                            text = "Deny",
                            icon = Icons.Rounded.Close,
                            onClick = { onDecideLocalApproval(false) },
                            modifier = Modifier.weight(1f),
                            testTag = "security_local_deny_button"
                        )
                    }
                }
            }
        }

        // Core Controls
        item { OrionSectionHeader(title = "Controls") }
        item {
            OrionCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Master Automation",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Block all tool calls immediately",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OrionNeoToggleSwitch(
                        checked = mcpState.masterAutomationEnabled,
                        onCheckedChange = onToggleMasterAutomation,
                        modifier = Modifier.testTag("security_master_automation_switch")
                    )
                }

                OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Approve T2 Actions",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Confirm taps, typing & drafts first",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OrionNeoToggleSwitch(
                        checked = requireApprovalForSensitive,
                        onCheckedChange = onToggleRequireApproval,
                        modifier = Modifier.testTag("security_require_approval_switch")
                    )
                }

                OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Permissions",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${telemetry.permissionsReadyCount}/${telemetry.permissionsTotalCount} active",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OrionSecondaryButton(
                        text = "Manage",
                        icon = Icons.Rounded.Tune,
                        onClick = onOpenDeviceControl,
                        testTag = "security_manage_permissions_button"
                    )
                }
            }
        }

        // Collapsible Tool Permissions Card (keeps Security Center crisp & focused)
        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toolsExpanded = !toolsExpanded }
                        .testTag("security_tools_expand_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Tool Permissions",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$allowedToolCount of ${ControllableTools.size} allowed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (toolsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (toolsExpanded) "Collapse tools" else "Expand tools",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = toolsExpanded) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        ControllableTools.forEachIndexed { index, spec ->
                            val allowed = spec.key !in mcpState.revokedTools
                            OrionHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = spec.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (allowed) spec.key else "${spec.key} · revoked",
                                        style = OrionMonoCaptionStyle,
                                        color = if (allowed) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else statusToneColor(OrionStatusTone.ERROR)
                                    )
                                }
                                OrionNeoToggleSwitch(
                                    checked = allowed,
                                    onCheckedChange = { onToggleToolPermission(spec.key, it) },
                                    modifier = Modifier.testTag("security_tool_toggle_${spec.key}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sessions & Token Controls
        item { OrionSectionHeader(title = "Sessions & Access") }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OrionSecondaryButton(
                    text = "Revoke All",
                    icon = Icons.Rounded.LinkOff,
                    onClick = onRevokeAllLocalSessions,
                    modifier = Modifier.weight(1f),
                    testTag = "security_revoke_all_button"
                )
                OrionSecondaryButton(
                    text = "Rotate Token",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRotatePairingToken,
                    modifier = Modifier.weight(1f),
                    testTag = "security_rotate_token_button"
                )
            }
        }

        if (mcpState.connectedClients.isEmpty()) {
            item {
                OrionCompactEmptyStrip(
                    icon = Icons.Rounded.Security,
                    message = "No active AI sessions hold tokens on this device."
                )
            }
        } else {
            items(mcpState.connectedClients, key = { "local_${it.sessionId}" }) { client ->
                OrionCard(contentPadding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = client.clientName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${client.authMode} · ${client.requestCount} req · ${formatRelativeTime(client.lastSeenAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OrionNeoIconButton(
                            icon = Icons.Rounded.LinkOff,
                            contentDescription = "Revoke ${client.clientName}",
                            onClick = { onRevokeSession(client.sessionId) },
                            testTag = "security_revoke_local_${client.sessionId}"
                        )
                    }
                }
            }
        }

        // Safeguards & Data Control
        item { OrionSectionHeader(title = "Safeguards & Data") }
        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                SafeguardRow(
                    Icons.Rounded.Block,
                    "Restricted-App Denylist",
                    "Banking, wallet & password apps blocked."
                )
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                SafeguardRow(
                    Icons.Rounded.Lock,
                    "Self-Approval Guard",
                    "Blocks automated taps inside Orion dialogs."
                )
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                SafeguardRow(
                    Icons.Rounded.VerifiedUser,
                    "Device Encryption",
                    "Keystore: ${if (telemetry.hardwareKeystoreBacked) "Hardware" else "Software"} · DB: ${if (telemetry.sqlCipherEncrypted) "SQLCipher" else "Standard"}."
                )
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
                OrionSecondaryButton(
                    text = "Clear All Local Data",
                    icon = Icons.Rounded.DeleteForever,
                    onClick = onDeleteAllLocalData,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "security_delete_all_data_button"
                )
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun SafeguardRow(
    icon: ImageVector,
    title: String,
    detail: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OrionIconContainer(
            icon = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            size = 36.dp
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
