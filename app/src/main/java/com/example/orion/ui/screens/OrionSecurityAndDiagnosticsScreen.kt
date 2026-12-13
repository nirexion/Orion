package com.example.orion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.core.AutonomyLevel
import com.example.orion.ui.OrionAgentViewModel

@Composable
fun OrionSecurityAndDiagnosticsScreen(
    viewModel: OrionAgentViewModel
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpState.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val selfTestResult by viewModel.selfTestResult.collectAsStateWithLifecycle()
    val isRunningSelfTest by viewModel.isRunningSelfTest.collectAsStateWithLifecycle()
    val externalProbeResult by viewModel.externalConnectivityResult.collectAsStateWithLifecycle()
    val isProbingExternal by viewModel.isProbingExternalConnectivity.collectAsStateWithLifecycle()
    val updateState by viewModel.inAppUpdateState.collectAsStateWithLifecycle()

    val activeAutonomy = AutonomyLevel.fromLevel(prefs.autonomyLevel)
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Security, Autonomy & Diagnostics",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            // Autonomy Levels 0-4 Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("autonomy_levels_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = colors.primary)
                        Text(
                            text = "Autonomy Level (0–4)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AutonomyLevel.entries.forEach { lvl ->
                            FilterChip(
                                selected = activeAutonomy == lvl,
                                onClick = { viewModel.setAutonomyLevel(lvl.level) },
                                label = { Text("L${lvl.level}") },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("autonomy_level_${lvl.level}_chip")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = activeAutonomy.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Text(
                                text = activeAutonomy.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Privacy Consent, Theme & Token Security Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("security_theme_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = colors.primary)
                        Text(
                            text = "Privacy, Consent & Appearance",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow External Screen Transmission",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Required before sending screen observations to cloud AI providers. Local SPIKE/Ollama always stays private.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.allowExternalScreenTransmission,
                            onCheckedChange = { viewModel.setAllowExternalScreenTransmission(it) },
                            modifier = Modifier.testTag("external_screen_consent_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Protect SPIKE Original Weights & Checkpoints",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Blocks destructive file/weight overwrites during automation.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.preserveOriginalWeightsLock,
                            onCheckedChange = { locked ->
                                viewModel.saveSpikeSettings(
                                    colabUrl = prefs.colabNotebookUrl,
                                    driveRoot = prefs.spikeDriveRootPath,
                                    maxRetries = prefs.maxRetryLimit,
                                    preserveWeightsLock = locked
                                )
                            }
                        )
                    }

                    Text(
                        text = "Interface Theme",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("DARK" to "Dark", "LIGHT" to "Light", "SYSTEM" to "System").forEach { (mode, label) ->
                            FilterChip(
                                selected = prefs.themeMode.equals(mode, ignoreCase = true),
                                onClick = { viewModel.setThemeMode(mode) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (mode == "LIGHT") Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_mode_${mode.lowercase()}_chip")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.rotateMcpPairingToken() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rotate_bearer_token_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Rotate Encrypted MCP Bearer Token")
                    }
                }
            }

            // Local vs External Connectivity Diagnostics + Play Updates Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("connectivity_diagnostics_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Connectivity Diagnostics & App Updates",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = "Local LAN: ${mcpState.lanMcpEndpoint}\nConfigured Connector URL: ${mcpState.effectiveConnectorUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.runLiveMcpSelfTest() },
                            enabled = !isRunningSelfTest,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("local_mcp_selftest_button")
                        ) {
                            if (isRunningSelfTest) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Test Local")
                        }
                        OutlinedButton(
                            onClick = { viewModel.probeExternalMcpConnectivity() },
                            enabled = !isProbingExternal,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("external_mcp_probe_button")
                        ) {
                            if (isProbingExternal) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Test External")
                        }
                    }

                    selfTestResult?.let {
                        Text(
                            text = "Local Check: $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.tertiary
                        )
                    }
                    externalProbeResult?.let {
                        Text(
                            text = "External Check: $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.checkForAppUpdates() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("check_app_updates_button")
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Check Google Play Updates (${updateState.statusMessage.take(32)})")
                    }
                }
            }

            // Recent Operational Audit Logs
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diagnostics_audit_logs_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Redacted Operational Audit Logs (${auditLogs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    if (auditLogs.isEmpty()) {
                        Text(
                            text = "No audit events recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        auditLogs.take(15).forEach { log ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "[${log.eventType}] ${log.componentName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.primary
                                    )
                                    Text(
                                        text = log.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
