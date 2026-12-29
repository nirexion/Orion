package com.example.orion.frontend.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionCompactEmptyStrip
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionInlineStateBanner
import com.example.orion.frontend.components.OrionPrimaryButton
import com.example.orion.frontend.components.OrionScreenHeader
import com.example.orion.frontend.components.OrionSecondaryButton
import com.example.orion.frontend.components.OrionSectionHeader
import com.example.orion.frontend.components.OrionStatusPill
import com.example.orion.frontend.state.AssistantConnectionState
import com.example.orion.frontend.state.AssistantConnectionSummary
import com.example.orion.frontend.state.OrionProviderCompatibilitySpec
import com.example.orion.frontend.state.OrionProviderRegistry
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.frontend.state.ProviderCompatibilityLevel
import com.example.orion.frontend.state.formatRelativeTime
import com.example.orion.mcp.ConnectedMcpClientSnapshot
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.ui.AiConnectorTarget
import com.example.ui.components.OrionNeoIconButton
import com.example.ui.components.neumorphicInset
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionBrandChatGpt
import com.example.ui.theme.OrionBrandClaude
import com.example.ui.theme.OrionBrandGemini
import com.example.ui.theme.OrionMonoBodyStyle
import com.example.ui.theme.OrionMonoCaptionStyle

