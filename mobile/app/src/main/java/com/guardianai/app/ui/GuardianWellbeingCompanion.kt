package com.guardianai.app.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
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
    val composition by rememberLottieComposition(
        LottieCompositionSpec.RawRes(nudge.guard.animationResource()),
    )
    var visible by remember(nudge) { mutableStateOf(true) }
    LaunchedEffect(nudge, visible) {
        if (visible) {
            delay(5_000L)
            visible = false
        } else {
            delay(320L)
            onDismiss()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Guardian wellbeing reminder" },
        contentAlignment = Alignment.CenterEnd,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) {
                fadeIn(tween(160))
            } else {
                slideInHorizontally(
                    initialOffsetX = { it },
                    animationSpec = tween(520),
                ) + fadeIn(tween(420)) + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = tween(420),
                )
            },
            exit = if (reducedMotion) {
                fadeOut(tween(160))
            } else {
                slideOutHorizontally(
                    targetOffsetX = { it },
                    animationSpec = tween(320),
                ) + fadeOut(tween(280))
            },
        ) {
            Row(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .clickable { visible = false },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompanionAnimation(
                    composition = composition,
                    guard = nudge.guard,
                    reducedMotion = reducedMotion,
                )
                Surface(
                    shape = RoundedCornerShape(24.dp),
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
private fun CompanionAnimation(
    composition: LottieComposition?,
    guard: PhysicalWellbeingGuard,
    reducedMotion: Boolean,
) {
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = if (reducedMotion) 1 else LottieConstants.IterateForever,
        isPlaying = !reducedMotion,
    )
    Surface(
        modifier = Modifier
            .size(82.dp)
            .shadow(8.dp, RoundedCornerShape(26.dp)),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, TEAL.copy(alpha = 0.18f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            LottieAnimation(
                composition = composition,
                progress = { if (reducedMotion) 1f else progress },
                modifier = Modifier
                    .size(70.dp)
                    .semantics {
                        contentDescription = "${guard.name.lowercase()} wellbeing animation"
                    },
            )
        }
    }
}

private fun PhysicalWellbeingGuard.animationResource(): Int = when (this) {
    PhysicalWellbeingGuard.WATER -> R.raw.wellbeing_water
    PhysicalWellbeingGuard.EYE_REST -> R.raw.wellbeing_eye_rest
    PhysicalWellbeingGuard.DARK_ROOM -> R.raw.wellbeing_dark_room
    PhysicalWellbeingGuard.WALKING -> R.raw.wellbeing_walking
    PhysicalWellbeingGuard.CHARGING_OVERHEAT -> R.raw.wellbeing_charging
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

private val TEAL = androidx.compose.ui.graphics.Color(0xFF0F766E)
private val GOLD = androidx.compose.ui.graphics.Color(0xFFF4B942)
