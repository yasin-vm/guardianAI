package com.guardianai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PhysicalWellbeingGuard
import com.guardianai.app.data.PhysicalWellbeingNudge
import kotlinx.coroutines.delay

@Composable
fun GuardianWellbeingCompanion(
    nudge: PhysicalWellbeingNudge,
    onDismiss: () -> Unit,
) {
    var visible by remember(nudge) { mutableStateOf(true) }
    LaunchedEffect(nudge) {
        delay(4_000L)
        visible = false
        delay(280L)
        onDismiss()
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(320),
            ) + fadeIn(tween(320)),
            exit = slideOutHorizontally(
                targetOffsetX = { it / 2 },
                animationSpec = tween(260),
            ) + fadeOut(tween(260)),
        ) {
            Row(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .clickable {
                        visible = false
                        onDismiss()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShieldBuddy(
                    modifier = Modifier
                        .size(66.dp)
                        .shadow(8.dp, CircleShape),
                )
                Surface(
                    modifier = Modifier.padding(start = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, GOLD.copy(alpha = 0.75f)),
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                                color = MaterialTheme.colorScheme.primary,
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
                            text = nudge.message,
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
private fun ShieldBuddy(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Guardian emerald and gold shield companion"
        },
    ) {
        val shield = Path().apply {
            moveTo(size.width * 0.5f, size.height * 0.04f)
            cubicTo(
                size.width * 0.67f, size.height * 0.14f,
                size.width * 0.82f, size.height * 0.16f,
                size.width * 0.92f, size.height * 0.19f,
            )
            lineTo(size.width * 0.88f, size.height * 0.61f)
            cubicTo(
                size.width * 0.84f, size.height * 0.79f,
                size.width * 0.65f, size.height * 0.91f,
                size.width * 0.5f, size.height * 0.97f,
            )
            cubicTo(
                size.width * 0.35f, size.height * 0.91f,
                size.width * 0.16f, size.height * 0.79f,
                size.width * 0.12f, size.height * 0.61f,
            )
            lineTo(size.width * 0.08f, size.height * 0.19f)
            cubicTo(
                size.width * 0.18f, size.height * 0.16f,
                size.width * 0.33f, size.height * 0.14f,
                size.width * 0.5f, size.height * 0.04f,
            )
            close()
        }
        drawPath(
            path = shield,
            brush = Brush.linearGradient(
                colors = listOf(EMERALD, TEAL),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        drawPath(path = shield, color = GOLD, style = Stroke(width = size.minDimension * 0.035f))
        val eyeY = size.height * 0.47f
        drawCircle(Color(0xFF06241D), size.minDimension * 0.045f, center = androidx.compose.ui.geometry.Offset(size.width * 0.39f, eyeY))
        drawCircle(Color(0xFF06241D), size.minDimension * 0.045f, center = androidx.compose.ui.geometry.Offset(size.width * 0.61f, eyeY))
        val smile = Path().apply {
            moveTo(size.width * 0.40f, size.height * 0.59f)
            quadraticTo(
                size.width * 0.5f, size.height * 0.67f,
                size.width * 0.60f, size.height * 0.59f,
            )
        }
        drawPath(
            path = smile,
            color = GOLD,
            style = Stroke(width = size.minDimension * 0.04f),
        )
    }
}

private fun nudgeTitle(guard: PhysicalWellbeingGuard): String = when (guard) {
    PhysicalWellbeingGuard.CHARGING_OVERHEAT -> "Let's cool down"
    PhysicalWellbeingGuard.WALKING -> "A little movement"
    PhysicalWellbeingGuard.DARK_ROOM -> "Brighten your space"
    PhysicalWellbeingGuard.EYE_REST -> "Give your eyes a rest"
    PhysicalWellbeingGuard.WATER -> "Take a water break"
}

private val EMERALD = Color(0xFF10B981)
private val TEAL = Color(0xFF2DD4BF)
private val GOLD = Color(0xFFFBBF24)