@Composable
fun OrionAiConnectionsScreen(
    mcpState: McpServerRuntimeState,
    assistants: List<AssistantConnectionSummary>,
    isRunningSelfTest: Boolean = false,
    selfTestResult: String? = null,
    isProbingExternal: Boolean = false,
    externalProbeResult: String? = null,
    onRunSelfTest: () -> Unit = {},
    onOpenConnectorSetup: (AiConnectorTarget) -> Unit,
    onOpenMcpSettings: () -> Unit,
    onOpenInspector: () -> Unit,
    onRevokeSession: (String) -> Unit = {},
    onRevokeLocalSessions: () -> Unit,
    onRotatePairingToken: () -> Unit,
    onCopyMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val neo = LocalOrionNeoColors.current
    val hasActiveSessions = mcpState.oauthActiveTokensCount > 0 || mcpState.connectedClients.isNotEmpty()

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopyMessage(if (cm != null) "Copied $label" else "Clipboard unavailable")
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
                title = "Connections",
                subtitle = "External AI clients · MCP",
                actions = {
                    OrionNeoIconButton(
                        icon = Icons.Rounded.Settings,
                        contentDescription = "Configure MCP Server URL",
                        onClick = onOpenMcpSettings,
                        testTag = "connections_mcp_settings_button"
                    )
                }
            )
        }

        // Streamlined Endpoint Console Card
        item {
            OrionCard(contentPadding = PaddingValues(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PUBLIC MCP ENDPOINT",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OrionStatusPill(
                        label = when {
                            !mcpState.hasPublicGateway -> "URL Required"
                            mcpState.isPublicBridgeLive -> "Live Public"
                            mcpState.publicBridgeStatus == com.example.orion.mcp.PublicBridgeStatus.CONNECTING -> "Connecting"
                            else -> "Reconnecting"
                        },
                        tone = if (mcpState.isPublicBridgeLive) OrionStatusTone.VERIFIED else OrionStatusTone.WARNING,
                        pulsing = mcpState.isPublicBridgeLive && !mcpState.isPaused
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neumorphicInset(cornerRadius = 14.dp, depth = 3.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (mcpState.hasPublicGateway) {
                                mcpState.publicMcpEndpoint
                            } else {
                                "No public HTTPS MCP server configured yet"
                            },
                            style = OrionMonoBodyStyle.copy(fontWeight = FontWeight.Medium),
                            color = if (mcpState.isPublicBridgeLive) neo.accent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "External AI clients connect via HTTPS — never local phone ports",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (mcpState.hasPublicGateway) {
                        OrionPrimaryButton(
                            text = "Copy URL",
                            icon = Icons.Rounded.ContentCopy,
                            onClick = { copyText("Public MCP Endpoint URL", mcpState.publicMcpEndpoint) },
                            modifier = Modifier.weight(1f),
                            testTag = "connections_copy_url_button"
                        )
                    } else {
                        OrionPrimaryButton(
                            text = "Set Public URL",
                            icon = Icons.Rounded.Hub,
                            onClick = onOpenMcpSettings,
                            modifier = Modifier.weight(1f),
                            testTag = "connections_set_url_button"
                        )
                    }
                    OrionSecondaryButton(
                        text = if (isRunningSelfTest) "Checking…" else "Verify",
                        icon = Icons.Rounded.VerifiedUser,
                        onClick = onRunSelfTest,
                        enabled = !isRunningSelfTest && !isProbingExternal,
                        modifier = Modifier.weight(1f),
                        testTag = "connections_verify_endpoint_button"
                    )
                }

                Spacer(modifier = Modifier.height(9.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionSecondaryButton(
                        text = "Rotate Token",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRotatePairingToken,
                        modifier = Modifier.weight(1f),
                        testTag = "connections_rotate_token_button"
                    )
                    OrionSecondaryButton(
                        text = "Inspector",
                        icon = Icons.Rounded.Terminal,
                        onClick = onOpenInspector,
                        modifier = Modifier.weight(1f),
                        testTag = "connections_inspector_button"
                    )
                }

                if (hasActiveSessions) {
                    Spacer(modifier = Modifier.height(9.dp))
                    OrionSecondaryButton(
                        text = "Disconnect All Sessions",
                        icon = Icons.Rounded.LinkOff,
                        onClick = onRevokeLocalSessions,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "connections_disconnect_all_button"
                    )
                }

                if (isRunningSelfTest || isProbingExternal) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OrionInlineStateBanner(
                        message = if (isRunningSelfTest) "Running live MCP check…" else "Checking reachability…",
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
                } else if (!externalProbeResult.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val ok = !externalProbeResult.contains("failed", ignoreCase = true)
                    OrionInlineStateBanner(
                        message = externalProbeResult,
                        tone = if (ok) OrionStatusTone.VERIFIED else OrionStatusTone.ERROR
                    )
                }
            }
        }

        // Active Client Sessions
        item {
            OrionSectionHeader(title = "Active Sessions (${mcpState.connectedClients.size})")
        }
        if (mcpState.connectedClients.isEmpty()) {
            item {
                OrionCompactEmptyStrip(
                    icon = Icons.Rounded.Hub,
                    message = "No paired AI sessions active right now."
                )
            }
        } else {
            items(mcpState.connectedClients, key = { it.sessionId }) { session ->
                ActiveClientSessionCard(
                    session = session,
                    onRevoke = { onRevokeSession(session.sessionId) }
                )
            }
        }

        item {
            OrionSectionHeader(title = "Supported Providers")
        }

        items(assistants, key = { it.id }) { assistant ->
            val target = when (assistant.id) {
                "chatgpt" -> AiConnectorTarget.CHATGPT
                "gemini" -> AiConnectorTarget.GEMINI
                "claude" -> AiConnectorTarget.CLAUDE
                else -> null
            }
            val (badge, tint) = when (assistant.id) {
                "chatgpt" -> "GPT" to OrionBrandChatGpt
                "gemini" -> "G" to OrionBrandGemini
                "claude" -> "C" to OrionBrandClaude
                else -> "MCP" to neo.accent
            }
            val registrySpec = OrionProviderRegistry.byId(assistant.id)
            AssistantConnectionCard(
                assistant = assistant,
                registrySpec = registrySpec,
                badge = badge,
                brandTint = tint,
                endpointUrl = mcpState.effectiveConnectorUrl,
                onOpenSetup = { if (target != null) onOpenConnectorSetup(target) else onOpenMcpSettings() },
                onCopyEndpoint = { copyText("${assistant.name} MCP URL", mcpState.effectiveConnectorUrl) },
                onDisconnect = {
                    if (assistant.activeSessionCount > 0) {
                        onRevokeLocalSessions()
                    }
                }
            )
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun ActiveClientSessionCard(
    session: ConnectedMcpClientSnapshot,
    onRevoke: () -> Unit,
) {
    OrionCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = session.clientName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${session.authMode} · ${session.requestCount} req · ${formatRelativeTime(session.lastSeenAtMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "id:${session.sessionId.take(10)}",
                    style = OrionMonoCaptionStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
            }
            OrionNeoIconButton(
                icon = Icons.Rounded.LinkOff,
                contentDescription = "Revoke ${session.clientName}",
                onClick = onRevoke,
                testTag = "revoke_session_${session.sessionId.take(8)}"
            )
        }
    }
}

@Composable
private fun AssistantConnectionCard(
    assistant: AssistantConnectionSummary,
    registrySpec: OrionProviderCompatibilitySpec?,
    badge: String,
    brandTint: Color,
    endpointUrl: String,
    onOpenSetup: () -> Unit,
    onCopyEndpoint: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    val (statusLabel, statusTone) = when (assistant.state) {
        AssistantConnectionState.CONNECTED -> "Live (${assistant.activeSessionCount})" to OrionStatusTone.VERIFIED
        AssistantConnectionState.GRANTED_STANDBY -> "Paired" to OrionStatusTone.WARNING
        AssistantConnectionState.NOT_CONNECTED -> "Offline" to OrionStatusTone.NEUTRAL
    }

    val compatTone = when (registrySpec?.compatibilityLevel) {
        ProviderCompatibilityLevel.VERIFIED_SDK -> OrionStatusTone.VERIFIED
        ProviderCompatibilityLevel.PROTOCOL_TESTED -> OrionStatusTone.WARNING
        ProviderCompatibilityLevel.REQUIRES_PUBLIC_HTTPS -> OrionStatusTone.WARNING
        ProviderCompatibilityLevel.MOBILE_LIMITED -> OrionStatusTone.ERROR
        null -> OrionStatusTone.NEUTRAL
    }

    val instructions = registrySpec?.connectionInstructions ?: listOf(
        "Use any client implementing Streamable HTTP MCP (JSON-RPC 2.0).",
        "Point it to $endpointUrl with OAuth 2.1 PKCE discovery or Bearer token auth.",
        "Review requested T2 device actions in Security Center."
    )

    OrionCard(contentPadding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .neumorphicInset(
                        cornerRadius = 14.dp,
                        depth = 3.dp,
                        accentBorder = brandTint.copy(alpha = 0.45f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = brandTint
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = registrySpec?.providerName ?: assistant.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = registrySpec?.clientHost ?: assistant.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("toggle_instructions_${assistant.id}")
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Hide details" else "Show details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrionStatusPill(
                label = statusLabel,
                tone = statusTone,
                pulsing = assistant.state == AssistantConnectionState.CONNECTED
            )
            if (registrySpec != null) {
                OrionStatusPill(
                    label = registrySpec.compatibilityLevel.badgeLabel,
                    tone = compatTone
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrionHairlineDivider()
                if (registrySpec != null) {
                    Text(
                        text = "Transport: ${registrySpec.supportedTransports.joinToString(", ")}",
                        style = OrionMonoCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OrionInlineStateBanner(
                        message = registrySpec.consumerMobileNote,
                        tone = OrionStatusTone.WARNING
                    )
                    registrySpec.surfaces.forEach { surf ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (surf.supported) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                                contentDescription = if (surf.supported) "Supported" else "Not directly supported",
                                tint = if (surf.supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp).size(15.dp)
                            )
                            Text(
                                text = "${surf.label}: ${surf.note}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    text = "Setup",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                instructions.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrionPrimaryButton(
                text = if (assistant.id == "other") "Configure" else "Pair Guide",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                onClick = onOpenSetup,
                modifier = Modifier.weight(1.1f),
                testTag = "pair_${assistant.id}_button"
            )
            OrionSecondaryButton(
                text = "Copy URL",
                icon = Icons.Rounded.ContentCopy,
                onClick = onCopyEndpoint,
                modifier = Modifier.weight(1f),
                testTag = "copy_${assistant.id}_url_button"
            )
        }
        if (assistant.activeSessionCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            OrionSecondaryButton(
                text = "Unpair ${assistant.name}",
                icon = Icons.Rounded.LinkOff,
                onClick = onDisconnect,
                modifier = Modifier.fillMaxWidth(),
                testTag = "disconnect_${assistant.id}_button"
            )
        }
    }
}
