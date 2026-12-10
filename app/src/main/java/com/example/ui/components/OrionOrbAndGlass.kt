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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.OrionElevatedSurface
import com.example.ui.theme.OrionElectricBlue
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionGlassBorderActive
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
import kotlin.math.cos
import kotlin.math.sin

enum class OrionOrbState(val label: String) {
    IDLE("STANDBY"),
    LISTENING("VOICE CAPTURE"),
    THINKING("NEURAL INFERENCE"),
    EXECUTING_FLASH("FLASH RUNTIME"),
    EXECUTING_PRO("PRO ORCHESTRATION"),
    SPEAKING("VOICE SYNTHESIS"),
    WARNING("CONFIRMATION GATE")
}

@Composable
fun OrionEnergyOrb(
    state: OrionOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp,
    onClick: (() -> Unit)? = null
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orion_orb_transition")

    val speedMultiplier = when (state) {
        OrionOrbState.IDLE -> 1.0f
        OrionOrbState.LISTENING -> 2.1f
        OrionOrbState.THINKING -> 2.6f
        OrionOrbState.EXECUTING_FLASH -> 3.0f
        OrionOrbState.EXECUTING_PRO -> 2.2f
        OrionOrbState.SPEAKING -> 1.9f
        OrionOrbState.WARNING -> 1.5f
    }

    val breathePhase by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (2400 / speedMultiplier).toInt().coerceAtLeast(500),
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breathe"
    )

    val orbitalAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (9000 / speedMultiplier).toInt().coerceAtLeast(1800),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_orbit_angle"
    )

    val secondaryAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (12000 / speedMultiplier).toInt().coerceAtLeast(2200),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_secondary_angle"
    )

    val coreColor by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.IDLE -> OrionPrimaryCyan
            OrionOrbState.LISTENING -> OrionStatusVerified
            OrionOrbState.THINKING -> OrionSecondaryViolet
            OrionOrbState.EXECUTING_FLASH -> OrionPrimaryCyan
            OrionOrbState.EXECUTING_PRO -> OrionSecondaryViolet
            OrionOrbState.SPEAKING -> OrionElectricBlue
            OrionOrbState.WARNING -> OrionStatusWarning
        },
        animationSpec = tween(450),
        label = "orb_core_color"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (state) {
            OrionOrbState.IDLE -> OrionSecondaryViolet
            OrionOrbState.LISTENING -> OrionPrimaryCyan
            OrionOrbState.THINKING -> OrionPrimaryCyan
            OrionOrbState.EXECUTING_FLASH -> OrionElectricBlue
            OrionOrbState.EXECUTING_PRO -> OrionStatusVerified
            OrionOrbState.SPEAKING -> OrionPrimaryCyan
            OrionOrbState.WARNING -> OrionStatusError
        },
        animationSpec = tween(450),
        label = "orb_secondary_color"
    )

    Box(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Orion Energy Orb: ${state.label}" }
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
            val maxRadius = (this.size.minDimension / 2f)
            val coreRadius = maxRadius * 0.48f * breathePhase

            // 1. Ambient outer aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.28f),
                        secondaryColor.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxRadius * 0.98f
                ),
                radius = maxRadius * 0.98f,
                center = center
            )

            // 2. Tilted 3D Orbital Ring A
            withTransform({
                rotate(degrees = 28f + orbitalAngle * 0.25f, pivot = center)
                scale(scaleX = 1.0f, scaleY = 0.42f, pivot = center)
            }) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            coreColor.copy(alpha = 0.85f),
                            secondaryColor.copy(alpha = 0.15f),
                            coreColor.copy(alpha = 0.65f),
                            Color.Transparent,
                            coreColor.copy(alpha = 0.85f)
                        ),
                        center = center
                    ),
                    radius = maxRadius * 0.84f,
                    center = center,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 3. Tilted 3D Orbital Ring B (Counter-rotating)
            withTransform({
                rotate(degrees = -34f + secondaryAngle * 0.3f, pivot = center)
                scale(scaleX = 1.0f, scaleY = 0.45f, pivot = center)
            }) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            secondaryColor.copy(alpha = 0.80f),
                            Color.Transparent,
                            coreColor.copy(alpha = 0.70f),
                            secondaryColor.copy(alpha = 0.20f),
                            secondaryColor.copy(alpha = 0.80f)
                        ),
                        center = center
                    ),
                    radius = maxRadius * 0.78f,
                    center = center,
                    style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 4. Equatorial precision telemetry ring
            withTransform({
                rotate(degrees = orbitalAngle, pivot = center)
            }) {
                drawCircle(
                    color = coreColor.copy(alpha = 0.26f),
                    radius = maxRadius * 0.66f,
                    center = center,
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 14f), 0f)
                    )
                )
            }

            // 5. Inner 3D Refractive Sphere Body
            val lightOffset = Offset(
                x = center.x - coreRadius * 0.28f + cos(Math.toRadians(orbitalAngle.toDouble())).toFloat() * coreRadius * 0.08f,
                y = center.y - coreRadius * 0.30f + sin(Math.toRadians(orbitalAngle.toDouble())).toFloat() * coreRadius * 0.08f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.92f),
                        coreColor.copy(alpha = 0.90f),
                        secondaryColor.copy(alpha = 0.78f),
                        Color(0xFF060C18).copy(alpha = 0.95f)
                    ),
                    center = lightOffset,
                    radius = coreRadius * 1.35f
                ),
                radius = coreRadius,
                center = center
            )

            // 6. Subsurface Caustic Refraction Arc
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.55f),
                        coreColor.copy(alpha = 0.25f),
                        Color.Transparent
                    )
                ),
                startAngle = 200f + sin(Math.toRadians(orbitalAngle.toDouble())).toFloat() * 15f,
                sweepAngle = 120f,
                useCenter = false,
                topLeft = Offset(center.x - coreRadius * 0.82f, center.y - coreRadius * 0.82f),
                size = Size(coreRadius * 1.64f, coreRadius * 1.64f),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
            )

            // 7. Outer Sphere Rim Specular Glow
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        coreColor.copy(alpha = 0.75f),
                        secondaryColor.copy(alpha = 0.35f),
                        coreColor.copy(alpha = 0.65f)
                    )
                ),
                radius = coreRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // 8. Orbiting satellite nodes
            val satRad = Math.toRadians(orbitalAngle.toDouble())
            val satPos = Offset(
                x = center.x + cos(satRad).toFloat() * maxRadius * 0.72f,
                y = center.y + sin(satRad).toFloat() * maxRadius * 0.32f
            )
            drawCircle(
                color = Color.White,
                radius = 3.2.dp.toPx(),
                center = satPos
            )
            drawCircle(
                color = coreColor.copy(alpha = 0.45f),
                radius = 7.dp.toPx(),
                center = satPos
            )
        }
    }
}

@Composable
fun OrionGlassPanel(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    cornerRadius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (isHighlighted) {
        Brush.linearGradient(
            colors = listOf(
                OrionPrimaryCyan.copy(alpha = 0.55f),
                OrionSecondaryViolet.copy(alpha = 0.45f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                OrionGlassBorder,
                OrionGlassBorder.copy(alpha = 0.07f)
            )
        )
    }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            OrionSecondaryBackground.copy(alpha = 0.86f),
            OrionElevatedSurface.copy(alpha = 0.64f)
        )
    )

    Column(
        modifier = modifier
            .clip(shape)
            .background(backgroundBrush)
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
        color = color.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f))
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
            color = if (enabled) accentColor.copy(alpha = 0.30f) else OrionGlassBorder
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
