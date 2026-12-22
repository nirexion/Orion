package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionBrandChatGpt
import com.example.ui.theme.OrionBrandClaude
import com.example.ui.theme.OrionBrandGemini
import com.example.ui.theme.OrionGlassBorderBottom
import com.example.ui.theme.OrionGlassBorderBright
import com.example.ui.theme.OrionGlassBorderMid
import com.example.ui.theme.OrionGlassFillBottom
import com.example.ui.theme.OrionGlassFillMid
import com.example.ui.theme.OrionGlassFillTop
import com.example.ui.theme.OrionLightGlassBorderBottom
import com.example.ui.theme.OrionLightGlassBorderBright
import com.example.ui.theme.OrionLightGlassBorderMid
import com.example.ui.theme.OrionLightGlassFillBottom
import com.example.ui.theme.OrionLightGlassFillMid
import com.example.ui.theme.OrionLightGlassFillTop
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class OrionOrbState(val label: String) {
    IDLE("Ready"),
    LISTENING("Listening"),
    THINKING("Processing"),
    EXECUTING_FLASH("Running"),
    EXECUTING_PRO("Executing"),
    SPEAKING("Active"),
    WARNING("Approval needed")
}

/**
 * Quiet, architectural Liquid-Glass backdrop.
 * Deep smoked obsidian with whisper-soft moving pearl/silver light pools in Dark Mode,
 * and frosted architectural alabaster with delicate cool sheen in Light Mode.
 * Zero neon cyan/purple clichés.
 */
@Composable
fun OrionCosmicBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current

    val infinite = rememberInfiniteTransition(label = "liquid_pearl_backdrop")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pearl_phase"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (isDark) {
                    Brush.verticalGradient(
                        listOf(Color(0xFF0A0B0E), Color(0xFF0D0F14), Color(0xFF08090C))
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(Color(0xFFF6F7F9), Color(0xFFEEF0F4), Color(0xFFF3F4F6))
                    )
                }
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val dx = cos(phase) * (w * 0.05f)
            val dy = sin(phase) * (h * 0.03f)

            if (isDark) {
                // Soft silver-pearl ambient overhead studio light
                val c1 = Offset(w * 0.50f + dx, -h * 0.06f + dy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF2B3242).copy(alpha = 0.52f),
                            Color(0xFF1A1F2B).copy(alpha = 0.20f),
                            Color.Transparent
                        ),
                        center = c1,
                        radius = w * 1.15f
                    ),
                    radius = w * 1.15f,
                    center = c1
                )

                // Whisper-subtle lower-right warm graphite counter-light
                val c2 = Offset(w * 0.90f - dx, h * 0.88f - dy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF232833).copy(alpha = 0.40f),
                            Color.Transparent
                        ),
                        center = c2,
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = c2
                )
            } else {
                val c1 = Offset(w * 0.20f + dx, h * 0.08f + dy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.92f),
                            Color(0xFFE1E6EE).copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = c1,
                        radius = w * 0.95f
                    ),
                    radius = w * 0.95f,
                    center = c1
                )
                val c2 = Offset(w * 0.85f - dx, h * 0.82f - dy)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFDCE2EC).copy(alpha = 0.45f),
                            Color.Transparent
                        ),
                        center = c2,
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = c2
                )
            }
        }

        content()
    }
}

/**
 * Minimal machined geometric emblem mark — replaces cheesy AI nebula logo art.
 */
@Composable
fun OrionEmblemIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
    glowColor: Color = OrionStatusVerified
) {
    val isDark = LocalOrionIsDark.current
    val ringColor = if (isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.14f)
    val coreFill = if (isDark) Color(0xFF161920) else Color.White

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(coreFill)
            .border(width = 1.dp, color = ringColor, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val stroke = 1.6.dp.toPx()
            drawCircle(
                color = if (isDark) Color.White.copy(alpha = 0.88f) else Color(0xFF0D0F14),
                radius = this.size.minDimension * 0.26f,
                center = c,
                style = Stroke(width = stroke)
            )
            drawCircle(
                color = glowColor,
                radius = this.size.minDimension * 0.085f,
                center = Offset(c.x + this.size.minDimension * 0.20f, c.y - this.size.minDimension * 0.20f)
            )
        }
    }
}

/**
 * Precision Machined Liquid-Glass Power Dial.
 * Replaces the cartoonish sci-fi planet orb with a hardware-inspired Control Center button:
 * concentric smoked-glass bezel, hairline active arc, and tactile spring press.
 */
