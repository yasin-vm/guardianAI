package com.guardianai.app.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 1.7-second cold-launch splash animation with a gentle welcome chime
 * (played ONLY when ringer mode is normal). Never interferes with SOS alarm.
 */
@Composable
fun GuardianSplashOverlay(
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val overlayAlpha = remember { Animatable(1f) }
    val markScale = remember { Animatable(0.76f) }
    val markAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        playQuietWelcomeChime(context)
        launch {
            markAlpha.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            markScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            )
        }
        delay(280)
        textAlpha.animateTo(1f, animationSpec = tween(450, easing = FastOutSlowInEasing))
        delay(620)
        overlayAlpha.animateTo(0f, animationSpec = tween(350, easing = FastOutSlowInEasing))
        onFinished()
    }

    GuardianAuroraBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GuardianShieldMark(
                size = 88.dp,
                modifier = Modifier.graphicsLayer {
                    scaleX = markScale.value
                    scaleY = markScale.value
                    alpha = markAlpha.value
                },
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "GuardianAI",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.graphicsLayer { alpha = textAlpha.value },
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Calm, Privacy-First Family Wellbeing",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFA7F3D0),
                modifier = Modifier.graphicsLayer { alpha = textAlpha.value },
            )
        }
    }
}

private fun playQuietWelcomeChime(context: Context) {
    Thread({
        runCatching {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return@runCatching
            val toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 22)
            try {
                toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 320)
                Thread.sleep(360)
            } finally {
                toneGenerator.release()
            }
        }
    }, "guardian-welcome-chime").apply {
        isDaemon = true
        start()
    }
}
