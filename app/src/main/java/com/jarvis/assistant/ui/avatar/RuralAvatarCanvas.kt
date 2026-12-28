package com.jarvis.assistant.ui.avatar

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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * High-craft 60fps native Compose Canvas animated rural animal avatars:
 * 4 Cats (Ginger, White, Tuxedo, Calico), Rooster, Duck, Parrot, Cow, Goat, Rabbit, Dog, and 3D Orb.
 * Features breathing, natural blinking, listening sound ripples, thinking sparkles, and speaking lip-sync.
 */
@Composable
fun RuralAvatarView(
    avatar: AvatarId,
    state: OrbState,
    audioLevel: Float,
    size: Dp = 230.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (avatar == AvatarId.ORB) {
        JarvisOrb(state = state, audioLevel = audioLevel, size = size, onClick = onClick, modifier = modifier)
        return
    }

    val currentState by rememberUpdatedState(state)
    val currentAudio by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    var t by remember { mutableFloatStateOf(0f) }
    var smoothAudio by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) { last = now; return@withFrameNanos }
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                t += dt
                val damp = 1f - exp(-15f * dt)
                smoothAudio += (currentAudio - smoothAudio) * damp
            }
        }
    }

    val tapMod = if (onClick != null) {
        Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) }
    } else Modifier

    Canvas(modifier = modifier.size(size).then(tapMod)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.30f

        val breathY = sin(t * 2.2f) * (r * 0.035f)
        val blinkPhase = t % 4.2f
        val isBlinking = blinkPhase > 4.02f
        val mouthOpen = if (currentState == OrbState.SPEAKING) (0.15f + smoothAudio * 0.85f).coerceIn(0f, 1f) else 0f

        // 1. Aurora state glow ring
        val glowColor = when (currentState) {
            OrbState.STANDBY -> Color(0xFF38BDF8)
            OrbState.LISTENING -> Color(0xFF2DD4BF)
            OrbState.THINKING -> Color(0xFFF59E0B)
            OrbState.SPEAKING -> Color(0xFFA855F7)
        }
        val haloRadius = r * (1.42f + smoothAudio * 0.25f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = 0.30f), Color.Transparent),
                center = Offset(cx, cy),
                radius = haloRadius
            ),
            radius = haloRadius,
            center = Offset(cx, cy)
        )

        // Listening sound ripple rings
        if (currentState == OrbState.LISTENING || currentState == OrbState.SPEAKING) {
            val ripple = (t * 1.4f) % 1f
            drawCircle(
                color = glowColor.copy(alpha = (1f - ripple) * 0.45f),
                radius = r * (1.08f + ripple * 0.45f),
                center = Offset(cx, cy),
                style = Stroke(width = 3.5f)
            )
        }

        // Thinking orbiting sparkles
        if (currentState == OrbState.THINKING) {
            for (i in 0 until 3) {
                val ang = t * 3.6f + i * (2f * PI.toFloat() / 3f)
                val sx = cx + cos(ang) * r * 1.28f
                val sy = cy + sin(ang) * r * 1.28f
                drawCircle(color = Color(0xFFFBBF24), radius = r * 0.08f, center = Offset(sx, sy))
            }
        }

        // Circular badge frame
        drawCircle(
            color = Color(0xFF10192D),
            radius = r * 1.15f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = glowColor.copy(alpha = 0.72f),
            radius = r * 1.15f,
            center = Offset(cx, cy),
            style = Stroke(width = 4.5f)
        )

        val headY = cy + breathY
        when (avatar) {
            AvatarId.GINGER_CAT -> drawCat(cx, headY, r, Color(0xFFF97316), Color(0xFFFED7AA), Color(0xFFC2410C), isBlinking, mouthOpen, t)
            AvatarId.WHITE_CAT -> drawCat(cx, headY, r, Color(0xFFF8FAFC), Color(0xFFFBCFE8), Color(0xFFCBD5E1), isBlinking, mouthOpen, t)
            AvatarId.TUXEDO_CAT -> drawCat(cx, headY, r, Color(0xFF1E293B), Color(0xFFF8FAFC), Color(0xFF0F172A), isBlinking, mouthOpen, t, eyeColor = Color(0xFFFDE047))
            AvatarId.CALICO_CAT -> drawCat(cx, headY, r, Color(0xFFFEF3C7), Color(0xFFF97316), Color(0xFF1E293B), isBlinking, mouthOpen, t, calico = true)
            AvatarId.ROOSTER -> drawRooster(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.DUCK -> drawDuck(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.PARROT -> drawParrot(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.COW -> drawCow(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.GOAT -> drawGoat(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.RABBIT -> drawRabbit(cx, headY, r, isBlinking, mouthOpen, t)
            AvatarId.DOG -> drawDog(cx, headY, r, isBlinking, mouthOpen)
            AvatarId.ORB -> Unit
        }
    }
}

private fun DrawScope.drawEyes(cx: Float, cy: Float, r: Float, isBlinking: Boolean, eyeColor: Color = Color(0xFF0F172A)) {
    val dx = r * 0.28f
    val ey = cy - r * 0.06f
    if (isBlinking) {
        drawLine(eyeColor, Offset(cx - dx - r * 0.09f, ey), Offset(cx - dx + r * 0.09f, ey), strokeWidth = r * 0.06f, cap = StrokeCap.Round)
        drawLine(eyeColor, Offset(cx + dx - r * 0.09f, ey), Offset(cx + dx + r * 0.09f, ey), strokeWidth = r * 0.06f, cap = StrokeCap.Round)
    } else {
        drawCircle(eyeColor, r * 0.105f, Offset(cx - dx, ey))
        drawCircle(eyeColor, r * 0.105f, Offset(cx + dx, ey))
        drawCircle(Color.White, r * 0.036f, Offset(cx - dx - r * 0.03f, ey - r * 0.03f))
        drawCircle(Color.White, r * 0.036f, Offset(cx + dx - r * 0.03f, ey - r * 0.03f))
    }
}

private fun DrawScope.drawCat(
    cx: Float, cy: Float, r: Float,
    fur: Color, inner: Color, stripe: Color,
    blink: Boolean, mouthOpen: Float, t: Float,
    eyeColor: Color = Color(0xFF0F172A), calico: Boolean = false
) {
    val earTwitch = sin(t * 1.8f) * r * 0.02f
    // Ears
    val leftEar = Path().apply {
        moveTo(cx - r * 0.62f, cy - r * 0.22f)
        lineTo(cx - r * 0.50f, cy - r * 0.92f + earTwitch)
        lineTo(cx - r * 0.10f, cy - r * 0.56f)
        close()
    }
    val rightEar = Path().apply {
        moveTo(cx + r * 0.62f, cy - r * 0.22f)
        lineTo(cx + r * 0.50f, cy - r * 0.92f - earTwitch)
        lineTo(cx + r * 0.10f, cy - r * 0.56f)
        close()
    }
    drawPath(leftEar, fur)
    drawPath(rightEar, if (calico) stripe else fur)

    val leftIn = Path().apply {
        moveTo(cx - r * 0.50f, cy - r * 0.30f)
        lineTo(cx - r * 0.44f, cy - r * 0.72f + earTwitch)
        lineTo(cx - r * 0.20f, cy - r * 0.52f)
        close()
    }
    val rightIn = Path().apply {
        moveTo(cx + r * 0.50f, cy - r * 0.30f)
        lineTo(cx + r * 0.44f, cy - r * 0.72f - earTwitch)
        lineTo(cx + r * 0.20f, cy - r * 0.52f)
        close()
    }
    drawPath(leftIn, Color(0xFFFDA4AF))
    drawPath(rightIn, Color(0xFFFDA4AF))

    // Head
    drawCircle(fur, r * 0.72f, Offset(cx, cy + r * 0.05f))

    if (calico) {
        drawCircle(inner, r * 0.28f, Offset(cx - r * 0.34f, cy - r * 0.22f))
        drawCircle(stripe, r * 0.22f, Offset(cx + r * 0.36f, cy - r * 0.26f))
    } else {
        // Forehead tabby stripes
        drawLine(stripe, Offset(cx, cy - r * 0.60f), Offset(cx, cy - r * 0.34f), r * 0.06f, StrokeCap.Round)
        drawLine(stripe, Offset(cx - r * 0.16f, cy - r * 0.56f), Offset(cx - r * 0.12f, cy - r * 0.36f), r * 0.05f, StrokeCap.Round)
        drawLine(stripe, Offset(cx + r * 0.16f, cy - r * 0.56f), Offset(cx + r * 0.12f, cy - r * 0.36f), r * 0.05f, StrokeCap.Round)
    }

    // Muzzle
    drawOval(inner.copy(alpha = 0.85f), Offset(cx - r * 0.28f, cy + r * 0.12f), Size(r * 0.56f, r * 0.34f))
    drawEyes(cx, cy, r, blink, eyeColor)

    // Pink nose
    drawCircle(Color(0xFFFB7185), r * 0.085f, Offset(cx, cy + r * 0.17f))

    // Mouth (lip-sync!)
    if (mouthOpen > 0.08f) {
        drawOval(Color(0xFFBE123C), Offset(cx - r * 0.11f, cy + r * 0.26f), Size(r * 0.22f, r * (0.08f + mouthOpen * 0.18f)))
    } else {
        drawLine(Color(0xFF475569), Offset(cx, cy + r * 0.24f), Offset(cx - r * 0.09f, cy + r * 0.33f), 4f, StrokeCap.Round)
        drawLine(Color(0xFF475569), Offset(cx, cy + r * 0.24f), Offset(cx + r * 0.09f, cy + r * 0.33f), 4f, StrokeCap.Round)
    }

    // Whiskers
    val wColor = Color(0xFF94A3B8)
    for (dir in listOf(-1f, 1f)) {
        drawLine(wColor, Offset(cx + dir * r * 0.34f, cy + r * 0.16f), Offset(cx + dir * r * 0.82f, cy + r * 0.10f), 3.5f, StrokeCap.Round)
        drawLine(wColor, Offset(cx + dir * r * 0.36f, cy + r * 0.25f), Offset(cx + dir * r * 0.84f, cy + r * 0.28f), 3.5f, StrokeCap.Round)
    }
}

private fun DrawScope.drawRooster(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    // Red comb
    val red = Color(0xFFEF4444)
    drawCircle(red, r * 0.22f, Offset(cx, cy - r * 0.72f))
    drawCircle(red, r * 0.17f, Offset(cx - r * 0.20f, cy - r * 0.64f))
    drawCircle(red, r * 0.17f, Offset(cx + r * 0.20f, cy - r * 0.64f))
    // Head
    drawCircle(Color(0xFFFFFBEB), r * 0.68f, Offset(cx, cy + r * 0.04f))
    // Wattles
    drawOval(red, Offset(cx - r * 0.18f, cy + r * 0.32f), Size(r * 0.16f, r * 0.28f))
    drawOval(red, Offset(cx + r * 0.02f, cy + r * 0.32f), Size(r * 0.16f, r * 0.28f))
    drawEyes(cx, cy, r, blink)
    // Beak
    val beak = Path().apply {
        moveTo(cx - r * 0.18f, cy + r * 0.14f)
        lineTo(cx + r * 0.18f, cy + r * 0.14f)
        lineTo(cx, cy + r * (0.36f + mouthOpen * 0.14f))
        close()
    }
    drawPath(beak, Color(0xFFF59E0B))
}

private fun DrawScope.drawDuck(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    drawCircle(Color(0xFFFACC15), r * 0.70f, Offset(cx, cy + r * 0.04f))
    // Cute head tuft
    drawOval(Color(0xFFEAB308), Offset(cx - r * 0.08f, cy - r * 0.84f), Size(r * 0.16f, r * 0.24f))
    drawEyes(cx, cy, r, blink)
    // Wide orange bill
    drawRoundRect(
        color = Color(0xFFF97316),
        topLeft = Offset(cx - r * 0.30f, cy + r * 0.14f),
        size = Size(r * 0.60f, r * (0.24f + mouthOpen * 0.14f)),
        cornerRadius = CornerRadius(r * 0.16f, r * 0.16f)
    )
}

private fun DrawScope.drawParrot(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    drawCircle(Color(0xFF22C55E), r * 0.70f, Offset(cx, cy + r * 0.04f))
    // Red neck ring
    drawArc(Color(0xFFEF4444), 20f, 140f, false, Offset(cx - r * 0.56f, cy + r * 0.24f), Size(r * 1.12f, r * 0.55f), style = Stroke(width = r * 0.11f, cap = StrokeCap.Round))
    drawEyes(cx, cy, r, blink)
    // Curved red beak
    val beak = Path().apply {
        moveTo(cx - r * 0.18f, cy + r * 0.10f)
        lineTo(cx + r * 0.18f, cy + r * 0.10f)
        lineTo(cx, cy + r * (0.42f + mouthOpen * 0.12f))
        close()
    }
    drawPath(beak, Color(0xFFDC2626))
}

private fun DrawScope.drawCow(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    // Horns
    drawOval(Color(0xFFD6D3D1), Offset(cx - r * 0.56f, cy - r * 0.76f), Size(r * 0.18f, r * 0.34f))
    drawOval(Color(0xFFD6D3D1), Offset(cx + r * 0.38f, cy - r * 0.76f), Size(r * 0.18f, r * 0.34f))
    // Ears
    drawOval(Color(0xFFF1F5F9), Offset(cx - r * 0.92f, cy - r * 0.32f), Size(r * 0.36f, r * 0.20f))
    drawOval(Color(0xFFF1F5F9), Offset(cx + r * 0.56f, cy - r * 0.32f), Size(r * 0.36f, r * 0.20f))
    // Head + Black patch
    drawCircle(Color(0xFFF8FAFC), r * 0.68f, Offset(cx, cy + r * 0.02f))
    drawCircle(Color(0xFF1E293B), r * 0.26f, Offset(cx - r * 0.28f, cy - r * 0.20f))
    drawEyes(cx, cy, r, blink)
    // Big pink muzzle
    drawRoundRect(
        color = Color(0xFFFBCFE8),
        topLeft = Offset(cx - r * 0.44f, cy + r * 0.14f),
        size = Size(r * 0.88f, r * (0.42f + mouthOpen * 0.12f)),
        cornerRadius = CornerRadius(r * 0.22f, r * 0.22f)
    )
    drawCircle(Color(0xFFBE185D), r * 0.055f, Offset(cx - r * 0.16f, cy + r * 0.30f))
    drawCircle(Color(0xFFBE185D), r * 0.055f, Offset(cx + r * 0.16f, cy + r * 0.30f))
}

private fun DrawScope.drawGoat(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    drawOval(Color(0xFF94A3B8), Offset(cx - r * 0.44f, cy - r * 0.84f), Size(r * 0.16f, r * 0.38f))
    drawOval(Color(0xFF94A3B8), Offset(cx + r * 0.28f, cy - r * 0.84f), Size(r * 0.16f, r * 0.38f))
    drawOval(Color(0xFFCBD5E1), Offset(cx - r * 0.88f, cy - r * 0.24f), Size(r * 0.34f, r * 0.18f))
    drawOval(Color(0xFFCBD5E1), Offset(cx + r * 0.54f, cy - r * 0.24f), Size(r * 0.34f, r * 0.18f))
    drawOval(Color(0xFFE2E8F0), Offset(cx - r * 0.58f, cy - r * 0.58f), Size(r * 1.16f, r * 1.28f))
    // Beard
    val beard = Path().apply {
        moveTo(cx - r * 0.16f, cy + r * 0.60f)
        lineTo(cx + r * 0.16f, cy + r * 0.60f)
        lineTo(cx, cy + r * 0.90f)
        close()
    }
    drawPath(beard, Color(0xFF94A3B8))
    drawEyes(cx, cy, r, blink)
    if (mouthOpen > 0.08f) {
        drawOval(Color(0xFFBE123C), Offset(cx - r * 0.12f, cy + r * 0.32f), Size(r * 0.24f, r * (0.08f + mouthOpen * 0.15f)))
    }
}

private fun DrawScope.drawRabbit(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float, t: Float) {
    val sway = sin(t * 2f) * r * 0.03f
    drawOval(Color(0xFFFCE7F3), Offset(cx - r * 0.42f + sway, cy - r * 1.05f), Size(r * 0.28f, r * 0.72f))
    drawOval(Color(0xFFFCE7F3), Offset(cx + r * 0.14f - sway, cy - r * 1.05f), Size(r * 0.28f, r * 0.72f))
    drawOval(Color(0xFFF9A8D4), Offset(cx - r * 0.36f + sway, cy - r * 0.95f), Size(r * 0.16f, r * 0.50f))
    drawOval(Color(0xFFF9A8D4), Offset(cx + r * 0.20f - sway, cy - r * 0.95f), Size(r * 0.16f, r * 0.50f))
    drawCircle(Color(0xFFFDF2F8), r * 0.66f, Offset(cx, cy + r * 0.10f))
    drawEyes(cx, cy + r * 0.06f, r, blink)
    drawCircle(Color(0xFFF43F5E), r * 0.075f, Offset(cx, cy + r * 0.22f))
    if (mouthOpen > 0.08f) {
        drawOval(Color(0xFFBE123C), Offset(cx - r * 0.10f, cy + r * 0.32f), Size(r * 0.20f, r * (0.08f + mouthOpen * 0.16f)))
    }
}

private fun DrawScope.drawDog(cx: Float, cy: Float, r: Float, blink: Boolean, mouthOpen: Float) {
    // Floppy ears
    drawOval(Color(0xFF92400E), Offset(cx - r * 0.86f, cy - r * 0.26f), Size(r * 0.34f, r * 0.64f))
    drawOval(Color(0xFF92400E), Offset(cx + r * 0.52f, cy - r * 0.26f), Size(r * 0.34f, r * 0.64f))
    drawCircle(Color(0xFFD97706), r * 0.68f, Offset(cx, cy + r * 0.04f))
    drawOval(Color(0xFFFEF3C7), Offset(cx - r * 0.32f, cy + r * 0.12f), Size(r * 0.64f, r * 0.42f))
    drawEyes(cx, cy, r, blink)
    drawOval(Color(0xFF1E293B), Offset(cx - r * 0.13f, cy + r * 0.14f), Size(r * 0.26f, r * 0.17f))
    // Happy tongue when speaking
    if (mouthOpen > 0.08f) {
        drawOval(Color(0xFFFB7185), Offset(cx - r * 0.11f, cy + r * 0.34f), Size(r * 0.22f, r * (0.14f + mouthOpen * 0.20f)))
    }
}
