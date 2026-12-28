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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val CosmicNavyTop = Color(0xFF030814)
internal val CosmicNavyBase = Color(0xFF050E21)
internal val CosmicNavyBottom = Color(0xFF01040A)

internal val CyberCyan = Color(0xFF00F5FF)
internal val ElectricBlue = Color(0xFF0077B6)
internal val DeepIndigo = Color(0xFF03045E)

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

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(CosmicNavyTop, CosmicNavyBase, CosmicNavyBottom),
                    startY = 0f,
                    endY = h,
                ),
            )

            // Dynamic background cyan/purple nebula ribbons
            val pathPurple = Path().apply {
                moveTo(0f, h * 0.75f)
                cubicTo(w * 0.25f, h * 0.65f, w * 0.6f, h * 0.88f, w, h * 0.68f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = pathPurple,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0x229D4EDD), Color(0x00000000)),
                    startY = h * 0.65f,
                    endY = h,
                ),
            )

            val pathCyan = Path().apply {
                moveTo(0f, h * 0.55f)
                cubicTo(w * 0.3f, h * 0.72f, w * 0.7f, h * 0.48f, w, h * 0.62f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = pathCyan,
                brush = Brush.verticalGradient(
                    colors = listOf(CyberCyan.copy(alpha = 0.18f * clampedGlow), Color.Transparent),
                    startY = h * 0.48f,
                    endY = h * 0.95f,
                ),
            )

            // Center ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ElectricBlue.copy(alpha = 0.65f * clampedGlow),
                        Color(0xFF003049).copy(alpha = 0.25f * clampedGlow),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.42f),
                    radius = w * 0.6f,
                ),
                center = Offset(w * 0.5f, h * 0.42f),
                radius = w * 0.6f,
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
        drawCyberShield(
            shieldProgress = 1f,
            innerProgress = 1f,
            ringProgress = 1f,
            measure = measure,
            dst = dst,
        )
    }
}

internal fun DrawScope.drawCyberShield(
    shieldProgress: Float,
    innerProgress: Float,
    ringProgress: Float,
    measure: PathMeasure,
    dst: Path,
) {
    val w = size.width
    val h = size.height

    // Orbiting light ring
    if (ringProgress > 0f) {
        val orbitPath = Path().apply {
            moveTo(w * 0.14f, h * 0.62f)
            cubicTo(w * 0.10f, h * 0.34f, w * 0.32f, h * 0.12f, w * 0.64f, h * 0.22f)
            cubicTo(w * 0.88f, h * 0.30f, w * 0.96f, h * 0.56f, w * 0.86f, h * 0.72f)
            cubicTo(w * 0.72f, h * 0.88f, w * 0.28f, h * 0.92f, w * 0.16f, h * 0.72f)
        }
        measure.setPath(orbitPath, false)
        dst.reset()
        val len = measure.length * ringProgress.coerceIn(0f, 1f)
        if (len > 0f) {
            measure.getSegment(0f, len, dst, true)
            drawPath(
                path = dst,
                brush = Brush.linearGradient(
                    colors = listOf(CyberCyan, ElectricBlue, Color.Transparent),
                    start = Offset(w * 0.15f, h * 0.6f),
                    end = Offset(w * 0.85f, h * 0.7f),
                ),
                style = Stroke(width = w * 0.042f, cap = StrokeCap.Round),
            )
        }
    }

    // Outer shield geometry
    val shieldPath = Path().apply {
        moveTo(w * 0.50f, h * 0.14f)
        lineTo(w * 0.82f, h * 0.22f)
        cubicTo(w * 0.82f, h * 0.54f, w * 0.72f, h * 0.82f, w * 0.50f, h * 0.94f)
        cubicTo(w * 0.28f, h * 0.82f, w * 0.18f, h * 0.54f, w * 0.18f, h * 0.22f)
        close()
    }

    if (shieldProgress > 0.1f) {
        measure.setPath(shieldPath, false)
        dst.reset()
        val len = measure.length * shieldProgress.coerceIn(0f, 1f)
        if (len > 0f) {
            measure.getSegment(0f, len, dst, true)
            drawPath(
                path = dst,
                brush = Brush.verticalGradient(
                    colors = listOf(CyberCyan, ElectricBlue),
                    startY = h * 0.14f,
                    endY = h * 0.94f,
                ),
                style = Stroke(width = w * 0.038f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // Faint internal shield translucent backing
        drawPath(
            path = shieldPath,
            brush = Brush.verticalGradient(
                colors = listOf(CyberCyan.copy(alpha = 0.12f), DeepIndigo.copy(alpha = 0.15f)),
                startY = h * 0.14f,
                endY = h * 0.94f,
            ),
            alpha = shieldProgress,
        )
    }

    // Inner upwards caret/chevron logo
    if (innerProgress > 0f) {
        val chevronPath = Path().apply {
            moveTo(w * 0.50f, h * 0.32f)
            lineTo(w * 0.70f, h * 0.52f)
            lineTo(w * 0.60f, h * 0.56f)
            lineTo(w * 0.50f, h * 0.46f)
            lineTo(w * 0.40f, h * 0.56f)
            lineTo(w * 0.30f, h * 0.52f)
            close()
        }

        val innerArrow = Path().apply {
            moveTo(w * 0.50f, h * 0.54f)
            lineTo(w * 0.61f, h * 0.65f)
            lineTo(w * 0.50f, h * 0.60f)
            lineTo(w * 0.39f, h * 0.65f)
            close()
        }

        val sparkle = Path().apply {
            moveTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.53f, h * 0.72f)
            lineTo(w * 0.50f, h * 0.76f)
            lineTo(w * 0.47f, h * 0.72f)
            close()
        }

        drawPath(
            path = chevronPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.White, CyberCyan),
                startY = h * 0.32f,
                endY = h * 0.56f,
            ),
            alpha = innerProgress,
        )

        drawPath(
            path = innerArrow,
            brush = Brush.verticalGradient(
                colors = listOf(CyberCyan, ElectricBlue),
                startY = h * 0.54f,
                endY = h * 0.65f,
            ),
            alpha = innerProgress,
        )

        drawPath(
            path = sparkle,
            color = CyberCyan,
            alpha = innerProgress,
        )
    }
}