@Composable
fun OrionEnergyOrb(
    state: OrionOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 124.dp,
    onClick: (() -> Unit)? = null
) {
    val isDark = LocalOrionIsDark.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "dial_press_scale"
    )

    val isActive = state != OrionOrbState.IDLE
    val indicatorColor by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.IDLE -> if (isDark) Color.White.copy(alpha = 0.35f) else Color(0xFF9AA2B1)
            OrionOrbState.WARNING -> OrionStatusWarning
            OrionOrbState.LISTENING,
            OrionOrbState.THINKING,
            OrionOrbState.EXECUTING_FLASH,
            OrionOrbState.EXECUTING_PRO,
            OrionOrbState.SPEAKING -> OrionStatusVerified
        },
        animationSpec = tween(320),
        label = "dial_status_color"
    )

    val infinite = rememberInfiniteTransition(label = "dial_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dial_pulse_alpha"
    )

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .semantics { contentDescription = "Bridge power control: ${state.label}" }
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(color = indicatorColor.copy(alpha = 0.25f)),
                            role = Role.Button,
                            onClick = onClick
                        )
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        // Outer recessed hairline bezel & subtle live breathing halo
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f

            if (isActive) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            indicatorColor.copy(alpha = pulse * 0.55f),
                            Color.Transparent
                        ),
                        center = c,
                        radius = r
                    ),
                    radius = r,
                    center = c
                )
            }

            // Outer precision bezel ring
            drawCircle(
                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
                radius = r * 0.90f,
                center = c,
                style = Stroke(width = 1.dp.toPx())
            )

            // Thin semantic status ring when active
            if (isActive) {
                drawCircle(
                    color = indicatorColor.copy(alpha = 0.72f),
                    radius = r * 0.90f,
                    center = c,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }

        // Inner sculpted smoked-glass tactile cap
        Box(
            modifier = Modifier
                .size(size * 0.72f)
                .shadow(
                    elevation = if (isDark) 18.dp else 10.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.55f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.14f)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color(0xFF23262F), Color(0xFF13151B))
                        } else {
                            listOf(Color.White, Color(0xFFECEEF3))
                        }
                    )
                )
                .border(
                    width = 0.9.dp,
                    brush = Brush.verticalGradient(
                        if (isDark) {
                            listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))
                        } else {
                            listOf(Color.White, Color.Black.copy(alpha = 0.10f))
                        }
                    ),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = if (isActive) "Bridge active" else "Start bridge",
                tint = if (isActive) indicatorColor else (if (isDark) Color.White.copy(alpha = 0.85f) else Color(0xFF111318)),
                modifier = Modifier.size(size * 0.28f)
            )
        }
    }
}

/**
 * Refined Architectural Smoked Liquid Glass Surface.
 * Ultra-subtle translucent fill, hairline directional rim, crisp top reflection line,
 * and calm depth without neon borders or AI-template glow.
 */
@Composable
fun OrionGlassPanel(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    accentColor: Color = OrionStatusVerified,
    cornerRadius: Dp = 20.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.988f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f),
        label = "panel_press_scale"
    )

    val fillBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(OrionGlassFillTop, OrionGlassFillMid, OrionGlassFillBottom)
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(OrionLightGlassFillTop, OrionLightGlassFillMid, OrionLightGlassFillBottom)
            )
        }
    }

    val borderBrush = remember(isDark, isHighlighted, accentColor) {
        if (isHighlighted && accentColor != OrionStatusVerified && accentColor != Color(0xFFE4E7EE)) {
            Brush.verticalGradient(
                colors = listOf(accentColor.copy(alpha = 0.55f), accentColor.copy(alpha = 0.20f))
            )
        } else if (isHighlighted && isDark) {
            Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.12f))
            )
        } else if (isDark) {
            Brush.verticalGradient(
                colors = listOf(OrionGlassBorderBright, OrionGlassBorderMid, OrionGlassBorderBottom)
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(OrionLightGlassBorderBright, OrionLightGlassBorderMid, OrionLightGlassBorderBottom)
            )
        }
    }

    Column(
        modifier = modifier
            .scale(scale)
            .shadow(
                elevation = if (isDark) 4.dp else 6.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.32f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.38f else 0.08f)
            )
            .clip(shape)
            .background(fillBrush)
            .drawWithCache {
                val radiusPx = cornerRadius.toPx()
                val topLineBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (isDark) 0.26f else 0.95f),
                        Color.Transparent
                    )
                )
                onDrawWithContent {
                    drawContent()
                    drawLine(
                        brush = topLineBrush,
                        start = Offset(radiusPx * 0.6f, 0.75.dp.toPx()),
                        end = Offset(size.width - radiusPx * 0.6f, 0.75.dp.toPx()),
                        strokeWidth = 0.75.dp.toPx()
                    )
                }
            }
            .border(width = 0.75.dp, brush = borderBrush, shape = shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)),
                        role = Role.Button,
                        onClick = onClick
                    )
                } else Modifier
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * High-Craft Primary Action Button.
 * Monochrome crisp white pill with obsidian ink in Dark Mode (like Apple / Linear / Vercel),
 * obsidian ink with crisp white text in Light Mode. Supports surgical semantic fills (e.g. STOP/Approve).
 */
@Composable
fun OrionLiquidButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentStart: Color = Color.Unspecified,
    accentEnd: Color = Color.Unspecified,
    cornerRadius: Dp = 14.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val useSemantic = accentStart != Color.Unspecified &&
        accentEnd != Color.Unspecified &&
        accentStart != Color(0xFFFFFFFF)

    val bgColor = when {
        useSemantic -> accentEnd
        isDark -> Color(0xFFF4F5F7)
        else -> Color(0xFF0E1015)
    }
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.972f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.76f),
        label = "primary_btn_scale"
    )

    Row(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = if (useSemantic || !isDark) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.14f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val textColor = when {
            useSemantic -> Color.White
            isDark -> Color(0xFF0A0B0E)
            else -> Color.White
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides textColor
        ) {
            content()
        }
    }
}

