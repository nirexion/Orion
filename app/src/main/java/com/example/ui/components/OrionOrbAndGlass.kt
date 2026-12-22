package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalOrionIsDark
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionBrandChatGpt
import com.example.ui.theme.OrionBrandClaude
import com.example.ui.theme.OrionBrandGemini
import com.example.ui.theme.OrionCosmicGlowPurple
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning

enum class OrionOrbState(val label: String) {
    IDLE("Ready"),
    LISTENING("Go ahead, I'm listening..."),
    THINKING("Thinking..."),
    EXECUTING_FLASH("Running workflow..."),
    EXECUTING_PRO("Executing..."),
    SPEAKING("Speaking..."),
    WARNING("Action confirmation")
}

/**
 * Full-bleed cosmic backdrop featuring the generated deep-space horizon image in dark mode
 * and a clean crisp gradient in light mode.
 */
@Composable
fun OrionCosmicBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val bg = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        if (isDark) {
            Image(
                painter = painterResource(id = R.drawable.img_orion_cosmic_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.72f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                bg.copy(alpha = 0.25f),
                                bg.copy(alpha = 0.45f),
                                bg.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
        }
        content()
    }
}

/**
 * Circular Orion twin-orbit star emblem using the generated `img_orion_emblem` asset.
 */
@Composable
fun OrionEmblemIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
    glowColor: Color = OrionPrimaryCyan
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(glowColor.copy(alpha = 0.9f), OrionSecondaryViolet.copy(alpha = 0.8f))
                ),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_orion_emblem),
            contentDescription = "Orion emblem",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Glowing Cosmic Planet Orb featuring `img_orion_hero_orb` with dynamic ambient aura,
 * smooth breathing animation, and live state-responsive orbital halo ring.
 */
@Composable
fun OrionEnergyOrb(
    state: OrionOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp,
    onClick: (() -> Unit)? = null
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orion_cosmic_orb")

    val speedMultiplier = when (state) {
        OrionOrbState.IDLE -> 1.0f
        OrionOrbState.LISTENING -> 1.8f
        OrionOrbState.THINKING -> 2.1f
        OrionOrbState.EXECUTING_FLASH -> 2.4f
        OrionOrbState.EXECUTING_PRO -> 1.9f
        OrionOrbState.SPEAKING -> 1.7f
        OrionOrbState.WARNING -> 1.4f
    }

    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (2800 / speedMultiplier).toInt().coerceAtLeast(700),
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breathe"
    )

    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (9000 / speedMultiplier).toInt().coerceAtLeast(2400),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_ring_spin"
    )

    val primaryGlow by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.IDLE -> OrionElectricBlue
            OrionOrbState.LISTENING -> OrionPrimaryCyan
            OrionOrbState.THINKING -> OrionSecondaryViolet
            OrionOrbState.EXECUTING_FLASH -> OrionStatusVerified
            OrionOrbState.EXECUTING_PRO -> OrionPrimaryCyan
            OrionOrbState.SPEAKING -> Color(0xFF60A5FA)
            OrionOrbState.WARNING -> OrionStatusWarning
        },
        animationSpec = tween(420),
        label = "orb_primary_glow"
    )

    val rimAccent by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.WARNING -> OrionStatusError
            OrionOrbState.EXECUTING_FLASH -> OrionStatusVerified
            else -> OrionSecondaryViolet
        },
        animationSpec = tween(420),
        label = "orb_rim_accent"
    )

    Box(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Orion Orb: ${state.label}" }
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        // Soft wide radial glow aura behind orb
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.42f),
                        OrionCosmicGlowPurple.copy(alpha = 0.22f),
                        OrionAmbientGlowBlue.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Rotating glowing orbital halo arc
            val ringDiameter = this.size.minDimension * 0.88f
            val topLeft = Offset(
                (this.size.width - ringDiameter) / 2f,
                (this.size.height - ringDiameter) / 2f
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        primaryGlow.copy(alpha = 0.85f),
                        rimAccent.copy(alpha = 0.6f),
                        Color.Transparent
                    ),
                    center = center
                ),
                startAngle = ringRotation,
                sweepAngle = 210f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(ringDiameter, ringDiameter),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Cosmic generated hero orb artwork
        Image(
            painter = painterResource(id = R.drawable.img_orion_hero_orb),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size * 0.80f)
                .scale(breathe)
                .clip(CircleShape)
        )
    }
}

/**
 * Translucent cosmic glass panel that respects both Dark and Light Material 3 themes.
 */
@Composable
fun OrionGlassPanel(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    cornerRadius: Dp = 20.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalOrionIsDark.current
    val shape = RoundedCornerShape(cornerRadius)
    val surfaceColor = if (isDark) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.84f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }

    val borderBrush = if (isHighlighted) {
        Brush.linearGradient(
            colors = listOf(
                OrionPrimaryCyan.copy(alpha = 0.85f),
                OrionSecondaryViolet.copy(alpha = 0.65f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                MaterialTheme.colorScheme.outline,
                MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.28f else 0.7f)
            )
        )
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(surfaceColor)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else Modifier
            )
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun OrionStatusBadge(
    text: String,
    color: Color = OrionPrimaryCyan,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
fun OrionCapabilityChip(
    label: String,
    enabled: Boolean = true,
    accentColor: Color = OrionPrimaryCyan
) {
    val onSurfaceVar = MaterialTheme.colorScheme.onSurfaceVariant
    val color = if (enabled) accentColor else onSurfaceVar.copy(alpha = 0.55f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (enabled) accentColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) accentColor.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Circular emerald/cyan progress gauge matching the Agent Dashboard reference card.
 */
@Composable
fun OrionCircularProgressRing(
    progress: Float,
    size: Dp = 76.dp,
    strokeWidth: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "progress_ring_anim"
    )
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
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
                brush = Brush.sweepGradient(
                    colors = listOf(OrionStatusVerified, OrionPrimaryCyan, OrionSecondaryViolet, OrionStatusVerified)
                ),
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
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Distinct circular brand-tinted icon badge for ChatGPT, Claude, Gemini, SPIKE, and Local models.
 */
@Composable
fun OrionAssistantBadge(
    name: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier
) {
    val key = name.lowercase()
    val (accent, badgeIcon, label) = when {
        key.contains("chatgpt") || key.contains("openai") -> Triple(OrionBrandChatGpt, null, "O")
        key.contains("claude") || key.contains("anthropic") -> Triple(OrionBrandClaude, Icons.Rounded.Psychology, null)
        key.contains("gemini") || key.contains("google") -> Triple(OrionBrandGemini, Icons.Rounded.AutoAwesome, null)
        key.contains("spike") -> Triple(OrionSecondaryViolet, Icons.Rounded.Memory, null)
        else -> Triple(OrionPrimaryCyan, Icons.Rounded.SmartToy, null)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (badgeIcon != null) {
            Icon(
                imageVector = badgeIcon,
                contentDescription = "$name icon",
                tint = accent,
                modifier = Modifier.size(size * 0.52f)
            )
        } else {
            Text(
                text = label.orEmpty(),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (size.value * 0.44f).sp
                ),
                color = accent,
                modifier = Modifier.semantics { contentDescription = "$name icon" }
            )
        }
    }
}
