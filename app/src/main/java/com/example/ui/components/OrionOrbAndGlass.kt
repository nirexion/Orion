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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionBrandChatGpt
import com.example.ui.theme.OrionBrandClaude
import com.example.ui.theme.OrionBrandGemini
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusErrorLight
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusVerifiedLight
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionStatusWarningLight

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
 * Quiet Matte Futuristic Neumorphic Studio Canvas.
 * Subtle diagonal studio light plus faint cyan corner radiance matching the top-left light source.
 */
@Composable
fun OrionCosmicBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val neo = LocalOrionNeoColors.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(neo.canvas)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val maxDim = size.maxDimension.coerceAtLeast(1f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        neo.lightShadow.copy(alpha = if (neo.isDark) 0.16f else 0.34f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.08f, size.height * 0.04f),
                    radius = (maxDim * 0.85f).coerceAtLeast(1f)
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        neo.accent.copy(alpha = if (neo.isDark) 0.055f else 0.045f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.12f),
                    radius = (maxDim * 0.56f).coerceAtLeast(1f)
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        neo.darkShadow.copy(alpha = if (neo.isDark) 0.22f else 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.92f, size.height * 0.96f),
                    radius = (maxDim * 0.72f).coerceAtLeast(1f)
                )
            )
        }
        content()
    }
}

/**
 * Sculpted circular Neumorphic emblem medallion with precision orbit ring & luminous LED dot.
 */
@Composable
fun OrionEmblemIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
    glowColor: Color = Color.Unspecified
) {
    val neo = LocalOrionNeoColors.current
    val resolvedGlow = if (glowColor == Color.Unspecified) neo.accent else glowColor
    val ink = if (neo.isDark) Color(0xFFF1F5F9) else Color(0xFF141B29)

    Box(
        modifier = modifier
            .size(size)
            .neumorphicRaised(
                cornerRadius = size / 2,
                elevation = (size * 0.12f).coerceIn(3.dp, 8.dp),
                isCircle = true
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (this.size.width <= 0f || this.size.height <= 0f) return@Canvas
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val stroke = (this.size.minDimension * 0.068f).coerceAtLeast(1.5.dp.toPx())
            drawCircle(
                color = ink.copy(alpha = 0.88f),
                radius = this.size.minDimension * 0.25f,
                center = c,
                style = Stroke(width = stroke)
            )
            drawCircle(
                color = resolvedGlow.copy(alpha = 0.28f),
                radius = (this.size.minDimension * 0.16f).coerceAtLeast(3.dp.toPx()),
                center = Offset(c.x + this.size.minDimension * 0.19f, c.y - this.size.minDimension * 0.19f)
            )
            drawCircle(
                color = resolvedGlow,
                radius = (this.size.minDimension * 0.095f).coerceAtLeast(2.dp.toPx()),
                center = Offset(c.x + this.size.minDimension * 0.19f, c.y - this.size.minDimension * 0.19f)
            )
        }
    }
}

/**
 * Futuristic Sculpted Neumorphic Hardware Power Dial.
 * Outer raised bezel → carved concave trough with animated telemetry sweep arc →
 * convex tactile cap that depresses cleanly on tap.
 */
