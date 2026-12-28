package com.guardianai.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val SanctuaryNavyTop = Color(0xFF050C14)
internal val SanctuaryNavyBase = Color(0xFF061017)
internal val SanctuaryNavyBottom = Color(0xFF0A1926)

private val SanctuaryGlowEmerald = Color(0xFF0F4C45)
private val SanctuaryGlowGold = Color(0xFF3E2D12)

internal val PetalEmeraldStart = Color(0xFF10B981)
internal val PetalEmeraldEnd = Color(0xFF2DD4BF)
internal val PetalGoldStart = Color(0xFFF59E0B)
internal val PetalGoldEnd = Color(0xFFFBBF24)

@Composable
fun GuardianAuroraBackdrop(
    modifier: Modifier = Modifier,
    glowAlpha: Float = 0.85f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val clampedGlow = glowAlpha.coerceIn(0f, 1f)
            val maxDim = w.coerceAtLeast(h)

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(SanctuaryNavyTop, SanctuaryNavyBase, SanctuaryNavyBottom),
                    startY = 0f,
                    endY = h,
                ),
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        SanctuaryGlowEmerald.copy(alpha = 0.78f * clampedGlow),
                        SanctuaryGlowEmerald.copy(alpha = 0.24f * clampedGlow),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.44f, h * 0.41f),
                    radius = maxDim * 0.44f,
                ),
                center = Offset(w * 0.44f, h * 0.41f),
                radius = maxDim * 0.44f,
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        SanctuaryGlowGold.copy(alpha = 0.42f * clampedGlow),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.62f, h * 0.45f),
                    radius = maxDim * 0.34f,
                ),
                center = Offset(w * 0.62f, h * 0.45f),
                radius = maxDim * 0.34f,
            )
        }
        content()
    }
}

@Composable
fun GuardianShieldMark(
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
) {
    val measure = remember { PathMeasure() }
    val dst = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        drawGuardianShield(
            arcProgress = 1f,
            coreAlpha = 1f,
            sheenProgress = 0f,
            measure = measure,
            dst = dst,
        )
    }
}

internal fun DrawScope.drawGuardianShield(
    arcProgress: Float,
    coreAlpha: Float,
    sheenProgress: Float,
    measure: PathMeasure,
    dst: Path,
) {
    val w = size.width
    val h = size.height

    val leftArc = Path().apply {
        moveTo(w * 0.50f, h * 0.14f)
        cubicTo(w * 0.24f, h * 0.18f, w * 0.14f, h * 0.34f, w * 0.16f, h * 0.54f)
        cubicTo(w * 0.18f, h * 0.74f, w * 0.32f, h * 0.87f, w * 0.50f, h * 0.92f)
    }
    val rightArc = Path().apply {
        moveTo(w * 0.50f, h * 0.14f)
        cubicTo(w * 0.76f, h * 0.18f, w * 0.86f, h * 0.34f, w * 0.84f, h * 0.54f)
        cubicTo(w * 0.82f, h * 0.74f, w * 0.68f, h * 0.87f, w * 0.50f, h * 0.92f)
    }

    val leftPetal = Path().apply {
        addPath(leftArc)
        cubicTo(w * 0.36f, h * 0.76f, w * 0.32f, h * 0.50f, w * 0.50f, h * 0.14f)
        close()
    }
    val rightPetal = Path().apply {
        addPath(rightArc)
        cubicTo(w * 0.64f, h * 0.76f, w * 0.68f, h * 0.50f, w * 0.50f, h * 0.14f)
        close()
    }

    val fullShield = Path().apply {
        addPath(leftPetal)
        addPath(rightPetal)
    }

    val emeraldBrush = Brush.linearGradient(
        colors = listOf(PetalEmeraldEnd, PetalEmeraldStart),
        start = Offset(w * 0.20f, h * 0.16f),
        end = Offset(w * 0.50f, h * 0.90f),
    )
    val goldBrush = Brush.linearGradient(
        colors = listOf(PetalGoldEnd, PetalGoldStart),
        start = Offset(w * 0.80f, h * 0.16f),
        end = Offset(w * 0.50f, h * 0.90f),
    )

    if (arcProgress > 0.15f) {
        val petalAlpha = ((arcProgress - 0.15f) / 0.85f).coerceIn(0f, 1f)
        drawPath(path = leftPetal, brush = emeraldBrush, alpha = 0.24f * petalAlpha)
        drawPath(path = rightPetal, brush = goldBrush, alpha = 0.22f * petalAlpha)
    }

    val strokeWidth = w * 0.062f
    if (arcProgress > 0f) {
        drawTrimmedShieldArc(leftArc, arcProgress, emeraldBrush, strokeWidth, measure, dst)
        drawTrimmedShieldArc(rightArc, arcProgress, goldBrush, strokeWidth, measure, dst)
    }

    if (coreAlpha > 0f) {
        val core = Path().apply {
            moveTo(w * 0.50f, h * 0.38f)
            cubicTo(w * 0.60f, h * 0.48f, w * 0.60f, h * 0.60f, w * 0.50f, h * 0.68f)
            cubicTo(w * 0.40f, h * 0.60f, w * 0.40f, h * 0.48f, w * 0.50f, h * 0.38f)
            close()
        }
        drawPath(
            path = core,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFE6FFFA), PetalEmeraldEnd, PetalEmeraldStart),
                startY = h * 0.38f,
                endY = h * 0.68f,
            ),
            alpha = coreAlpha,
        )
    }

    if (sheenProgress in 0.01f..0.99f) {
        val sheenX = -w * 0.4f + (w * 1.8f * sheenProgress)
        clipPath(fullShield) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.26f),
                        Color.Transparent,
                    ),
                    start = Offset(sheenX - w * 0.18f, 0f),
                    end = Offset(sheenX + w * 0.18f, h),
                ),
            )
        }
    }
}

private fun DrawScope.drawTrimmedShieldArc(
    source: Path,
    fraction: Float,
    brush: Brush,
    strokeWidth: Float,
    measure: PathMeasure,
    dst: Path,
) {
    measure.setPath(source, false)
    dst.reset()
    val stop = measure.length * fraction.coerceIn(0f, 1f)
    if (stop <= 0f) return
    measure.getSegment(0f, stop, dst, true)
    drawPath(
        path = dst,
        brush = brush,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
