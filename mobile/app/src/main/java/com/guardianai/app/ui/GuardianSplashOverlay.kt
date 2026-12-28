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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private val EaseOutCubic = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private val EmeraldStart = Color(0xFF10B981)
private val EmeraldEnd = Color(0xFF2DD4BF)
private val GoldStart = Color(0xFFF59E0B)
private val GoldEnd = Color(0xFFFBBF24)
private val SubtitleTint = Color(0xFFCBD5E1)

/**
 * Minimalist 1.8-second "Calm Glass Shield & Sanctuary" cold-launch splash animation:
 * 0.0-0.4s: Soft center glow fades in gently.
 * 0.4-1.1s: Left emerald and right warm-gold arcs draw into a symmetrical emblem.
 * 1.1-1.5s: Soft scale settle (0.96 -> 1.0) + wordmark & subtitle fade in.
 * 1.5-1.8s: Smooth fade-out into the app on the same #0B1628 tone.
 */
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
            animationSpec = tween(durationMillis = 1_800, easing = LinearEasing),
        )
        onFinished()
    }

    val t = timeline.value
    // Total duration = 1.8s -> normalized ranges:
    // 0.00..0.22 (0.0-0.4s): ambient glow fades in
    // 0.22..0.61 (0.4-1.1s): arcs draw into symmetrical shield
    // 0.61..0.83 (1.1-1.5s): scale settle (0.96 -> 1.0) + wordmark fades in
    // 0.83..1.00 (1.5-1.8s): smooth fade-out
    val glowAlpha = EaseOutCubic.transform(segment(t, 0.00f, 0.22f))
    val arcProgress = EaseOutCubic.transform(segment(t, 0.22f, 0.61f))
    val coreAlpha = EaseOutCubic.transform(segment(t, 0.48f, 0.68f))
    val settleProgress = EaseOutCubic.transform(segment(t, 0.61f, 0.83f))
    val markScale = 0.96f + 0.04f * settleProgress
    val textAlpha = EaseOutCubic.transform(segment(t, 0.61f, 0.82f))
    val overlayAlpha = 1f - EaseOutCubic.transform(segment(t, 0.83f, 1.00f))

    GuardianAuroraBackdrop(
        glowAlpha = glowAlpha,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SanctuaryShieldCanvas(
                arcProgress = arcProgress,
                coreAlpha = coreAlpha,
                modifier = Modifier
                    .size(116.dp)
                    .graphicsLayer {
                        scaleX = markScale
                        scaleY = markScale
                    },
            )
            Spacer(modifier = Modifier.height(22.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha
                    translationY = (1f - textAlpha) * 8f * density
                },
            ) {
                Text(
                    text = "GuardianAI",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color.White,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Guided Growth. Safer Digital Lives.",
                    style = MaterialTheme.typography.bodySmall,
                    letterSpacing = 0.4.sp,
                    color = SubtitleTint,
                )
            }
        }
    }
}

private fun segment(value: Float, start: Float, end: Float): Float =
    ((value - start) / (end - start)).coerceIn(0f, 1f)

@Composable
private fun SanctuaryShieldCanvas(
    arcProgress: Float,
    coreAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val measure = remember { PathMeasure() }
    val dst = remember { Path() }

    Canvas(modifier = modifier) {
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

        val emeraldBrush = Brush.linearGradient(
            colors = listOf(EmeraldEnd, EmeraldStart),
            start = Offset(w * 0.20f, h * 0.16f),
            end = Offset(w * 0.50f, h * 0.90f),
        )
        val goldBrush = Brush.linearGradient(
            colors = listOf(GoldEnd, GoldStart),
            start = Offset(w * 0.80f, h * 0.16f),
            end = Offset(w * 0.50f, h * 0.90f),
        )

        if (arcProgress > 0.15f) {
            val petalAlpha = ((arcProgress - 0.15f) / 0.85f).coerceIn(0f, 1f)
            drawPath(path = leftPetal, brush = emeraldBrush, alpha = 0.22f * petalAlpha)
            drawPath(path = rightPetal, brush = goldBrush, alpha = 0.20f * petalAlpha)
        }

        val strokeWidth = w * 0.062f
        if (arcProgress > 0f) {
            drawTrimmedArc(leftArc, arcProgress, emeraldBrush, strokeWidth, measure, dst)
            drawTrimmedArc(rightArc, arcProgress, goldBrush, strokeWidth, measure, dst)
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
                    colors = listOf(Color(0xFFCCFBF1), EmeraldStart),
                    startY = h * 0.38f,
                    endY = h * 0.68f,
                ),
                alpha = coreAlpha,
            )
        }
    }
}

private fun DrawScope.drawTrimmedArc(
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
            val freqs = doubleArrayOf(523.25, 659.25, 783.99) // C5, E5, G5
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
                val normalized = (value / freqs.size) * 0.22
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
            // Best-effort decorative chime; never block or crash app launch.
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
