package com.example.orion.frontend.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.orion.frontend.components.OrionBrandWordmark
import com.example.orion.frontend.components.OrionCard
import com.example.orion.frontend.components.OrionHairlineDivider
import com.example.orion.frontend.components.OrionIconContainer
import com.example.orion.frontend.components.OrionPrimaryButton
import com.example.orion.frontend.components.OrionSecondaryButton
import com.example.orion.frontend.state.OrionStatusTone
import com.example.orion.frontend.components.OrionStatusPill
import com.example.ui.components.OrionEmblemIcon
import com.example.ui.components.neumorphicInset
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionBrandChatGpt
import com.example.ui.theme.OrionBrandClaude
import com.example.ui.theme.OrionBrandGemini
import com.example.ui.theme.OrionMonoBodyStyle
import com.example.ui.theme.OrionMonoCaptionStyle
import kotlinx.coroutines.launch

@Composable
fun OrionOnboardingScreen(
    mcpEndpointUrl: String,
    onStartPairing: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { 4 })
    val neo = LocalOrionNeoColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 580.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Minimal futuristic top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    OrionEmblemIcon(size = 28.dp)
                    OrionBrandWordmark()
                }
                TextButton(
                    onClick = onComplete,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_skip_button")
                ) {
                    Text(
                        text = "Skip",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> OnboardingIntroPage()
                    1 -> OnboardingMcpPage()
                    2 -> OnboardingPermissionsPage()
                    else -> OnboardingPairingPage(
                        mcpEndpointUrl = mcpEndpointUrl,
                        onCopyUrl = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Orion MCP Endpoint", mcpEndpointUrl))
                            onCopyMessage(if (cm != null) "Copied MCP endpoint URL" else "Clipboard unavailable")
                        },
                        onStartPairing = onStartPairing,
                    )
                }
            }

            // Sculpted indicator & balanced button row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(4) { index ->
                        val active = pagerState.currentPage == index
                        val width by animateDpAsState(
                            targetValue = if (active) 32.dp else 10.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "onboarding_dot_width"
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(7.dp)
                                .width(width)
                                .then(
                                    if (active) {
                                        Modifier.neumorphicRaised(
                                            cornerRadius = 4.dp,
                                            elevation = 3.dp,
                                            surfaceTop = neo.primaryFill,
                                            surfaceBottom = neo.primaryFillBottom,
                                            glowColor = neo.accent
                                        )
                                    } else {
                                        Modifier.neumorphicInset(
                                            cornerRadius = 4.dp,
                                            depth = 2.dp
                                        )
                                    }
                                )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pagerState.currentPage > 0) {
                        OrionSecondaryButton(
                            text = "Back",
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "onboarding_back_button"
                        )
                    }
                    AnimatedContent(
                        targetState = pagerState.currentPage == 3,
                        modifier = Modifier.weight(if (pagerState.currentPage > 0) 1.55f else 1f),
                        label = "onboarding_cta"
                    ) { isLast ->
                        if (isLast) {
                            OrionPrimaryButton(
                                text = "Enter Orion",
                                icon = Icons.Rounded.CheckCircle,
                                onClick = onComplete,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "onboarding_finish_button"
                            )
                        } else {
                            OrionPrimaryButton(
                                text = "Continue",
                                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                                onClick = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "onboarding_next_button"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingIntroPage() {
    val neo = LocalOrionNeoColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(118.dp)
                .neumorphicRaised(
                    cornerRadius = 59.dp,
                    elevation = 10.dp,
                    isCircle = true,
                    glowColor = neo.accent
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .neumorphicInset(
                        cornerRadius = 43.dp,
                        isCircle = true,
                        depth = 4.dp,
                        accentBorder = neo.accent.copy(alpha = 0.42f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                OrionEmblemIcon(size = 54.dp)
            }
        }
        Spacer(modifier = Modifier.height(26.dp))
        Text(
            text = "Device Control for\nAI Assistants",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.5).sp,
                lineHeight = 31.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Connect ChatGPT, Gemini, and Claude to authorized Android actions through MCP.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        Spacer(modifier = Modifier.height(26.dp))
        OrionCard(contentPadding = PaddingValues(16.dp)) {
            OnboardingBullet(
                icon = Icons.Rounded.Hub,
                title = "Pure MCP bridge",
                body = "No built-in chatbot. Conversations stay in your official AI apps."
            )
            OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
            OnboardingBullet(
                icon = Icons.Rounded.Smartphone,
                title = "Native on-device engine",
                body = "Lightweight Kotlin execution layer — no desktop server required."
            )
        }
    }
}

@Composable
private fun OnboardingMcpPage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Connect via MCP",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Authenticated Streamable HTTP with OAuth 2.1 or local Bearer tokens.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        OrionCard(contentPadding = PaddingValues(16.dp)) {
            AssistantArchitectureRow("GPT", "ChatGPT", "Remote MCP connector (OAuth 2.1)", OrionBrandChatGpt)
            OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
            AssistantArchitectureRow("G", "Gemini", "CLI & remote MCP integration", OrionBrandGemini)
            OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
            AssistantArchitectureRow("C", "Claude", "Remote MCP tool workflows", OrionBrandClaude)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .neumorphicInset(cornerRadius = 15.dp, depth = 3.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Client → OAuth 2.1 / MCP → Orion → Android",
                style = OrionMonoCaptionStyle,
                color = LocalOrionNeoColors.current.accent,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun OnboardingPermissionsPage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "You Stay in Control",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Every capability is opt-in and can be paused or halted instantly.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        OrionCard(contentPadding = PaddingValues(16.dp)) {
            OnboardingBullet(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility (Optional)",
                body = "Password fields, banking apps, and Orion approvals stay blocked."
            )
            OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
            OnboardingBullet(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notifications & HUD",
                body = "Shows live foreground status and quick Stop / Approval controls."
            )
            OrionHairlineDivider(modifier = Modifier.padding(vertical = 12.dp))
            OnboardingBullet(
                icon = Icons.Rounded.Lock,
                title = "Scoped File Access",
                body = "Zero broad storage scans. Uses Android's native picker only."
            )
        }
    }
}

@Composable
private fun OnboardingPairingPage(
    mcpEndpointUrl: String,
    onCopyUrl: () -> Unit,
    onStartPairing: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        OrionStatusPill(label = "Public HTTPS MCP", tone = OrionStatusTone.VERIFIED)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Ready to Pair",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Orion stays linked outbound to your public HTTPS MCP server — never local phone ports.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        OrionCard(contentPadding = PaddingValues(16.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .neumorphicInset(cornerRadius = 15.dp, depth = 3.dp)
                    .padding(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrionIconContainer(
                        icon = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        size = 38.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PUBLIC ENDPOINT",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = mcpEndpointUrl.ifBlank { "Set your public https:// MCP URL next" },
                            style = OrionMonoBodyStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (mcpEndpointUrl.isNotBlank()) {
                    OrionSecondaryButton(
                        text = "Copy URL",
                        icon = Icons.Rounded.ContentCopy,
                        onClick = onCopyUrl,
                        modifier = Modifier.weight(1f),
                        testTag = "onboarding_copy_url_button"
                    )
                }
                OrionSecondaryButton(
                    text = if (mcpEndpointUrl.isNotBlank()) "Open Pairing" else "Set Public URL",
                    icon = Icons.Rounded.Shield,
                    onClick = onStartPairing,
                    modifier = Modifier.weight(1f),
                    testTag = "onboarding_open_pairing_button"
                )
            }
        }
    }
}

@Composable
private fun OnboardingBullet(
    icon: ImageVector,
    title: String,
    body: String,
) {
    val neo = LocalOrionNeoColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OrionIconContainer(
            icon = icon,
            contentDescription = null,
            tint = neo.accent,
            size = 38.dp
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AssistantArchitectureRow(
    badge: String,
    name: String,
    detail: String,
    tint: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .neumorphicInset(
                    cornerRadius = 12.dp,
                    depth = 3.dp,
                    accentBorder = tint.copy(alpha = 0.45f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = tint
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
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
