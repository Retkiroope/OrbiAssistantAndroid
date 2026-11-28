package com.example.orbi.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.example.orbi.OrbState
import com.example.ui.theme.OrbiThemeTokens

/**
 * Reactive geometric orb that communicates Orbi's live state:
 * - READY: calm breathing electric-lime glow
 * - LISTENING: live RMS audio-reactive concentric wave rings
 * - THINKING: rotating warm amber orbital sweep
 * - SPEAKING: undulating luminous cyan-blue voice rings
 */
@Composable
fun OrbiCoreCanvas(
    state: OrbState,
    size: Dp,
    modifier: Modifier = Modifier,
    rmsLevel: Float = 0f,
) {
    val ext = OrbiThemeTokens.extended
    val primaryColor by animateColorAsState(
        targetValue = when (state) {
            OrbState.READY, OrbState.LISTENING -> MaterialTheme.colorScheme.primary
            OrbState.THINKING -> ext.thinking
            OrbState.SPEAKING -> ext.speaking
        },
        animationSpec = tween(260),
        label = "orb_color",
    )

    val smoothRms by animateFloatAsState(
        targetValue = if (state == OrbState.LISTENING) rmsLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = 320f, dampingRatio = 0.72f),
        label = "orb_rms",
    )

    val infinite = rememberInfiniteTransition(label = "orb_anim")
    val breathe by infinite.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_breathe",
    )
    val pulseFast by infinite.animateFloat(
        initialValue = 0.80f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_fast",
    )
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_orbit",
    )

    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)

        val reactiveBoost = when (state) {
            OrbState.READY -> breathe
            OrbState.LISTENING -> 0.92f + (smoothRms * 0.24f) + ((pulseFast - 0.94f) * 0.25f)
            OrbState.THINKING -> pulseFast
            OrbState.SPEAKING -> pulseFast
        }

        // Outer ambient bloom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryColor.copy(alpha = if (state == OrbState.READY) 0.22f else 0.36f),
                    primaryColor.copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )

        // Audio-reactive ripple ring during LISTENING or SPEAKING
        if (state == OrbState.LISTENING || state == OrbState.SPEAKING) {
            val rippleRadius = (radius * (0.72f + (if (state == OrbState.LISTENING) smoothRms * 0.22f else (pulseFast - 0.80f) * 0.5f)))
                .coerceAtMost(radius * 0.96f)
            drawCircle(
                color = primaryColor.copy(alpha = 0.28f),
                radius = rippleRadius,
                center = center,
                style = Stroke(width = (radius * 0.055f).coerceAtLeast(1.5f)),
            )
        }

        // Precision outer containment ring
        val ringStroke = (radius * 0.075f).coerceAtLeast(1.6f)
        drawCircle(
            color = primaryColor.copy(alpha = if (state == OrbState.THINKING) 0.28f else 0.82f),
            radius = radius * 0.72f,
            center = center,
            style = Stroke(width = ringStroke),
        )

        // Rotating orbital arc when THINKING
        if (state == OrbState.THINKING) {
            val arcRadius = radius * 0.72f
            drawArc(
                color = primaryColor,
                startAngle = orbitAngle,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = ringStroke * 1.45f, cap = StrokeCap.Round),
            )
        }

        // Luminous inner core
        val coreRadius = (radius * 0.42f * reactiveBoost).coerceAtMost(radius * 0.56f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.94f),
                    primaryColor.copy(alpha = 0.95f),
                    primaryColor.copy(alpha = 0.55f),
                ),
                center = Offset(center.x - coreRadius * 0.18f, center.y - coreRadius * 0.18f),
                radius = coreRadius * 1.15f,
            ),
            radius = coreRadius,
            center = center,
        )
    }
}
