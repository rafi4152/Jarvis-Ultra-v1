package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    pulseEnabled: Boolean = true,
    size: Dp = 240.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val sphere = remember { FibonacciSphere() }

    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    var angleY by remember { mutableFloatStateOf(0f) }
    var angleX by remember { mutableFloatStateOf(0.22f) }
    var smoothedAudio by remember { mutableFloatStateOf(0f) }
    var radiusScale by remember { mutableFloatStateOf(1f) }
    var dotScale by remember { mutableFloatStateOf(1f) }
    var orbAlpha by remember { mutableFloatStateOf(0.55f) }
    var elapsedTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = frameNanos
                elapsedTime += dt

                val audioDamp = 1f - exp(-14f * dt)
                smoothedAudio += (currentAudio - smoothedAudio) * audioDamp
                val activePulse = if (currentPulse) 1f else 0f

                val (targetSpeedY, targetRadiusScale, targetDotScale, targetAlpha) = when (currentState) {
                    OrbState.STANDBY -> listOf(0.26f, 1f + sin(elapsedTime * 1.6f) * 0.028f * activePulse, 1f, 0.58f)
                    OrbState.LISTENING -> listOf(0.60f + smoothedAudio * 0.4f, 1.04f + smoothedAudio * 0.22f * activePulse, 1f + smoothedAudio * 0.18f * activePulse, 0.95f)
                    OrbState.THINKING -> listOf(1.75f, 0.94f + sin(elapsedTime * 5f) * 0.03f * activePulse, 0.78f, 0.90f)
                    OrbState.SPEAKING -> listOf(0.85f + smoothedAudio * 0.5f, 1.05f + smoothedAudio * 0.32f * activePulse, 1f + smoothedAudio * 0.52f * activePulse, 1f)
                }

                val paramDamp = 1f - exp(-8f * dt)
                radiusScale += (targetRadiusScale - radiusScale) * paramDamp
                dotScale += (targetDotScale - dotScale) * paramDamp
                orbAlpha += (targetAlpha - orbAlpha) * paramDamp

                angleY = (angleY + targetSpeedY * dt) % (2f * PI.toFloat())
                angleX = 0.22f + sin(elapsedTime * 0.4f) * 0.09f
            }
        }
    }

    val tapMod = if (onClick != null) {
        Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) }
    } else Modifier

    Canvas(modifier = modifier.size(size).then(tapMod)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val baseRadius = (this.size.minDimension * 0.34f) * radiusScale
        val baseDotPx = this.size.minDimension * 0.0072f * dotScale

        // Soft aurora halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.accent.copy(alpha = 0.22f * orbAlpha), Color.Transparent),
                center = Offset(cx, cy),
                radius = this.size.minDimension * 0.48f
            ),
            radius = this.size.minDimension * 0.48f,
            center = Offset(cx, cy)
        )

        val projected = ArrayList<FibonacciSphere.ProjectedPoint>(sphere.points.size)
        for (p in sphere.points) {
            projected.add(sphere.project(p, angleY, angleX, baseRadius, cx, cy))
        }
        projected.sortBy { it.depth }

        for (pt in projected) {
            val depthNorm = ((pt.depth + 1f) * 0.5f).coerceIn(0f, 1f)
            val radius = baseDotPx * (0.45f + 0.85f * depthNorm) * pt.perspective
            val alpha = ((0.20f + 0.80f * depthNorm) * orbAlpha).coerceIn(0.06f, 1f)
            val dotColor = lerp(palette.accentAlt, palette.accent, depthNorm)
            drawCircle(color = dotColor.copy(alpha = alpha), radius = radius, center = Offset(pt.screenX, pt.screenY))
        }
    }
}
