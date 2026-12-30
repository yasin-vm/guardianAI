package com.guardianai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PhysicalWellbeingGuard
import com.guardianai.app.data.PhysicalWellbeingNudge
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun GuardianWellbeingCompanion(
    nudge: PhysicalWellbeingNudge,
    onDismiss: () -> Unit,
) {
    var visible by remember(nudge) { mutableStateOf(true) }
    LaunchedEffect(nudge, visible) {
        if (visible) {
            delay(520L)
            delay(5_000L)
            visible = false
        } else {
            delay(320L)
            onDismiss()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(520),
            ) + fadeIn(tween(420)) + scaleIn(
                initialScale = 0.88f,
                animationSpec = tween(420),
            ),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(320),
            ) + fadeOut(tween(280)),
        ) {
            Row(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .clickable { visible = false },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WalkingGuardianBuddy(
                    guard = nudge.guard,
                    modifier = Modifier
                        .size(78.dp, 90.dp)
                        .shadow(8.dp, RoundedCornerShape(28.dp)),
                )
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, GOLD.copy(alpha = 0.75f)),
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                modifier = Modifier.size(7.dp),
                                shape = CircleShape,
                                color = GOLD,
                            ) {}
                            Text(
                                text = "  GENTLE REMINDER",
                                style = MaterialTheme.typography.labelSmall,
                                color = TEAL,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = nudgeTitle(nudge.guard),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = friendlyMessage(nudge.guard),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WalkingGuardianBuddy(
    guard: PhysicalWellbeingGuard,
    modifier: Modifier = Modifier,
) {
    val walk by rememberInfiniteTransition(label = "guardian_walk").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "walking_phase",
    )
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Animated Guardian wellbeing reminder companion"
        },
    ) {
        val swing = sin(walk * (2f * PI).toFloat())
        val bounce = abs(sin(walk * PI.toFloat())) * size.height * 0.025f
        val centerX = size.width * 0.5f
        val headY = size.height * 0.27f + size.height * 0.006f - bounce
        val unit = size.minDimension

        drawCircle(
            color = TEAL.copy(alpha = 0.10f),
            radius = unit * 0.43f,
            center = Offset(centerX, size.height * 0.49f - bounce * 0.4f),
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(EMERALD, TEAL)),
            topLeft = Offset(size.width * 0.30f, size.height * 0.43f - bounce),
            size = Size(size.width * 0.40f, size.height * 0.36f),
            cornerRadius = CornerRadius(unit * 0.16f),
        )
        val shield = Path().apply {
            moveTo(centerX, size.height * 0.48f - bounce)
            lineTo(size.width * 0.62f, size.height * 0.53f - bounce)
            lineTo(size.width * 0.60f, size.height * 0.67f - bounce)
            quadraticTo(centerX, size.height * 0.75f - bounce, size.width * 0.40f, size.height * 0.67f - bounce)
            lineTo(size.width * 0.38f, size.height * 0.53f - bounce)
            close()
        }
        drawPath(shield, color = GOLD.copy(alpha = 0.78f), style = Stroke(width = unit * 0.025f))

        drawLine(
            color = TEAL,
            start = Offset(size.width * 0.31f, size.height * 0.51f - bounce),
            end = Offset(size.width * 0.20f, size.height * 0.63f - bounce),
            strokeWidth = unit * 0.09f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = TEAL,
            start = Offset(size.width * 0.69f, size.height * 0.51f - bounce),
            end = Offset(size.width * 0.80f, size.height * 0.62f - bounce),
            strokeWidth = unit * 0.09f,
            cap = StrokeCap.Round,
        )
        drawCircle(
            brush = Brush.linearGradient(listOf(EMERALD, Color(0xFF34D399))),
            radius = unit * 0.205f,
            center = Offset(centerX, headY),
        )
        drawCircle(
            color = GOLD,
            radius = unit * 0.214f,
            center = Offset(centerX, headY),
            style = Stroke(width = unit * 0.025f),
        )

        val blink = guard == PhysicalWellbeingGuard.EYE_REST && walk in 0.46f..0.54f
        val eyeY = headY
        if (blink) {
            drawLine(
                color = DARK_GREEN,
                start = Offset(size.width * 0.43f, eyeY),
                end = Offset(size.width * 0.47f, eyeY),
                strokeWidth = unit * 0.025f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = DARK_GREEN,
                start = Offset(size.width * 0.53f, eyeY),
                end = Offset(size.width * 0.57f, eyeY),
                strokeWidth = unit * 0.025f,
                cap = StrokeCap.Round,
            )
        } else {
            drawCircle(DARK_GREEN, unit * 0.018f, Offset(size.width * 0.45f, eyeY))
            drawCircle(DARK_GREEN, unit * 0.018f, Offset(size.width * 0.55f, eyeY))
        }
        val smile = Path().apply {
            moveTo(size.width * 0.45f, headY + unit * 0.065f)
            quadraticTo(centerX, headY + unit * 0.11f, size.width * 0.55f, headY + unit * 0.065f)
        }
        drawPath(smile, GOLD, style = Stroke(width = unit * 0.022f, cap = StrokeCap.Round))

        drawLine(
            color = DARK_GREEN,
            start = Offset(size.width * 0.43f, size.height * 0.77f - bounce),
            end = Offset(size.width * (0.41f + swing * 0.055f), size.height * 0.91f - bounce),
            strokeWidth = unit * 0.075f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = DARK_GREEN,
            start = Offset(size.width * 0.57f, size.height * 0.77f - bounce),
            end = Offset(size.width * (0.59f - swing * 0.055f), size.height * 0.91f - bounce),
            strokeWidth = unit * 0.075f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = GOLD,
            start = Offset(size.width * (0.41f + swing * 0.055f), size.height * 0.91f - bounce),
            end = Offset(size.width * (0.35f + swing * 0.055f), size.height * 0.91f - bounce),
            strokeWidth = unit * 0.07f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = GOLD,
            start = Offset(size.width * (0.59f - swing * 0.055f), size.height * 0.91f - bounce),
            end = Offset(size.width * (0.65f - swing * 0.055f), size.height * 0.91f - bounce),
            strokeWidth = unit * 0.07f,
            cap = StrokeCap.Round,
        )
        drawReminderProp(guard, unit, walk)
    }
}

