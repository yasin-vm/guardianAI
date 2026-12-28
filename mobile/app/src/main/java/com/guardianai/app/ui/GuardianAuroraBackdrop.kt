package com.guardianai.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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

private val SanctuaryNavyTop = Color(0xFF091221)
private val SanctuaryNavyBase = Color(0xFF0B1628)
private val SanctuaryNavyBottom = Color(0xFF0D1B2A)
private val SanctuaryGlowCore = Color(0xFF0F3D3E)

private val PetalEmeraldStart = Color(0xFF10B981)
private val PetalEmeraldEnd = Color(0xFF2DD4BF)
private val PetalGoldStart = Color(0xFFF59E0B)
private val PetalGoldEnd = Color(0xFFFBBF24)

/**
 * Minimalist, wave-free "Calm Glass Shield & Sanctuary" backdrop.
 * Deep twilight navy (#0B1628) with a subtle static vertical gradient and one
 * ultra-soft ambient radial glow (#0F3D3E -> transparent) centered behind the emblem.
 */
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
                        SanctuaryGlowCore.copy(alpha = 0.72f * glowAlpha.coerceIn(0f, 1f)),
                        SanctuaryGlowCore.copy(alpha = 0.22f * glowAlpha.coerceIn(0f, 1f)),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.42f),
                    radius = w.coerceAtLeast(h) * 0.46f,
                ),
                center = Offset(w * 0.5f, h * 0.42f),
                radius = w.coerceAtLeast(h) * 0.46f,
            )
        }
        content()
    }
}

/**
 * Symmetrical interlocking rounded-shield petals/arcs (emerald left, warm gold right)
 * framing a tiny clean center leaf/spark core.
 */
@Composable
fun GuardianShieldMark(
    size: Dp = 64.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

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

        drawPath(path = leftPetal, brush = emeraldBrush, alpha = 0.24f)
        drawPath(path = rightPetal, brush = goldBrush, alpha = 0.22f)

        val strokeWidth = w * 0.064f
        drawPath(
            path = leftArc,
            brush = emeraldBrush,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = rightArc,
            brush = goldBrush,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Clean center leaf/spark core
        val core = Path().apply {
            moveTo(w * 0.50f, h * 0.38f)
            cubicTo(w * 0.60f, h * 0.48f, w * 0.60f, h * 0.60f, w * 0.50f, h * 0.68f)
            cubicTo(w * 0.40f, h * 0.60f, w * 0.40f, h * 0.48f, w * 0.50f, h * 0.38f)
            close()
        }
        drawPath(
            path = core,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFCCFBF1), PetalEmeraldStart),
                startY = h * 0.38f,
                endY = h * 0.68f,
            ),
        )
    }
}
