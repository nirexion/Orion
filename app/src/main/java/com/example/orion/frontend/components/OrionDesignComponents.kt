package com.example.orion.frontend.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.orion.frontend.state.OrionStatusTone
import com.example.ui.components.OrionNeoGrooveDivider
import com.example.ui.components.neumorphicInset
import com.example.ui.components.neumorphicRaised
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.LocalOrionNeoColors
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusErrorLight
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusVerifiedLight
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionStatusWarningLight
import com.example.ui.theme.SoraFontFamily

@Composable
fun statusToneColor(tone: OrionStatusTone): Color {
    val isDark = LocalOrionIsDark.current
    return when (tone) {
        OrionStatusTone.VERIFIED -> if (isDark) OrionStatusVerified else OrionStatusVerifiedLight
        OrionStatusTone.WARNING -> if (isDark) OrionStatusWarning else OrionStatusWarningLight
        OrionStatusTone.ERROR -> if (isDark) OrionStatusError else OrionStatusErrorLight
        OrionStatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/**
 * Raised Dual-Shadow Futuristic Neumorphic Card.
 */
@Composable
fun OrionCard(
    modifier: Modifier = Modifier,
    accentBorder: Color? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val neo = LocalOrionNeoColors.current
    val shape = RoundedCornerShape(22.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.986f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f),
        label = "neo_card_scale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .neumorphicRaised(
                cornerRadius = 22.dp,
                elevation = 7.dp,
                pressed = isPressed && onClick != null,
                accentBorder = accentBorder
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(
                            color = if (neo.isDark) neo.accent.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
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

@Composable
fun OrionHairlineDivider(modifier: Modifier = Modifier) {
    OrionNeoGrooveDivider(modifier = modifier)
}

@Composable
fun OrionSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val neo = LocalOrionNeoColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(neo.accent.copy(alpha = 0.8f))
            )
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = SoraFontFamily,
                    letterSpacing = 1.3.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun OrionScreenHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            leading?.invoke()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (actions != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                actions()
            }
        }
    }
}

/**
 * Recessed inset Neumorphic status pill with micro-LED indicator dot.
 */
@Composable
fun OrionStatusPill(
    label: String,
    tone: OrionStatusTone,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false,
) {
    val color = statusToneColor(tone)
    val animatedColor by animateColorAsState(color, label = "neo_pill_color")
    val isNeutral = tone == OrionStatusTone.NEUTRAL

    Row(
        modifier = modifier
            .neumorphicInset(
                cornerRadius = 999.dp,
                depth = 2.5.dp,
                accentBorder = if (isNeutral) null else animatedColor.copy(alpha = 0.40f)
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OrionPulseDot(color = animatedColor, active = pulsing, size = 6.5.dp)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            ),
            color = animatedColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OrionPulseDot(
    color: Color,
    active: Boolean,
    size: Dp = 7.dp,
    modifier: Modifier = Modifier,
) {
    val alpha = if (active) {
        val infinite = rememberInfiniteTransition(label = "pulse_dot")
        val value by infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_alpha"
        )
        value
    } else {
        1f
    }
    Box(
        modifier = modifier
            .size(size)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun OrionIconContainer(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = Color.Unspecified,
    size: Dp = 40.dp,
) {
    val fill = if (containerColor == Color.Unspecified) null else containerColor
    Box(
        modifier = modifier
            .size(size)
            .neumorphicInset(
                cornerRadius = 13.dp,
                depth = 3.dp,
                fillOverride = fill
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * 0.50f)
        )
    }
}

@Composable
fun OrionMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    tone: OrionStatusTone = OrionStatusTone.NEUTRAL,
    icon: ImageVector? = null,
) {
    val neo = LocalOrionNeoColors.current
    val accent = if (tone == OrionStatusTone.NEUTRAL) {
        MaterialTheme.colorScheme.onSurface
    } else {
        statusToneColor(tone)
    }
    OrionCard(
        modifier = modifier,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 0.7.sp,
                    fontSize = 10.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .neumorphicInset(cornerRadius = 9.dp, depth = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (tone == OrionStatusTone.NEUTRAL) neo.accent else accent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp
            ),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!sublabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sublabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Tactile Raised Primary Futuristic Neumorphic Button (48.dp height).
 * Electric cyan gradient fill with soft ambient glow and crisp press depression.
 */
@Composable
fun OrionPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val shape = RoundedCornerShape(15.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.968f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_btn_primary_scale"
    )
    val bgTop = if (enabled) neo.primaryFill else neo.insetTop
    val bgBottom = if (enabled) neo.primaryFillBottom else neo.insetBottom
    val contentColor = if (enabled) neo.onPrimaryFill else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.6f)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 15.dp,
                elevation = if (isPressed || !enabled) 2.dp else 5.5.dp,
                surfaceTop = bgTop,
                surfaceBottom = bgBottom,
                glowColor = if (enabled && !isPressed) neo.accent else null
            )
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (neo.isDark) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.24f)
                ),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Matching-surface Secondary Neumorphic Button (48.dp min target).
 */
