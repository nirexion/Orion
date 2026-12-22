package com.example.orion.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.OrionDatabase
import com.example.data.local.crypto.OrionSqlCipherSupport
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionEmblemIcon
import com.example.ui.components.OrionGlassPanel
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning

@Composable
fun OrionSettingsHubScreen(
    viewModel: OrionAgentViewModel,
    onOpenConnections: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenMcpSettingsSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val updateState by viewModel.inAppUpdateState.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()

    var expandedSection by remember { mutableStateOf<String?>(null) }
    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAccessibility by remember {
        mutableStateOf(OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context))
    }
    var hasNotifications by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val isHardwareBacked = remember { viewModel.credentialVault.isHardwareBackedKeystore() }
    val isDbEncrypted = remember(context) {
        OrionSqlCipherSupport.isDatabaseEncrypted(context, OrionDatabase.DATABASE_NAME)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlay = Settings.canDrawOverlays(context)
                hasAccessibility = OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
                hasNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifications = granted
    }

    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.onBackground
            )

            // Main grouped settings list matching reference mockup
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                // 1. Permissions
                SettingsListRow(
                    icon = Icons.Rounded.Shield,
                    iconTint = OrionElectricBlue,
                    title = "Permissions",
                    subtitle = "Overlay, accessibility, notifications",
                    onClick = { expandedSection = if (expandedSection == "perms") null else "perms" },
                    testTag = "settings_permissions_row"
                )
                AnimatedVisibility(visible = expandedSection == "perms") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp, start = 4.dp, end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PermissionMiniToggle("Overlay", hasOverlay) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        PermissionMiniToggle("Accessibility", hasAccessibility) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        PermissionMiniToggle("Notifications", hasNotifications) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifications) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                }
                SettingsDivider()

                // 2. Appearance
                SettingsListRow(
                    icon = Icons.Rounded.Palette,
                    iconTint = OrionSecondaryViolet,
                    title = "Appearance",
                    subtitle = "${prefs.themeMode.lowercase().replaceFirstChar { it.uppercase() }} Mode",
                    onClick = { expandedSection = if (expandedSection == "appearance") null else "appearance" },
                    testTag = "settings_appearance_row"
                )
                AnimatedVisibility(visible = expandedSection == "appearance") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("DARK" to "Dark", "LIGHT" to "Light", "SYSTEM" to "System").forEach { (mode, label) ->
                            FilterChip(
                                selected = prefs.themeMode.equals(mode, ignoreCase = true),
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(label) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_${mode.lowercase()}")
                            )
                        }
                    }
                }
                SettingsDivider()

                // 3. Privacy & Security (surfaces real Keystore + SQLCipher + Encrypted DataStore!)
                SettingsListRow(
                    icon = Icons.Rounded.Lock,
                    iconTint = OrionStatusVerified,
                    title = "Privacy & Security",
                    subtitle = "SQLCipher DB & Keystore AES-256-GCM",
                    onClick = { expandedSection = if (expandedSection == "security") null else "security" },
                    testTag = "settings_privacy_security_row"
                )
                AnimatedVisibility(visible = expandedSection == "security") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SecurityStatusLine(
                            label = "Android Keystore",
                            value = if (isHardwareBacked) "Hardware-Backed" else "Software AES-256-GCM",
                            ok = true
                        )
                        SecurityStatusLine(
                            label = "Room Database",
                            value = if (isDbEncrypted) "SQLCipher Encrypted" else "Pending Encryption",
                            ok = isDbEncrypted
                        )
                        SecurityStatusLine(
                            label = "Preferences & Vault",
                            value = "Encrypted + Backup Excluded",
                            ok = true
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "External Screen Transmission",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = colors.onSurface
                                )
                                Text(
                                    text = "Allow sending observations to cloud AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.allowExternalScreenTransmission,
                                onCheckedChange = { viewModel.setAllowExternalScreenTransmission(it) }
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.rotateMcpPairingToken() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OrionStatusWarning.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = OrionStatusWarning, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rotate MCP Pairing Token", color = OrionStatusWarning, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                SettingsDivider()

                // 4. AI Connectors (opens dedicated AI Connectors screen)
                SettingsListRow(
                    icon = Icons.Rounded.AutoAwesome,
                    iconTint = OrionPrimaryCyan,
                    title = "AI Connectors",
                    subtitle = "ChatGPT, Claude, Gemini & peer MCP",
                    onClick = onOpenModels,
                    testTag = "settings_models_row"
                )
                SettingsDivider()

                // 5. MCP Configuration (opens Connections screen)
                SettingsListRow(
                    icon = Icons.Rounded.Link,
                    iconTint = OrionPrimaryCyan,
                    title = "MCP Configuration",
                    subtitle = if (mcpState.isRunning) "Running on port ${mcpState.port}" else "Manage connections & public URL",
                    onClick = onOpenConnections,
                    testTag = "settings_mcp_config_row"
                )
                SettingsDivider()

                // 6. About Orion
                SettingsListRow(
                    icon = Icons.Rounded.Info,
                    iconTint = colors.onSurfaceVariant,
                    title = "About Orion",
                    subtitle = "v${updateState.installedVersionName} (${updateState.installedVersionCode})",
                    onClick = { expandedSection = if (expandedSection == "about") null else "about" },
                    testTag = "settings_about_row"
                )
                AnimatedVisibility(visible = expandedSection == "about") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No paid plans, billing, or subscriptions inside this app.",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionStatusVerified
                        )
                        Text(
                            text = updateState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.checkForAppUpdates() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Check Updates", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = onOpenMcpSettingsSheet,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Server Options", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Footer badge card matching reference
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    OrionEmblemIcon(size = 30.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Made with ",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "love",
                        tint = OrionStatusError,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = " for a smarter Android",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SettingsListRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    )
}

@Composable
private fun PermissionMiniToggle(label: String, granted: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (granted) OrionStatusVerified else OrionStatusWarning,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.height(48.dp)
        ) {
            Text(if (granted) "Granted" else "Grant", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SecurityStatusLine(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (ok) OrionStatusVerified else OrionStatusWarning
        )
    }
}
