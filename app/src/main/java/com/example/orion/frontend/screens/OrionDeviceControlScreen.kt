package com.example.orion.frontend.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionCapabilityRow
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionScreenHeader
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.state.OrionDeviceTelemetry
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.mcp.McpServerRuntimeState
import com.example.ui.components.OrionCircularProgressRing
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.theme.LocalOrionNeoColors

@Composable
fun OrionDeviceControlScreen(
    telemetry: OrionDeviceTelemetry,
    mcpState: McpServerRuntimeState,
    launchableAppsCount: Int,
    onRefreshTelemetry: () -> Unit,
    onOpenAppPicker: () -> Unit,
    onToggleOverlayHud: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onShowMessage(
            if (granted) "Notification permission granted." else "Notification permission denied."
        )
        onRefreshTelemetry()
    }

    fun openSystemIntent(intent: Intent, fallbackMessage: String) {
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            onShowMessage(fallbackMessage)
        }
    }

    val readinessProgress = if (telemetry.permissionsTotalCount > 0) {
        telemetry.permissionsReadyCount.toFloat() / telemetry.permissionsTotalCount.toFloat()
    } else 0f

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            OrionScreenHeader(
                title = "Control",
                subtitle = "Permissions & Android engine",
                actions = {
                    OrionNeoIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh permission status",
                        onClick = onRefreshTelemetry,
                        testTag = "device_control_refresh_button"
                    )
                }
            )
        }

        // Futuristic sculpted readiness ring summary
        item {
            OrionCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OrionCircularProgressRing(
                        progress = readinessProgress,
                        size = 68.dp,
                        strokeWidth = 5.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Device Readiness",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${telemetry.permissionsReadyCount} of ${telemetry.permissionsTotalCount} core permissions active on ${telemetry.deviceModel}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { OrionSectionHeader(title = "Permissions") }

        item {
            val accTone = when {
                telemetry.accessibilityConnected -> OrionStatusTone.VERIFIED
                telemetry.accessibilityEnabledInSettings -> OrionStatusTone.WARNING
                else -> OrionStatusTone.NEUTRAL
            }
            val accLabel = when {
                telemetry.accessibilityConnected -> "Active"
                telemetry.accessibilityEnabledInSettings -> "Idle"
                else -> "Off"
            }
            OrionCapabilityRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility Service",
                description = "UI inspection & authorized gestures. Banking & password fields blocked.",
                statusLabel = accLabel,
                statusTone = accTone,
                actionLabel = if (telemetry.accessibilityEnabledInSettings) "Open Settings" else "Enable Accessibility",
                onAction = { showAccessibilityDisclosure = true },
                actionTag = "control_accessibility_button"
            )
        }

        item {
            OrionCapabilityRow(
                icon = Icons.Rounded.Layers,
                title = "Floating Stop HUD",
                description = "Compact overlay for instant Stop & Approval while automation runs.",
                statusLabel = if (telemetry.overlayGranted) "Granted" else "Needed",
                statusTone = if (telemetry.overlayGranted) OrionStatusTone.VERIFIED else OrionStatusTone.WARNING,
                actionLabel = if (telemetry.overlayGranted) "Toggle HUD" else "Grant Overlay",
                onAction = {
                    if (telemetry.overlayGranted) {
                        onToggleOverlayHud()
                    } else {
                        openSystemIntent(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ),
                            "Could not open Overlay settings."
                        )
                    }
                },
                actionTag = "control_overlay_button"
            )
        }

        item {
            OrionCapabilityRow(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notifications",
                description = "Keeps the foreground bridge alive and delivers T2 approval alerts.",
                statusLabel = if (telemetry.notificationsGranted) "Granted" else "Needed",
                statusTone = if (telemetry.notificationsGranted) OrionStatusTone.VERIFIED else OrionStatusTone.WARNING,
                actionLabel = if (telemetry.notificationsGranted) "Manage" else "Allow Notifications",
                onAction = {
                    if (!telemetry.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openSystemIntent(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(
                                Settings.EXTRA_APP_PACKAGE,
                                context.packageName
                            ),
                            "Could not open notification settings."
                        )
                    }
                },
                actionTag = "control_notifications_button"
            )
        }

        item {
            OrionCapabilityRow(
                icon = Icons.Rounded.NotificationsNone,
                title = "Notification Listener",
                description = "Optional OS access for summaries. OTP codes are never collected.",
                statusLabel = if (telemetry.notificationListenerEnabled) "Active" else "Optional",
                statusTone = if (telemetry.notificationListenerEnabled) OrionStatusTone.VERIFIED else OrionStatusTone.NEUTRAL,
                actionLabel = "Open Access Settings",
                onAction = {
                    openSystemIntent(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                        "Notification Listener settings unavailable."
                    )
                },
                actionTag = "control_listener_button"
            )
        }

        item { OrionSectionHeader(title = "Capabilities") }

        item {
            OrionCapabilityRow(
                icon = Icons.Rounded.Apps,
                title = "App Scope",
                description = "$launchableAppsCount launchable apps visible. Scope: ${mcpState.scopeDisplayLabel}.",
                statusLabel = "Scoped",
                statusTone = OrionStatusTone.VERIFIED,
                actionLabel = "Choose Scope App",
                onAction = onOpenAppPicker,
                actionTag = "control_app_scope_button"
            )
        }

        item {
            OrionCapabilityRow(
                icon = Icons.Rounded.FolderOpen,
                title = "Files & Media",
                description = "Zero-permission Photo Picker & SAF only. Never scans storage.",
                statusLabel = "Private",
                statusTone = OrionStatusTone.VERIFIED
            )
        }

        item {
            OrionCard(contentPadding = PaddingValues(16.dp)) {
                CapabilitySummaryLine(Icons.Rounded.Alarm, "Alarms & Timers", "Native SET_ALARM / SET_TIMER intents")
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                CapabilitySummaryLine(Icons.Rounded.MailOutline, "Drafts Only", "SMS, Dial & Email pre-fill — never auto-send")
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                CapabilitySummaryLine(Icons.Rounded.Share, "Share & Maps", "Native ACTION_SEND & geo: intents")
                OrionHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                CapabilitySummaryLine(Icons.Rounded.ScreenshotMonitor, "Screen Capture", "Per-session MediaProjection consent")
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }

    if (showAccessibilityDisclosure) {
        val neo = LocalOrionNeoColors.current
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            containerColor = neo.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text("Accessibility Service Disclosure") },
            text = {
                Text(
                    "Orion uses Android's AccessibilityService API only when enabled, allowing your paired AI assistant to inspect visible UI elements and run authorized gestures.\n\n" +
                        "Password fields, banking apps, and Orion's own approval dialogs are strictly blocked."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccessibilityDisclosure = false
                        openSystemIntent(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                            "Could not open Accessibility settings."
                        )
                    },
                    modifier = Modifier.testTag("accessibility_disclosure_agree_button")
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAccessibilityDisclosure = false },
                    modifier = Modifier.testTag("accessibility_disclosure_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CapabilitySummaryLine(
    icon: ImageVector,
    title: String,
    detail: String,
) {
    val neo = LocalOrionNeoColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = neo.accent
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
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