@Composable
fun OrionEnergyOrb(
    state: OrionOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 118.dp,
    accentOverride: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null
) {
    val neo = LocalOrionNeoColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.945f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.70f),
        label = "neo_dial_scale"
    )

    val isActive = state != OrionOrbState.IDLE
    val indicatorColor by animateColorAsState(
        targetValue = when {
            accentOverride != Color.Unspecified -> accentOverride
            state == OrionOrbState.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            state == OrionOrbState.WARNING -> if (neo.isDark) OrionStatusWarning else OrionStatusWarningLight
            else -> if (neo.isDark) OrionStatusVerified else OrionStatusVerifiedLight
        },
        animationSpec = tween(260),
        label = "neo_dial_color"
    )

    val infinite = rememberInfiniteTransition(label = "neo_dial_anim")
    val pulse by infinite.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "neo_dial_pulse"
    )
    val sweepAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "neo_dial_sweep"
    )

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .neumorphicRaised(
                cornerRadius = size / 2,
                elevation = 9.dp,
                isCircle = true,
                glowColor = if (isActive || accentOverride != Color.Unspecified) indicatorColor else null
            )
            .semantics { contentDescription = "Bridge power control: ${state.label}" }
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(color = indicatorColor.copy(alpha = 0.24f)),
                            role = Role.Button,
                            onClick = onClick
                        )
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        // Carved circular trough + precision luminous arc
        Box(
            modifier = Modifier
                .size(size * 0.84f)
                .neumorphicInset(
                    cornerRadius = size * 0.42f,
                    isCircle = true,
                    depth = 4.5.dp,
                    accentBorder = if (isActive || accentOverride != Color.Unspecified) {
                        indicatorColor.copy(alpha = pulse * 0.65f)
                    } else null
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isActive) {
                Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
                    if (this.size.width <= 0f || this.size.height <= 0f) return@Canvas
                    val strokePx = 2.6.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(
                        (this.size.width - strokePx).coerceAtLeast(1f),
                        (this.size.height - strokePx).coerceAtLeast(1f)
                    )
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.5f to indicatorColor.copy(alpha = 0.25f),
                            0.85f to indicatorColor,
                            1f to Color.Transparent
                        ),
                        startAngle = sweepAngle,
                        sweepAngle = 210f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            // Tactile inner convex keycap
            Box(
                modifier = Modifier
                    .size(size * 0.62f)
                    .neumorphicRaised(
                        cornerRadius = size * 0.31f,
                        elevation = 5.5.dp,
                        isCircle = true,
                        pressed = isPressed && onClick != null
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = if (isActive) "Bridge active" else "Start bridge",
                    tint = if (isActive || accentOverride != Color.Unspecified) {
                        indicatorColor
                    } else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(size * 0.26f)
                )
            }
        }
    }
}

/**
 * Raised Dual-Shadow Neumorphic Panel.
 */
@Composable
fun OrionGlassPanel(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    accentColor: Color = OrionStatusVerified,
    cornerRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val neo = LocalOrionNeoColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f),
        label = "neo_panel_scale"
    )
    val effectiveAccent = if (isHighlighted) accentColor else null

    Column(
        modifier = modifier
            .scale(scale)
            .neumorphicRaised(
                cornerRadius = cornerRadius,
                elevation = 7.dp,
                pressed = isPressed && onClick != null,
                accentBorder = effectiveAccent
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(
                            color = if (neo.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
                        ),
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
 * Primary Tactile Futuristic Neumorphic Action Button (48.dp height).
 */
@Composable
fun OrionLiquidButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentStart: Color = Color.Unspecified,
    accentEnd: Color = Color.Unspecified,
    cornerRadius: Dp = 15.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val neo = LocalOrionNeoColors.current
    val useSemantic = accentStart != Color.Unspecified &&
        accentEnd != Color.Unspecified &&
        accentStart != Color(0xFFFFFFFF)

    val topFill = if (useSemantic) accentStart else neo.primaryFill
    val bottomFill = if (useSemantic) accentEnd else neo.primaryFillBottom
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.968f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_primary_btn_scale"
    )
    val textColor = if (useSemantic) Color.White else neo.onPrimaryFill

    Row(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.44f)
            .neumorphicRaised(
                cornerRadius = cornerRadius,
                elevation = if (isPressed) 2.dp else 5.5.dp,
                surfaceTop = topFill,
                surfaceBottom = bottomFill,
                glowColor = if (enabled) topFill else null
            )
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (useSemantic || !neo.isDark) Color.White.copy(alpha = 0.22f)
                    else Color.Black.copy(alpha = 0.14f)
                ),
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            content()
        }
    }
}

/**
 * Matching-Surface Secondary Neumorphic Button (48.dp min target).
 */
