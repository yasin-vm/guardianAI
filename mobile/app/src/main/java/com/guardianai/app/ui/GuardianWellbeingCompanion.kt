package com.guardianai.app.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.R
import com.guardianai.app.data.PhysicalWellbeingGuard
import com.guardianai.app.data.PhysicalWellbeingNudge
import kotlinx.coroutines.delay

@Composable
fun GuardianWellbeingCompanion(
    nudge: PhysicalWellbeingNudge,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    var entered by remember(nudge) { mutableStateOf(false) }
    var bubbleVisible by remember(nudge) { mutableStateOf(false) }
    val dismissed = remember(nudge) { mutableStateOf(false) }
    val latestOnDismiss = rememberUpdatedState(onDismiss)
    val dismiss = remember(nudge, latestOnDismiss) {
        {
            if (!dismissed.value) {
                dismissed.value = true
                latestOnDismiss.value.invoke()
            }
        }
    }

    LaunchedEffect(nudge, reducedMotion, dismiss) {
        entered = true
        if (!reducedMotion) delay(420L)
        bubbleVisible = true
        delay(5_000L)
        dismiss()
    }

    val entryX by animateDpAsState(
        targetValue = if (entered) 0.dp else (-320).dp,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "companion_enter_x",
    )
    val entryY by animateDpAsState(
        targetValue = if (entered) 0.dp else 104.dp,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 330f)
        },
        label = "companion_enter_y",
    )
    val entryScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.76f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 330f)
        },
        label = "companion_enter_scale",
    )
    val idle = rememberIdleMotion(enabled = !reducedMotion)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Guardian wellbeing reminder" },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                modifier = Modifier
                    .width(118.dp)
                    .height(174.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .size(width = 92.dp, height = 11.dp),
                ) {
                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent),
                        ),
                    )
                }
                Image(
                    painter = painterResource(nudge.guard.imageResource()),
                    contentDescription = "${nudgeTitle(nudge.guard)} reminder companion",
                    modifier = Modifier
                        .size(148.dp)
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            translationX = entryX.toPx()
                            translationY = entryY.toPx() + idle.bobDp.dp.toPx()
                            scaleX = entryScale * idle.breathScale
                            scaleY = entryScale * idle.breathScale
                            rotationZ = idle.tiltDegrees
                        },
                )
            }
            AnimatedVisibility(
                visible = bubbleVisible,
                modifier = Modifier.weight(1f),
                enter = fadeIn(tween(180)) + scaleIn(
                    initialScale = 0.88f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = 420f,
                    ),
                ),
                exit = fadeOut(tween(120)),
            ) {
                ReminderBubble(
                    guard = nudge.guard,
                    message = friendlyMessage(nudge.guard),
                    onDismiss = dismiss,
                )
            }
        }
    }
}

@Composable
private fun ReminderBubble(
    guard: PhysicalWellbeingGuard,
    message: String,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            SANCTUARY_TEAL.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, end = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.size(28.dp),
                    shape = CircleShape,
                    color = SANCTUARY_TEAL,
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.padding(6.dp),
                        tint = Color.White,
                    )
                }
                Text(
                    text = nudgeTitle(guard),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss reminder",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SANCTUARY_TEAL,
                    contentColor = Color.White,
                ),
            ) {
                Text("Got it")
            }
        }
    }
}

private data class CompanionIdleMotion(
    val bobDp: Float = 0f,
    val tiltDegrees: Float = 0f,
    val breathScale: Float = 1f,
)

@Composable
private fun rememberIdleMotion(enabled: Boolean): CompanionIdleMotion {
    if (!enabled) return CompanionIdleMotion()

    val transition = rememberInfiniteTransition(label = "companion_idle")
    val bobDp by transition.animateFloat(
        initialValue = 0f,
        targetValue = -3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "companion_bob",
    )
    val tiltDegrees by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "companion_tilt",
    )
    val breathScale by transition.animateFloat(
        initialValue = 0.995f,
        targetValue = 1.012f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "companion_breath",
    )
    return CompanionIdleMotion(bobDp, tiltDegrees, breathScale)
}

private fun PhysicalWellbeingGuard.imageResource(): Int = when (this) {
    PhysicalWellbeingGuard.WATER -> R.drawable.wellbeing_water
    PhysicalWellbeingGuard.EYE_REST -> R.drawable.wellbeing_eye_rest
    PhysicalWellbeingGuard.DARK_ROOM -> R.drawable.wellbeing_dark_room
    PhysicalWellbeingGuard.WALKING -> R.drawable.wellbeing_walking
    PhysicalWellbeingGuard.CHARGING_OVERHEAT -> R.drawable.wellbeing_charging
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

private val SANCTUARY_TEAL = Color(0xFF0F766E)
