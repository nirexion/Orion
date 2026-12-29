package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusVerifiedLight

/**
 * Pure-Compose dual-shadow futuristic Neumorphic raised extrusion.
 * Uses multi-layer feathered translucent rounded rects/circles so it renders crisply
 * across API 26–36, hardware acceleration, and Robolectric software canvases with zero
 * BlurMaskFilter / RenderEffect crashes.
 */
fun Modifier.neumorphicRaised(
    cornerRadius: Dp = 20.dp,
    elevation: Dp = 7.dp,
    isCircle: Boolean = false,
    pressed: Boolean = false,
    surfaceTop: Color? = null,
    surfaceBottom: Color? = null,
    accentBorder: Color? = null,
    glowColor: Color? = null,
): Modifier = composed {
    val neo = LocalOrionNeoColors.current
    if (pressed) {
        return@composed this.neumorphicInset(
            cornerRadius = cornerRadius,
            isCircle = isCircle,
            depth = (elevation * 0.68f).coerceAtLeast(2.dp),
            accentBorder = accentBorder,
        )
    }
    val topColor = surfaceTop ?: neo.raisedTop
    val bottomColor = surfaceBottom ?: neo.raisedBottom
    val darkShadow = neo.darkShadow
    val lightShadow = neo.lightShadow
    val rimLight = neo.rimLight
    val rimDark = neo.rimDark

    this.drawBehind {
        if (size.width <= 0f || size.height <= 0f) return@drawBehind
        val elevPx = elevation.toPx()
        val radiusPx = if (isCircle) {
            size.minDimension / 2f
        } else {
            cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
        }
        val corner = CornerRadius(radiusPx, radiusPx)
        val layers = 5

        // Optional subtle precision LED glow halo for primary/active controls
        if (glowColor != null) {
            for (i in 3 downTo 1) {
                val frac = i / 3f
                val spread = elevPx * frac * 0.85f
                val glowAlpha = (1f - frac * 0.65f) * (if (neo.isDark) 0.16f else 0.14f)
                if (isCircle) {
                    drawCircle(
                        color = glowColor.copy(alpha = glowAlpha),
                        radius = radiusPx + spread,
                        center = Offset(size.width / 2f, size.height / 2f + elevPx * 0.2f)
                    )
                } else {
                    drawRoundRect(
                        color = glowColor.copy(alpha = glowAlpha),
                        topLeft = Offset(-spread * 0.45f, elevPx * 0.18f - spread * 0.35f),
                        size = Size(size.width + spread * 0.9f, size.height + spread * 0.9f),
                        cornerRadius = CornerRadius(radiusPx + spread * 0.45f)
                    )
                }
            }
        }

        // Bottom-right deep ambient cast shadow
        for (i in layers downTo 1) {
            val frac = i.toFloat() / layers.toFloat()
            val spread = elevPx * frac * 0.70f
            val offset = elevPx * frac * 0.60f
            val alpha = ((1f - frac) * 0.25f + 0.045f) * (if (neo.isDark) 1.08f else 0.92f)
            if (isCircle) {
                drawCircle(
                    color = darkShadow.copy(alpha = alpha.coerceIn(0f, 0.48f)),
                    radius = radiusPx + spread,
                    center = Offset(size.width / 2f + offset, size.height / 2f + offset)
                )
            } else {
                drawRoundRect(
                    color = darkShadow.copy(alpha = alpha.coerceIn(0f, 0.48f)),
                    topLeft = Offset(offset - spread * 0.42f, offset - spread * 0.42f),
                    size = Size(size.width + spread * 0.84f, size.height + spread * 0.84f),
                    cornerRadius = CornerRadius(radiusPx + spread * 0.46f)
                )
            }
        }

        // Top-left cool studio highlight lift
        for (i in layers downTo 1) {
            val frac = i.toFloat() / layers.toFloat()
            val spread = elevPx * frac * 0.60f
            val offset = -elevPx * frac * 0.50f
            val alpha = ((1f - frac) * 0.28f + 0.04f) * (if (neo.isDark) 0.78f else 0.96f)
            if (isCircle) {
                drawCircle(
                    color = lightShadow.copy(alpha = alpha.coerceIn(0f, 0.46f)),
                    radius = radiusPx + spread,
                    center = Offset(size.width / 2f + offset, size.height / 2f + offset)
                )
            } else {
                drawRoundRect(
                    color = lightShadow.copy(alpha = alpha.coerceIn(0f, 0.46f)),
                    topLeft = Offset(offset - spread * 0.42f, offset - spread * 0.42f),
                    size = Size(size.width + spread * 0.84f, size.height + spread * 0.84f),
                    cornerRadius = CornerRadius(radiusPx + spread * 0.46f)
                )
            }
        }

        // Main sculpted convex face sharing the canvas hue
        val faceBrush = Brush.linearGradient(
            colors = listOf(topColor, bottomColor),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        if (isCircle) {
            drawCircle(
                brush = faceBrush,
                radius = radiusPx,
                center = Offset(size.width / 2f, size.height / 2f)
            )
        } else {
            drawRoundRect(brush = faceBrush, cornerRadius = corner)
        }

        // Precision machined chamfer rim (crisp light top-left -> subtle dark bottom-right)
        val rimBrush = if (accentBorder != null) {
            Brush.linearGradient(
                colors = listOf(
                    accentBorder.copy(alpha = if (neo.isDark) 0.72f else 0.68f),
                    accentBorder.copy(alpha = if (neo.isDark) 0.22f else 0.28f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        } else {
            Brush.linearGradient(
                colors = listOf(rimLight, Color.Transparent, rimDark),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        val strokePx = if (accentBorder != null) 1.15.dp.toPx() else 0.85.dp.toPx()
        if (isCircle) {
            drawCircle(
                brush = rimBrush,
                radius = (radiusPx - strokePx / 2f).coerceAtLeast(0f),
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = strokePx)
            )
        } else {
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius((radiusPx - strokePx / 2f).coerceAtLeast(0f)),
                style = Stroke(width = strokePx)
            )
        }
    }
}

/**
 * Pure-Compose dual-shadow carved / inset Neumorphic well.
 * Renders concave gradient interior with clipped top-left inner shadow and bottom-right highlight.
 */
fun Modifier.neumorphicInset(
    cornerRadius: Dp = 16.dp,
    isCircle: Boolean = false,
    depth: Dp = 4.dp,
    fillOverride: Color? = null,
    accentBorder: Color? = null,
): Modifier = composed {
    val neo = LocalOrionNeoColors.current
    val insetTop = fillOverride ?: neo.insetTop
    val insetBottom = fillOverride ?: neo.insetBottom
    val darkShadow = neo.darkShadow
    val lightShadow = neo.lightShadow

    this.drawWithContent {
        if (size.width <= 0f || size.height <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val radiusPx = if (isCircle) {
            size.minDimension / 2f
        } else {
            cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
        }
        val depthPx = depth.toPx()
        val corner = CornerRadius(radiusPx, radiusPx)
        val shapePath = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                    cornerRadius = corner
                )
            )
        }

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(insetTop, insetBottom),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            cornerRadius = corner
        )

        clipPath(shapePath) {
            val layers = 4
            for (i in 1..layers) {
                val frac = i.toFloat() / layers.toFloat()
                val stroke = depthPx * frac * 0.9f + 0.8.dp.toPx()
                val alpha = (1f - frac * 0.72f) * (if (neo.isDark) 0.46f else 0.34f)
                drawRoundRect(
                    color = darkShadow.copy(alpha = alpha),
                    topLeft = Offset(depthPx * 0.5f, depthPx * 0.5f),
                    size = Size(size.width + depthPx * 0.4f, size.height + depthPx * 0.4f),
                    cornerRadius = corner,
                    style = Stroke(width = stroke)
                )
            }
            for (i in 1..layers) {
                val frac = i.toFloat() / layers.toFloat()
                val stroke = depthPx * frac * 0.8f + 0.7.dp.toPx()
                val alpha = (1f - frac * 0.74f) * (if (neo.isDark) 0.30f else 0.55f)
                drawRoundRect(
                    color = lightShadow.copy(alpha = alpha),
                    topLeft = Offset(-depthPx * 0.9f, -depthPx * 0.9f),
                    size = Size(size.width + depthPx * 0.45f, size.height + depthPx * 0.45f),
                    cornerRadius = corner,
                    style = Stroke(width = stroke)
                )
            }
        }

        if (accentBorder != null) {
            val strokePx = 1.dp.toPx()
            drawRoundRect(
                color = accentBorder.copy(alpha = if (neo.isDark) 0.52f else 0.52f),
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius((radiusPx - strokePx / 2f).coerceAtLeast(0f)),
                style = Stroke(width = strokePx)
            )
        }

        drawContent()
    }
}

/**
 * Engraved double-line Neumorphic groove divider (dark top shadow line + soft lower light lip).
 */
@Composable
fun OrionNeoGrooveDivider(modifier: Modifier = Modifier) {
    val neo = LocalOrionNeoColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.85.dp)
                .background(neo.grooveDark)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.85.dp)
                .background(neo.grooveLight)
        )
    }
}

