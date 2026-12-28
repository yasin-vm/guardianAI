package com.guardianai.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private val AuroraBgTop = Color(0xFF061017)
private val AuroraBgMid = Color(0xFF091E24)
private val AuroraBgBottom = Color(0xFF0B2827)

private val AuroraEmerald = Color(0xFF10B981)
private val AuroraTeal = Color(0xFF14B8A6)
private val AuroraSky = Color(0xFF38BDF8)
private val AuroraMint = Color(0xFF2DD4BF)

/**
 * 100% original "Aurora Calm" backdrop rendered with pure Compose Canvas.
 * Three staggered sine-wave aurora light ribbons drift softly over a deep twilight gradient.
 */
@Composable
fun GuardianAuroraBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "aurora_calm")
    val phase1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "aurora_phase_1",
    )
    val phase2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 19_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "aurora_phase_2",
    )
    val phase3 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "aurora_phase_3",
    )
    val glowPulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "aurora_glow_pulse",
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Deep twilight base gradient
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(AuroraBgTop, AuroraBgMid, AuroraBgBottom),
                    startY = 0f,
                    endY = h,
                ),
            )

            // Subtle breathing emerald vertical glow behind top brand mark
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AuroraEmerald.copy(alpha = 0.22f * glowPulse),
                        AuroraTeal.copy(alpha = 0.08f * glowPulse),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.20f),
                    radius = w * 0.68f,
                ),
                center = Offset(w * 0.5f, h * 0.20f),
                radius = w * 0.68f,
            )

            // 3 staggered flowing sine-wave aurora ribbons
            drawAuroraRibbon(
                width = w,
                height = h,
                baseY = h * 0.28f,
                amplitude = h * 0.055f,
                ribbonHeight = h * 0.26f,
                phase = phase1,
                frequency = 1.35f,
                color = AuroraEmerald,
                topAlpha = 0.20f,
            )
            drawAuroraRibbon(
                width = w,
                height = h,
                baseY = h * 0.44f,
                amplitude = h * 0.065f,
                ribbonHeight = h * 0.30f,
                phase = -phase2 + 1.2f,
                frequency = 1.15f,
                color = AuroraTeal,
                topAlpha = 0.16f,
            )
            drawAuroraRibbon(
                width = w,
                height = h,
                baseY = h * 0.60f,
                amplitude = h * 0.048f,
                ribbonHeight = h * 0.28f,
                phase = phase3 + 2.4f,
                frequency = 1.55f,
                color = AuroraSky,
                topAlpha = 0.12f,
            )
        }
        content()
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAuroraRibbon(
    width: Float,
    height: Float,
    baseY: Float,
    amplitude: Float,
    ribbonHeight: Float,
    phase: Float,
    frequency: Float,
    color: Color,
    topAlpha: Float,
) {
    val steps = 40
    val path = Path().apply {
        val startWave = sin(phase.toDouble()).toFloat() * amplitude
        moveTo(0f, baseY + startWave)
        for (i in 1..steps) {
            val t = i.toFloat() / steps.toFloat()
            val x = width * t
            val y = baseY +
                sin((t * 2.0 * PI * frequency + phase)).toFloat() * amplitude +
                sin((t * 2.0 * PI * 0.6 - phase * 0.7)).toFloat() * (amplitude * 0.35f)
            lineTo(x, y)
        }
        lineTo(width, (baseY + ribbonHeight).coerceAtMost(height))
        lineTo(0f, (baseY + ribbonHeight).coerceAtMost(height))
        close()
    }
    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                color.copy(alpha = topAlpha),
                color.copy(alpha = topAlpha * 0.38f),
                Color.Transparent,
            ),
            startY = baseY - amplitude,
            endY = (baseY + ribbonHeight).coerceAtMost(height),
        ),
    )
}

/**
 * Crisp geometric GuardianAI shield emblem with curved wave and check mark.
 */
@Composable
fun GuardianShieldMark(
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.08f)
            lineTo(w * 0.88f, h * 0.22f)
            lineTo(w * 0.88f, h * 0.50f)
            cubicTo(w * 0.88f, h * 0.74f, w * 0.72f, h * 0.89f, w * 0.50f, h * 0.96f)
            cubicTo(w * 0.28f, h * 0.89f, w * 0.12f, h * 0.74f, w * 0.12f, h * 0.50f)
            lineTo(w * 0.12f, h * 0.22f)
            close()
        }

        drawPath(
            path = shield,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0D2B30), Color(0xFF071A20)),
                start = Offset.Zero,
                end = Offset(w, h),
            ),
        )
        drawPath(
            path = shield,
            brush = Brush.linearGradient(
                colors = listOf(AuroraMint, AuroraEmerald),
                start = Offset(w * 0.2f, h * 0.1f),
                end = Offset(w * 0.85f, h * 0.92f),
            ),
            style = Stroke(width = w * 0.058f, join = StrokeJoin.Round),
        )

        val wave = Path().apply {
            moveTo(w * 0.26f, h * 0.58f)
            cubicTo(w * 0.36f, h * 0.49f, w * 0.44f, h * 0.66f, w * 0.52f, h * 0.58f)
            cubicTo(w * 0.60f, h * 0.50f, w * 0.67f, h * 0.57f, w * 0.74f, h * 0.52f)
        }
        drawPath(
            path = wave,
            color = AuroraMint,
            style = Stroke(width = w * 0.045f, cap = StrokeCap.Round),
        )

        val check = Path().apply {
            moveTo(w * 0.34f, h * 0.45f)
            lineTo(w * 0.46f, h * 0.56f)
            lineTo(w * 0.68f, h * 0.34f)
        }
        drawPath(
            path = check,
            color = AuroraEmerald,
            style = Stroke(
                width = w * 0.068f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
