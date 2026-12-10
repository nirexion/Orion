package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.OrionAmbientGlowBlue
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionGlassHighlight
import com.example.ui.theme.OrionGlassSurface
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusError
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary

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
 * Flowing Luminous Blue Silk-Ribbon Sphere inspired by the reference minimalist voice/AI orb.
 */
@Composable
fun OrionEnergyOrb(
    state: OrionOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp,
    onClick: (() -> Unit)? = null
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orion_flowing_orb")

    val speedMultiplier = when (state) {
        OrionOrbState.IDLE -> 1.0f
        OrionOrbState.LISTENING -> 2.1f
        OrionOrbState.THINKING -> 2.5f
        OrionOrbState.EXECUTING_FLASH -> 2.8f
        OrionOrbState.EXECUTING_PRO -> 2.2f
        OrionOrbState.SPEAKING -> 1.9f
        OrionOrbState.WARNING -> 1.4f
    }

    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (2600 / speedMultiplier).toInt().coerceAtLeast(600),
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breathe"
    )

    val phaseA by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (11000 / speedMultiplier).toInt().coerceAtLeast(2200),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase_a"
    )

    val phaseB by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (15000 / speedMultiplier).toInt().coerceAtLeast(2600),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase_b"
    )

    val primaryGlow by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.IDLE -> OrionElectricBlue
            OrionOrbState.LISTENING -> Color(0xFF4CA8FF)
            OrionOrbState.THINKING -> OrionSecondaryViolet
            OrionOrbState.EXECUTING_FLASH -> OrionPrimaryCyan
            OrionOrbState.EXECUTING_PRO -> OrionElectricBlue
            OrionOrbState.SPEAKING -> Color(0xFF56B8FF)
            OrionOrbState.WARNING -> OrionStatusWarning
        },
        animationSpec = tween(450),
        label = "orb_primary_glow"
    )

    val ribbonHighlight by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.WARNING -> OrionStatusError
            OrionOrbState.LISTENING -> Color(0xFFB5E6FF)
            else -> Color(0xFF9ED0FF)
        },
        animationSpec = tween(450),
        label = "orb_ribbon_highlight"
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
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f
            val sphereR = maxR * 0.68f * breathe

            // 1. Soft wide ambient cobalt aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.34f),
                        OrionAmbientGlowBlue.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // 2. Dark translucent inner sphere cavity
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF0A142C).copy(alpha = 0.92f),
                        Color(0xFF060B18).copy(alpha = 0.96f),
                        primaryGlow.copy(alpha = 0.32f)
                    ),
                    center = center,
                    radius = sphereR
                ),
                radius = sphereR,
                center = center
            )

            // 3. Layered flowing translucent blue silk ribbons inside the sphere
            val ribbonAngles = listOf(
                Triple(phaseA, 0.56f, 4.5.dp.toPx()),
                Triple(phaseB + 48f, 0.48f, 3.6.dp.toPx()),
                Triple(phaseA * 0.7f + 115f, 0.62f, 2.8.dp.toPx()),
                Triple(phaseB * 0.8f - 32f, 0.40f, 2.2.dp.toPx()),
                Triple(phaseA * 1.15f + 210f, 0.70f, 1.8.dp.toPx())
            )

            ribbonAngles.forEachIndexed { idx, (angle, yScale, strokePx) ->
                withTransform({
                    rotate(degrees = angle, pivot = center)
                    scale(scaleX = 1.0f, scaleY = yScale, pivot = center)
                }) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                primaryGlow.copy(alpha = 0.45f),
                                ribbonHighlight.copy(alpha = if (idx < 2) 0.92f else 0.68f),
                                Color.White.copy(alpha = if (idx == 0) 0.85f else 0.45f),
                                primaryGlow.copy(alpha = 0.55f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        radius = sphereR * (0.94f - idx * 0.04f),
                        center = center,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            // 4. Crisp glowing outer glass rim
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        ribbonHighlight.copy(alpha = 0.85f),
                        primaryGlow.copy(alpha = 0.35f),
                        Color.White.copy(alpha = 0.75f),
                        primaryGlow.copy(alpha = 0.25f),
                        ribbonHighlight.copy(alpha = 0.85f)
                    ),
                    center = center
                ),
                radius = sphereR,
                center = center,
                style = Stroke(width = 1.8.dp.toPx())
            )
        }
    }
}

@Composable
fun OrionGlassPanel(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    cornerRadius: Dp = 18.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (isHighlighted) {
        Brush.linearGradient(
            colors = listOf(
                OrionElectricBlue.copy(alpha = 0.85f),
                OrionPrimaryCyan.copy(alpha = 0.45f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                OrionGlassBorder,
                OrionGlassBorder.copy(alpha = 0.06f)
            )
        )
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(OrionSecondaryBackground.copy(alpha = 0.94f))
            .background(if (isHighlighted) OrionGlassHighlight else OrionGlassSurface)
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
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.32f))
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
                color = color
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
    val color = if (enabled) accentColor else OrionTextSecondary.copy(alpha = 0.5f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (enabled) accentColor.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.03f),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) accentColor.copy(alpha = 0.28f) else OrionGlassBorder
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) OrionTextPrimary else color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