/**
 * Tactile 48.dp circular Neumorphic header/utility icon button that depresses cleanly on tap.
 */
@Composable
fun OrionNeoIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    active: Boolean = false,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.72f),
        label = "neo_icon_btn_scale"
    )
    val resolvedTint = when {
        tint != Color.Unspecified -> tint
        active -> neo.accent
        else -> MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .scale(scale)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 24.dp,
                elevation = 5.dp,
                isCircle = true,
                pressed = isPressed || active,
                accentBorder = if (active) neo.accent.copy(alpha = 0.45f) else null
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(
                    bounded = true,
                    color = if (neo.isDark) neo.accent.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
                ),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedTint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Balanced futuristic Neumorphic Quick Launch Grid Tile (48.dp+ touch target).
 */
@Composable
fun OrionNeoQuickTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    accentTint: Color = Color.Unspecified,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_quick_tile_scale"
    )
    val resolvedAccent = if (accentTint == Color.Unspecified) neo.accent else accentTint
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .heightIn(min = 76.dp)
            .scale(scale)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 18.dp,
                elevation = 6.dp,
                pressed = isPressed
            )
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (neo.isDark) neo.accent.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
                ),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .neumorphicInset(
                        cornerRadius = 11.dp,
                        depth = 2.5.dp,
                        accentBorder = if (accentTint != Color.Unspecified) resolvedAccent.copy(alpha = 0.35f) else null
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp
                    ),
                    color = resolvedAccent,
                    maxLines = 1
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Tactile Neumorphic Aerospace Toggle Switch (48.dp+ minimum touch target).
 * Concave carved track with luminous cyan/emerald illumination when enabled, plus raised embossed knob.
 */
