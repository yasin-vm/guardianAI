package com.guardianai.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private val EaseOutCubic = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val EaseOutQuint = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun GuardianSplashOverlay(
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val timeline = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        playQuietSanctuaryChime(context)
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2_000, easing = LinearEasing),
        )
        onFinished()
    }

    val t = timeline.value

    val sparkAlpha = EaseOutCubic.transform(segment(t, 0.00f, 0.20f)) * (1f - segment(t, 0.60f, 0.80f))
    val ringProgress = EaseOutQuint.transform(segment(t, 0.20f, 0.55f))
    val shieldProgress = EaseOutQuint.transform(segment(t, 0.40f, 0.70f))
    val innerProgress = EaseOutCubic.transform(segment(t, 0.60f, 0.85f))
    val textAlpha = EaseOutCubic.transform(segment(t, 0.75f, 0.95f))
    val overlayAlpha = 1f - EaseOutCubic.transform(segment(t, 0.92f, 1.00f))

    val measure = remember { PathMeasure() }
    val dst = remember { Path() }

    GuardianAuroraBackdrop(
        glowAlpha = 1f,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(170.dp),
            ) {
                if (sparkAlpha > 0f) {
                    Canvas(modifier = Modifier.size(24.dp)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White, CyberCyan, Color.Transparent),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = size.width / 2f,
                            ),
                            alpha = sparkAlpha,
                        )
                    }
                }

                Canvas(modifier = Modifier.size(124.dp)) {
                    drawCyberShield(
                        shieldProgress = shieldProgress,
                        innerProgress = innerProgress,
                        ringProgress = ringProgress,
                        measure = measure,
                        dst = dst,
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha
                    translationY = (1f - textAlpha) * 12f * density
                },
            ) {
                Text(
                    text = "Guardian AI",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp,
                    color = Color.White,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "INTELLIGENCE THAT PROTECTS",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.4.sp,
                    color = Color(0xFF90E0EF),
                )
            }
        }
    }
}

private fun segment(value: Float, start: Float, end: Float): Float =
    ((value - start) / (end - start)).coerceIn(0f, 1f)

private fun playQuietSanctuaryChime(context: Context) {
    Thread({
        var audioTrack: AudioTrack? = null
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return@Thread

            val sampleRate = 44_100
            val durationSec = 0.55
            val numSamples = (sampleRate * durationSec).toInt()
            val samples = ShortArray(numSamples)
            val freqs = doubleArrayOf(523.25, 659.25, 783.99)
            val offsets = doubleArrayOf(0.0, 0.08, 0.16)

            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                var value = 0.0
                for (n in freqs.indices) {
                    val localT = t - offsets[n]
                    if (localT >= 0.0) {
                        val attack = (localT / 0.025).coerceAtMost(1.0)
                        val decay = exp(-localT * 6.5)
                        value += sin(2.0 * PI * freqs[n] * localT) * attack * decay
                    }
                }
                val tail = ((durationSec - t) / 0.01).coerceIn(0.0, 1.0)
                val normalized = (value / freqs.size) * 0.20 * tail
                samples[i] = (normalized * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }

            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            audioTrack.write(samples, 0, samples.size)
            audioTrack.play()
            Thread.sleep(620)
        } catch (_: Throwable) {
            // Best-effort chime
        } finally {
            runCatching {
                audioTrack?.stop()
                audioTrack?.release()
            }
        }
    }, "guardian-sanctuary-chime").apply {
        isDaemon = true
        start()
    }
}