@Composable
fun OrionLiquidSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = Color.Unspecified,
    cornerRadius: Dp = 15.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    val neo = LocalOrionNeoColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.968f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_sec_btn_scale"
    )

    val isSemantic = accentColor == OrionStatusError || accentColor == OrionStatusWarning ||
        accentColor == OrionStatusVerified || accentColor == OrionStatusErrorLight ||
        accentColor == OrionStatusWarningLight || accentColor == OrionStatusVerifiedLight

    Row(
        modifier = modifier
            .height(48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.44f)
            .neumorphicRaised(
                cornerRadius = cornerRadius,
                elevation = 5.dp,
                pressed = isPressed && enabled,
                accentBorder = if (isSemantic) accentColor else null
            )
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (neo.isDark) neo.accent.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
                ),
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun OrionGlassDivider(modifier: Modifier = Modifier) {
    OrionNeoGrooveDivider(modifier = modifier)
}

@Composable
fun OrionStatusBadge(
    text: String,
    color: Color = OrionStatusVerified,
    modifier: Modifier = Modifier
) {
    val isNeutral = color == Color(0xFFE4E7EE) || color == Color(0xFF9AA2B1) ||
        color == Color(0xFF9BA5B6) || color == Color(0xFF5A6270) || color == Color(0xFF596476)
    val labelColor = if (isNeutral) MaterialTheme.colorScheme.onSurfaceVariant else color

    Box(
        modifier = modifier
            .neumorphicInset(
                cornerRadius = 50.dp,
                depth = 2.5.dp,
                accentBorder = if (isNeutral) null else color.copy(alpha = 0.35f)
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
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
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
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
    Box(
        modifier = Modifier.neumorphicInset(
            cornerRadius = 10.dp,
            depth = 2.dp,
            accentBorder = if (enabled) accentColor.copy(alpha = 0.35f) else null
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
fun OrionIconGlassTile(
    icon: ImageVector,
    tint: Color = Color(0xFFECEFF4),
    size: Dp = 36.dp,
    cornerRadius: Dp = 11.dp,
    modifier: Modifier = Modifier
) {
    val isSemantic = tint == OrionStatusVerified || tint == OrionStatusWarning || tint == OrionStatusError ||
        tint == OrionStatusVerifiedLight || tint == OrionStatusWarningLight || tint == OrionStatusErrorLight
    val iconTint = if (isSemantic) tint else MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .size(size)
            .neumorphicInset(
                cornerRadius = cornerRadius,
                depth = 3.dp,
                accentBorder = if (isSemantic) tint.copy(alpha = 0.34f) else null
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

@Composable
fun OrionCircularProgressRing(
    progress: Float,
    size: Dp = 68.dp,
    strokeWidth: Dp = 5.dp,
    modifier: Modifier = Modifier
) {
    val neo = LocalOrionNeoColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "neo_progress_ring"
    )
    val accent = neo.accent
    val percent = (animatedProgress * 100).toInt()

    Box(
        modifier = modifier
            .size(size)
            .neumorphicInset(
                cornerRadius = size / 2,
                isCircle = true,
                depth = 3.5.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
            if (this.size.width <= 0f || this.size.height <= 0f) return@Canvas
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(
                (this.size.width - strokePx).coerceAtLeast(1f),
                (this.size.height - strokePx).coerceAtLeast(1f)
            )
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = animatedProgress * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Box(
            modifier = Modifier
                .size(size * 0.66f)
                .neumorphicRaised(
                    cornerRadius = size * 0.33f,
                    elevation = 3.dp,
                    isCircle = true
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun OrionAssistantBadge(
    name: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val neo = LocalOrionNeoColors.current
    val defaultInk = if (neo.isDark) Color(0xFFF1F5F9) else Color(0xFF141B29)
    val key = name.lowercase()
    val (accent, badgeIcon, label) = when {
        key.contains("chatgpt") || key.contains("openai") -> Triple(OrionBrandChatGpt, null, "G")
        key.contains("claude") || key.contains("anthropic") -> Triple(OrionBrandClaude, Icons.Rounded.Psychology, null)
        key.contains("gemini") || key.contains("google") -> Triple(OrionBrandGemini, Icons.Rounded.AutoAwesome, null)
        key.contains("spike") -> Triple(defaultInk, Icons.Rounded.Memory, null)
        else -> Triple(defaultInk, Icons.Rounded.SmartToy, null)
    }
    Box(
        modifier = modifier
            .size(size)
            .neumorphicRaised(
                cornerRadius = size / 2,
                elevation = 3.5.dp,
                isCircle = true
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