private fun DrawScope.drawReminderProp(
    guard: PhysicalWellbeingGuard,
    unit: Float,
    phase: Float,
) {
    val x = size.width * 0.77f
    val y = size.height * 0.19f
    when (guard) {
        PhysicalWellbeingGuard.WATER -> {
            val ripple = abs(sin(phase * PI.toFloat())) * unit * 0.025f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(x - unit * 0.07f, y - unit * 0.08f),
                size = Size(unit * 0.14f, unit * 0.18f),
                cornerRadius = CornerRadius(unit * 0.025f),
                style = Stroke(width = unit * 0.022f),
            )
            drawLine(
                color = Color(0xFF38BDF8),
                start = Offset(x - unit * 0.05f, y + unit * 0.035f - ripple),
                end = Offset(x + unit * 0.05f, y + unit * 0.035f - ripple),
                strokeWidth = unit * 0.025f,
                cap = StrokeCap.Round,
            )
        }
        PhysicalWellbeingGuard.EYE_REST -> {
            val sparkle = Path().apply {
                moveTo(x, y - unit * 0.10f)
                lineTo(x + unit * 0.035f, y - unit * 0.035f)
                lineTo(x + unit * 0.10f, y)
                lineTo(x + unit * 0.035f, y + unit * 0.035f)
                lineTo(x, y + unit * 0.10f)
                lineTo(x - unit * 0.035f, y + unit * 0.035f)
                lineTo(x - unit * 0.10f, y)
                lineTo(x - unit * 0.035f, y - unit * 0.035f)
                close()
            }
            drawPath(sparkle, GOLD)
            drawCircle(Color.White.copy(alpha = 0.75f), unit * 0.025f, Offset(x + unit * 0.12f, y - unit * 0.11f))
        }
        PhysicalWellbeingGuard.DARK_ROOM -> {
            val glow = 0.35f + abs(sin(phase * PI.toFloat())) * 0.35f
            drawCircle(GOLD.copy(alpha = glow * 0.25f), unit * 0.16f, Offset(x, y))
            drawCircle(GOLD.copy(alpha = glow), unit * 0.085f, Offset(x, y))
            drawCircle(TEAL, unit * 0.075f, Offset(x + unit * 0.045f, y - unit * 0.025f))
        }
        PhysicalWellbeingGuard.WALKING -> {
            drawOval(
                color = GOLD,
                topLeft = Offset(x - unit * 0.10f, y - unit * 0.08f),
                size = Size(unit * 0.045f, unit * 0.09f),
            )
            drawOval(
                color = GOLD.copy(alpha = 0.72f),
                topLeft = Offset(x + unit * 0.015f, y + unit * 0.015f),
                size = Size(unit * 0.045f, unit * 0.09f),
            )
        }
        PhysicalWellbeingGuard.CHARGING_OVERHEAT -> {
            val fill = 0.35f + abs(sin(phase * PI.toFloat())) * 0.35f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(x - unit * 0.10f, y - unit * 0.07f),
                size = Size(unit * 0.19f, unit * 0.13f),
                cornerRadius = CornerRadius(unit * 0.025f),
                style = Stroke(width = unit * 0.02f),
            )
            drawRoundRect(
                color = Color(0xFFF97316).copy(alpha = fill),
                topLeft = Offset(x - unit * 0.075f, y - unit * 0.045f),
                size = Size(unit * 0.10f, unit * 0.085f),
                cornerRadius = CornerRadius(unit * 0.015f),
            )
        }
    }
}

private fun nudgeTitle(guard: PhysicalWellbeingGuard): String = when (guard) {
    PhysicalWellbeingGuard.CHARGING_OVERHEAT -> "Let's cool down"
    PhysicalWellbeingGuard.WALKING -> "A little movement"
    PhysicalWellbeingGuard.DARK_ROOM -> "Brighten your space"
    PhysicalWellbeingGuard.EYE_REST -> "Give your eyes a rest"
    PhysicalWellbeingGuard.WATER -> "Take a water break"
}

private fun friendlyMessage(guard: PhysicalWellbeingGuard): String = when (guard) {
    PhysicalWellbeingGuard.WATER -> "Drink some water—you've been busy!"
    PhysicalWellbeingGuard.EYE_REST -> "Give your eyes a quick 20-second break!"
    PhysicalWellbeingGuard.DARK_ROOM -> "It's a bit dark—turn on a light!"
    PhysicalWellbeingGuard.WALKING -> "Heads up while walking!"
    PhysicalWellbeingGuard.CHARGING_OVERHEAT ->
        "Your phone is getting warm—take a short pause!"
}

private val EMERALD = Color(0xFF10B981)
private val TEAL = Color(0xFF0F766E)
private val GOLD = Color(0xFFF4B942)
private val DARK_GREEN = Color(0xFF06241D)