@Composable
fun OrionNeoToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val neo = LocalOrionNeoColors.current
    val activeAccent = if (neo.isDark) OrionStatusVerified else OrionStatusVerifiedLight
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.70f),
        label = "neo_switch_thumb"
    )
    val trackTint by animateColorAsState(
        targetValue = if (checked) {
            activeAccent.copy(alpha = if (neo.isDark) 0.25f else 0.20f)
        } else {
            neo.insetBg
        },
        animationSpec = tween(220),
        label = "neo_switch_track"
    )
    val ledColor by animateColorAsState(
        targetValue = if (checked) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        animationSpec = tween(220),
        label = "neo_switch_led"
    )

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                stateDescription = if (checked) "On" else "Off"
                contentDescription = if (checked) "Enabled" else "Disabled"
            }
            .clip(RoundedCornerShape(50))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 28.dp),
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(54.dp)
                .height(30.dp)
                .neumorphicInset(
                    cornerRadius = 15.dp,
                    depth = 3.5.dp,
                    fillOverride = trackTint,
                    accentBorder = if (checked) activeAccent.copy(alpha = 0.55f) else null
                )
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(24.dp)
                    .neumorphicRaised(
                        cornerRadius = 12.dp,
                        elevation = 3.5.dp,
                        isCircle = true,
                        glowColor = if (checked) activeAccent else null
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ledColor)
                )
            }
        }
    }
}

/**
 * Tactile Neumorphic Segmented / Filter Chip (48.dp min target).
 * Selected state floats as a crisp luminous keycap with micro-accent rim on compact screens.
 */
@Composable
fun OrionNeoSegmentedChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_chip_scale"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onBackground
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "neo_chip_ink"
    )
    val activeAccent = neo.accent

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(
                if (selected) {
                    Modifier.neumorphicRaised(
                        cornerRadius = 13.dp,
                        elevation = 4.dp,
                        accentBorder = activeAccent.copy(alpha = 0.55f),
                        glowColor = activeAccent
                    )
                } else {
                    Modifier.clip(RoundedCornerShape(13.dp))
                }
            )
            .clip(RoundedCornerShape(13.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (neo.isDark) activeAccent.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)
                ),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) activeAccent else contentColor,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