@Composable
fun OrionSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val shape = RoundedCornerShape(15.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.968f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_btn_sec_scale"
    )
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.55f)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 15.dp,
                elevation = 5.dp,
                pressed = isPressed && enabled
            )
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(
                    color = if (neo.isDark) neo.accent.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
                ),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Tactile Sculpted Danger Button (Emergency Stop).
 */
@Composable
fun OrionDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    testTag: String? = null,
) {
    val errColor = statusToneColor(OrionStatusTone.ERROR)
    val shape = RoundedCornerShape(15.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.968f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_btn_danger_scale"
    )

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.50f)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 15.dp,
                elevation = if (isPressed) 2.dp else 6.dp,
                surfaceTop = errColor,
                surfaceBottom = errColor.copy(alpha = 0.86f),
                glowColor = if (enabled && !isPressed) errColor else null
            )
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.24f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OrionEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTag: String? = null,
) {
    OrionCard(
        modifier = modifier,
        contentPadding = PaddingValues(22.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrionIconContainer(
                icon = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 46.dp
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(2.dp))
                OrionSecondaryButton(
                    text = actionLabel,
                    onClick = onAction,
                    testTag = actionTag
                )
            }
        }
    }
}

/**
 * Compact recessed Neumorphic idle strip (replaces bulky empty cards inside dense sections).
 */
@Composable
fun OrionCompactEmptyStrip(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .neumorphicInset(cornerRadius = 15.dp, depth = 2.5.dp)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun OrionLoadingCard(
    message: String = "Syncing with Orion…",
    modifier: Modifier = Modifier,
) {
    OrionCard(modifier = modifier, contentPadding = PaddingValues(18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun OrionErrorCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val errColor = statusToneColor(OrionStatusTone.ERROR)
    OrionCard(
        modifier = modifier,
        accentBorder = errColor,
        contentPadding = PaddingValues(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = errColor
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!retryLabel.isNullOrBlank() && onRetry != null) {
            Spacer(modifier = Modifier.height(10.dp))
            OrionSecondaryButton(
                text = retryLabel,
                onClick = onRetry,
                testTag = "error_retry_button"
            )
        }
    }
}

@Composable
fun OrionCapabilityRow(
    icon: ImageVector,
    title: String,
    description: String,
    statusLabel: String,
    statusTone: OrionStatusTone,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTag: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    OrionCard(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OrionIconContainer(
                icon = icon,
                contentDescription = null,
                tint = if (statusTone == OrionStatusTone.VERIFIED) statusToneColor(statusTone) else iconTint,
                size = 42.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    OrionStatusPill(label = statusLabel, tone = statusTone)
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(modifier = Modifier.height(12.dp))
            OrionSecondaryButton(
                text = actionLabel,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth(),
                testTag = actionTag
            )
        }
    }
}

@Composable
fun OrionQuickChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: OrionStatusTone = OrionStatusTone.NEUTRAL,
    testTag: String? = null,
) {
    val neo = LocalOrionNeoColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.74f),
        label = "neo_quick_chip_scale"
    )
    val tint = if (tone == OrionStatusTone.NEUTRAL) {
        neo.accent
    } else {
        statusToneColor(tone)
    }
    val shape = RoundedCornerShape(15.dp)

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .neumorphicRaised(
                cornerRadius = 15.dp,
                elevation = 4.5.dp,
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OrionBrandWordmark(
    modifier: Modifier = Modifier,
) {
    val neo = LocalOrionNeoColors.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = "ORION",
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = SoraFontFamily,
                letterSpacing = 2.6.sp,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(neo.accent)
        )
        Text(
            text = "OS",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = SoraFontFamily,
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = neo.accent
        )
    }
}

@Composable
fun OrionInlineStateBanner(
    message: String,
    tone: OrionStatusTone,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val color = statusToneColor(tone)
    val icon = when (tone) {
        OrionStatusTone.VERIFIED -> Icons.Rounded.CheckCircle
        OrionStatusTone.ERROR -> Icons.Rounded.ErrorOutline
        OrionStatusTone.WARNING -> Icons.Rounded.ErrorOutline
        OrionStatusTone.NEUTRAL -> Icons.Rounded.Info
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .neumorphicInset(
                cornerRadius = 15.dp,
                depth = 3.dp,
                accentBorder = if (tone == OrionStatusTone.NEUTRAL) null else color.copy(alpha = 0.40f)
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = color
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(17.dp)
            )
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}
