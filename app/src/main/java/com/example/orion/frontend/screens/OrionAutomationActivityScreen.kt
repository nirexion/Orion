package com.example.orion.frontend.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionEmptyState
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionIconContainer
import com.example.orion.frontend.components.OrionInlineStateBanner
import com.example.orion.frontend.components.OrionScreenHeader
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.components.OrionStatusPill
import com.example.orion.frontend.components.statusToneColor
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.frontend.state.UnifiedActivityEntry
import com.example.orion.frontend.state.formatRelativeTime
import com.example.orion.frontend.state.formatTimestamp
import com.example.orion.mcp.McpWireLogEntry
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.components.OrionNeoSegmentedChip
import com.example.ui.components.neumorphicInset
import com.example.ui.theme.OrionMonoCaptionStyle

private val ActivityFilters = listOf(
    "ALL" to "All",
    "VERIFIED" to "Verified",
    "APPROVAL" to "Approval",
    "BLOCKED" to "Blocked",
    "ERROR" to "Error",
)

@Composable
fun OrionAutomationActivityScreen(
    entries: List<UnifiedActivityEntry>,
    wireLogs: List<McpWireLogEntry> = emptyList(),
    onClearLocalLogs: () -> Unit,
    onOpenInspector: () -> Unit,
) {
    var activeTab by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableStateOf("ALL") }

    val filtered = remember(entries, selectedFilter) {
        if (selectedFilter == "ALL") entries
        else entries.filter { it.status.equals(selectedFilter, ignoreCase = true) }
    }
    val errorCount = remember(entries) {
        entries.count { it.status == "ERROR" || it.status == "BLOCKED" }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OrionScreenHeader(
                title = "Activity",
                subtitle = "Execution & wire telemetry",
                actions = {
                    OrionNeoIconButton(
                        icon = Icons.Rounded.Terminal,
                        contentDescription = "Open MCP Inspector",
                        onClick = onOpenInspector,
                        testTag = "activity_inspector_button"
                    )
                    if (wireLogs.isNotEmpty()) {
                        OrionNeoIconButton(
                            icon = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear local wire logs",
                            onClick = onClearLocalLogs,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            testTag = "activity_clear_logs_button"
                        )
                    }
                }
            )
        }

        // Clean non-truncating segmented switcher
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicInset(cornerRadius = 17.dp, depth = 3.dp)
                    .padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0 to "Operations", 1 to "Wire Logs").forEach { (idx, label) ->
                    OrionNeoSegmentedChip(
                        label = label,
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        modifier = Modifier.weight(1f),
                        testTag = "activity_tab_$idx"
                    )
                }
            }
        }

        if (activeTab == 0) {
            if (errorCount > 0) {
                item {
                    OrionInlineStateBanner(
                        message = "$errorCount blocked or failed operation(s) in this session.",
                        tone = OrionStatusTone.ERROR
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActivityFilters.forEach { (key, label) ->
                        OrionNeoSegmentedChip(
                            label = label,
                            selected = selectedFilter == key,
                            onClick = { selectedFilter = key },
                            testTag = "activity_filter_${key.lowercase()}"
                        )
                    }
                }
            }

            item {
                OrionSectionHeader(title = "Operations (${filtered.size})")
            }

            if (filtered.isEmpty()) {
                item {
                    OrionEmptyState(
                        icon = Icons.Rounded.History,
                        title = if (selectedFilter == "ALL") "No operations yet" else "No matching entries",
                        message = if (selectedFilter == "ALL") {
                            "Authorized MCP tool calls appear here in memory."
                        } else {
                            "Switch filter to All to view every operation."
                        },
                        actionLabel = if (selectedFilter == "ALL") "Open Inspector" else "Show All",
                        onAction = {
                            if (selectedFilter == "ALL") onOpenInspector() else selectedFilter = "ALL"
                        },
                        actionTag = "activity_empty_action_button"
                    )
                }
            } else {
                items(filtered, key = { it.id }) { entry ->
                    ActivityOperationCard(entry = entry)
                }
            }
        } else {
            item {
                OrionSectionHeader(title = "Wire Logs (${wireLogs.size})")
            }
            if (wireLogs.isEmpty()) {
                item {
                    OrionEmptyState(
                        icon = Icons.Rounded.Http,
                        title = "No wire logs yet",
                        message = "HTTP methods, paths, status codes, and latency appear here.",
                        actionLabel = "Open Inspector",
                        onAction = onOpenInspector,
                        actionTag = "activity_wire_empty_inspector_button"
                    )
                }
            } else {
                items(wireLogs, key = { it.id }) { log ->
                    WireLogCard(log = log)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun WireLogCard(log: McpWireLogEntry) {
    val tone = when {
        log.statusCode in 200..299 -> OrionStatusTone.VERIFIED
        log.statusCode in 400..499 -> OrionStatusTone.WARNING
        log.statusCode >= 500 -> OrionStatusTone.ERROR
        else -> OrionStatusTone.NEUTRAL
    }
    OrionCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrionStatusPill(label = "${log.httpMethod} ${log.statusCode}", tone = tone)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.path,
                    style = OrionMonoCaptionStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${log.clientName} · ${log.latencyMs}ms · ${formatRelativeTime(log.timestampMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (log.summary.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = log.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActivityOperationCard(entry: UnifiedActivityEntry) {
    var expanded by remember { mutableStateOf(false) }

    val tone = when (entry.status) {
        "VERIFIED" -> OrionStatusTone.VERIFIED
        "APPROVAL" -> OrionStatusTone.WARNING
        "BLOCKED", "ERROR" -> OrionStatusTone.ERROR
        else -> OrionStatusTone.NEUTRAL
    }

    OrionCard(
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.clickable { expanded = !expanded }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OrionIconContainer(
                icon = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = statusToneColor(tone),
                size = 38.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.toolName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${entry.clientName} · ${formatRelativeTime(entry.timestampMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OrionStatusPill(label = entry.status, tone = tone)
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse details" else "Expand details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OrionHairlineDivider()
                DetailRow("Client", entry.clientName)
                DetailRow("Source", "${entry.source} · ${entry.tier}")
                DetailRow("Time", formatTimestamp(entry.timestampMs))
                if (entry.durationMs != null) {
                    DetailRow("Latency", "${entry.durationMs} ms")
                }
                if (entry.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = OrionMonoCaptionStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