/**
 * Quiet Smoked-Glass Secondary Action Button (48.dp min target).
 */
@Composable
fun OrionLiquidSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = Color.Unspecified,
    cornerRadius: Dp = 14.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.972f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.76f),
        label = "sec_btn_scale"
    )

    val isSemanticBorder = accentColor == OrionStatusError || accentColor == OrionStatusWarning || accentColor == OrionStatusVerified
    val bg = when {
        isSemanticBorder -> accentColor.copy(alpha = if (isDark) 0.12f else 0.08f)
        isDark -> Color.White.copy(alpha = 0.07f)
        else -> Color.Black.copy(alpha = 0.04f)
    }
    val border = when {
        isSemanticBorder -> accentColor.copy(alpha = 0.36f)
        isDark -> Color.White.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.11f)
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .background(bg)
            .border(width = 0.75.dp, color = border, shape = shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * Razor-thin architectural hairline divider.
 */
@Composable
fun OrionGlassDivider(modifier: Modifier = Modifier) {
    val isDark = LocalOrionIsDark.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(0.75.dp)
            .background(
                if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)
            )
    )
}

@Composable
fun OrionStatusBadge(
    text: String,
    color: Color = OrionStatusVerified,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val isNeutral = color == Color(0xFFE4E7EE) || color == Color(0xFF9AA2B1) || color == Color(0xFF5A6270)
    val bg = if (isNeutral) {
        if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f)
    } else {
        color.copy(alpha = if (isDark) 0.14f else 0.10f)
    }
    val stroke = if (isNeutral) {
        if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.09f)
    } else {
        color.copy(alpha = 0.30f)
    }
    val labelColor = if (isNeutral) MaterialTheme.colorScheme.onSurfaceVariant else color

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(width = 0.75.dp, color = stroke, shape = RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isNeutral) labelColor.copy(alpha = 0.65f) else color)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OrionCapabilityChip(
    label: String,
    enabled: Boolean = true,
    accentColor: Color = OrionStatusVerified
) {
    val isDark = LocalOrionIsDark.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f),
        border = BorderStroke(
            width = 0.75.dp,
            color = if (enabled) accentColor.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

/**
 * Understated monochrome smoked-glass icon container.
 */
@Composable
fun OrionIconGlassTile(
    icon: ImageVector,
    tint: Color = Color(0xFFE4E7EE),
    size: Dp = 36.dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val shape = RoundedCornerShape(cornerRadius)
    val isSemantic = tint == OrionStatusVerified || tint == OrionStatusWarning || tint == OrionStatusError
    val iconTint = if (isSemantic) tint else (if (isDark) Color(0xFFE5E7EB) else Color(0xFF1F242E))

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (isSemantic) tint.copy(alpha = if (isDark) 0.14f else 0.10f)
                else if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f)
            )
            .border(
                width = 0.75.dp,
                color = if (isSemantic) tint.copy(alpha = 0.28f)
                else if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.08f),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.50f)
        )
    }
}

/**
 * Thin precision circular metric gauge (monochrome track + emerald arc).
 */
@Composable
fun OrionCircularProgressRing(
    progress: Float,
    size: Dp = 68.dp,
    strokeWidth: Dp = 4.5.dp,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "progress_ring_anim"
    )
    val trackColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val percent = (animatedProgress * 100).toInt()

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = OrionStatusVerified,
                startAngle = -90f,
                sweepAngle = animatedProgress * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$percent%",
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Clean minimal assistant badge (subtle smoked circle + authentic brand mark).
 */
@Composable
fun OrionAssistantBadge(
    name: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val isDark = LocalOrionIsDark.current
    val key = name.lowercase()
    val (accent, badgeIcon, label) = when {
        key.contains("chatgpt") || key.contains("openai") -> Triple(OrionBrandChatGpt, null, "G")
        key.contains("claude") || key.contains("anthropic") -> Triple(OrionBrandClaude, Icons.Rounded.Psychology, null)
        key.contains("gemini") || key.contains("google") -> Triple(OrionBrandGemini, Icons.Rounded.AutoAwesome, null)
        key.contains("spike") -> Triple(if (isDark) Color(0xFFE5E7EB) else Color(0xFF1F242E), Icons.Rounded.Memory, null)
        else -> Triple(if (isDark) Color(0xFFE5E7EB) else Color(0xFF1F242E), Icons.Rounded.SmartToy, null)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)
            )
            .border(
                width = 0.75.dp,
                color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.09f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (badgeIcon != null) {
            Icon(
                imageVector = badgeIcon,
                contentDescription = "$name icon",
                tint = accent,
                modifier = Modifier.size(size * 0.50f)
            )
        } else {
            Text(
                text = label.orEmpty(),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp
                ),
                color = accent,
                modifier = Modifier.semantics { contentDescription = "$name icon" }
            )
        }
    }
}
