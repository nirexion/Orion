package com.example.orion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orion.ui.OrionAgentViewModel
import com.example.ui.components.OrionGlassDivider
import com.example.ui.components.OrionGlassPanel
import com.example.ui.components.OrionIconGlassTile
import com.example.ui.components.OrionLiquidButton
import com.example.ui.components.OrionLiquidSecondaryButton
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OrionMemoryScreen(
    viewModel: OrionAgentViewModel,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val logs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val filter by viewModel.activityFilter.collectAsStateWithLifecycle()
    val memories by viewModel.memoryFacts.collectAsStateWithLifecycle()

    var showAddRule by remember { mutableStateOf(false) }
    var ruleTitle by remember { mutableStateOf("") }
    var ruleContent by remember { mutableStateOf("") }

    val filters = listOf("ALL", "OBSERVE", "ACT", "VERIFIED", "ERROR")
    val filteredLogs = remember(logs, filter) {
        if (filter == "ALL") logs else logs.filter {
            it.eventType.contains(filter, ignoreCase = true) ||
                it.componentName.contains(filter, ignoreCase = true)
        }
    }
    val timeFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }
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
            Column {
                Text(
                    text = "Logs",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onBackground
                )
                Text(
                    text = "SQLCipher encrypted · Zero local chat history",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }

            // Security attestation glass banner
            OrionGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = true,
                accentColor = OrionStatusVerified,
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OrionIconGlassTile(icon = Icons.Rounded.Shield, tint = OrionStatusVerified, size = 40.dp)
                    Text(
                        text = "Encrypted with SQLCipher & Android Keystore. Stores operational guardrails and audit events only — zero local chat history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface
                    )
                }
            }

            // Operational Guardrails
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrionIconGlassTile(icon = Icons.Rounded.Storage, tint = OrionSecondaryViolet, size = 34.dp)
                    Text(
                        text = "Guardrails (${memories.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onBackground
                    )
                }
                OrionLiquidSecondaryButton(
                    onClick = { showAddRule = !showAddRule },
                    accentColor = OrionSecondaryViolet,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("memory_add_rule_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = OrionSecondaryViolet, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Rule", style = MaterialTheme.typography.labelSmall, color = colors.onSurface)
                }
            }

            AnimatedVisibility(visible = showAddRule) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    OutlinedTextField(
                        value = ruleTitle,
                        onValueChange = { ruleTitle = it },
                        label = { Text("Rule Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.onBackground.copy(alpha = 0.45f),
                            unfocusedBorderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = ruleContent,
                        onValueChange = { ruleContent = it },
                        label = { Text("Safety or recovery instruction") },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.onBackground.copy(alpha = 0.45f),
                            unfocusedBorderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OrionLiquidButton(
                        onClick = {
                            if (ruleTitle.isNotBlank() && ruleContent.isNotBlank()) {
                                viewModel.addManualMemoryNote(ruleTitle.trim(), ruleContent.trim())
                                ruleTitle = ""
                                ruleContent = ""
                                showAddRule = false
                            }
                        },
                        cornerRadius = 14.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save rule", style = MaterialTheme.typography.labelLarge) }
                }
            }

            if (memories.isNotEmpty()) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        memories.take(15).forEachIndexed { idx, fact ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = fact.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = fact.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.deleteMemoryFact(fact.id) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${fact.title}",
                                        tint = colors.onSurfaceVariant
                                    )
                                }
                            }
                            if (idx < memories.take(15).lastIndex) {
                                OrionGlassDivider()
                            }
                        }
                    }
                }
            }

            // Operational Audit Logs
            Text(
                text = "Operational Audit (${filteredLogs.size})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onBackground
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { f ->
                    val accent = when (f) {
                        "ERROR" -> OrionStatusError
                        "VERIFIED" -> OrionStatusVerified
                        else -> OrionPrimaryCyan
                    }
                    LiquidSelectablePill(
                        label = f,
                        selected = filter == f,
                        accent = accent,
                        onClick = { viewModel.setActivityFilter(f) },
                        modifier = Modifier.testTag("memory_filter_$f")
                    )
                }
            }

            if (filteredLogs.isEmpty()) {
                OrionGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Text(
                        text = "No audit events recorded for filter '$filter'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    filteredLogs.take(35).forEach { log ->
                        val accent = when {
                            log.eventType.contains("ERROR") || log.eventType.contains("FAIL") || log.eventType.contains("STOP") -> OrionStatusError
                            log.eventType.contains("VERIF") -> OrionStatusVerified
                            else -> OrionPrimaryCyan
                        }
                        OrionGlassPanel(
                            modifier = Modifier.fillMaxWidth(),
                            accentColor = accent,
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${log.componentName} • ${log.eventType}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = accent
                                )
                                Text(
                                    text = timeFmt.format(Date(log.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = log.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface
                            )
                            if (log.evidencePayload.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = log.evidencePayload.take(180),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
