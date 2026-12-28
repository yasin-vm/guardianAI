package com.guardianai.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private val DeepNavyBg = Color(0xFF0B1628)
private val EmeraldGlow = Color(0xFF10B981)
private val CyanLight = Color(0xFF2DD4BF)
private val GoldWarm = Color(0xFFF59E0B)
private val AmberSoft = Color(0xFFFCD34D)
private val MintText = Color(0xFFA7F3D0)

private val BloomEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 2.0-second Tree of Life ("Living Roots, Guided Growth") cold-launch splash animation
 * with a pure-Kotlin warm ascending harmonic triad chime (0 KB bloat, ringer-mode safe).
 */
@Composable
fun GuardianSplashOverlay(
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val timeline = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        playWarmHarmonicChime(context)
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2_000, easing = LinearEasing),
        )
        delay(220)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        )
        onFinished()
    }

    val p = timeline.value
    val brandProgress = subProgress(p, 0.80f, 0.98f)
    val brandAlpha = BloomEasing.transform(brandProgress)
    val brandOffsetY = (1f - brandAlpha) * 12f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(DeepNavyBg),
    ) {
        GuardianAuroraBackdrop(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TreeOfLifeCanvas(
                    progress = p,
                    modifier = Modifier.size(210.dp),
                )
                Spacer(modifier = Modifier.height(18.dp))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer {
                        alpha = brandAlpha
                        translationY = brandOffsetY * density
                    },
                ) {
                    Text(
                        text = "GuardianAI",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Smarter Guidance. Safer Digital Lives.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MintText,
                    )
                }
            }
        }
    }
}

private fun subProgress(value: Float, start: Float, end: Float): Float =
    ((value - start) / (end - start)).coerceIn(0f, 1f)

@Composable
private fun TreeOfLifeCanvas(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val pathMeasure = remember { PathMeasure() }
    val trimmed = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val baseX = w * 0.50f
        val baseY = h * 0.86f

        // Phase 1: The Spark (0.0s - 0.4s -> 0.00 - 0.20)
        val sparkP = subProgress(progress, 0.0f, 0.20f)
        val sparkPulse = if (progress < 0.25f) {
            1f + 0.35f * sin(sparkP * PI).toFloat()
        } else {
            1f
        }
        val sparkAlpha = if (progress < 0.04f) progress / 0.04f else 1f
        if (sparkP > 0f && sparkP < 1f) {
            drawCircle(
                color = EmeraldGlow.copy(alpha = (1f - sparkP) * 0.45f),
                radius = w * (0.04f + 0.14f * sparkP),
                center = Offset(baseX, baseY),
                style = Stroke(width = 2.5f),
            )
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AmberSoft.copy(alpha = sparkAlpha), EmeraldGlow.copy(alpha = 0f)),
                center = Offset(baseX, baseY),
                radius = w * 0.09f * sparkPulse,
            ),
            radius = w * 0.09f * sparkPulse,
            center = Offset(baseX, baseY),
        )
        drawCircle(
            color = AmberSoft.copy(alpha = sparkAlpha * 0.95f),
            radius = w * 0.022f * sparkPulse,
            center = Offset(baseX, baseY),
        )

        // Phase 2: Trunks & Child Unfold (0.4s - 1.1s -> 0.20 - 0.55)
        val trunkP = FastOutSlowInEasing.transform(subProgress(progress, 0.20f, 0.55f))
        if (trunkP > 0f) {
            // Left / main intertwined emerald-to-cyan trunk sweeping into arch
            val emeraldTrunk = Path().apply {
                moveTo(baseX - w * 0.015f, baseY)
                cubicTo(
                    baseX - w * 0.06f, h * 0.66f,
                    baseX + w * 0.06f, h * 0.56f,
                    baseX - w * 0.02f, h * 0.34f,
                )
            }
            val emeraldLeftBranch = Path().apply {
                moveTo(baseX - w * 0.008f, h * 0.56f)
                cubicTo(
                    baseX - w * 0.14f, h * 0.50f,
                    baseX - w * 0.24f, h * 0.42f,
                    baseX - w * 0.28f, h * 0.32f,
                )
            }
            val emeraldCenterBranch = Path().apply {
                moveTo(baseX - w * 0.015f, h * 0.42f)
                cubicTo(
                    baseX - w * 0.09f, h * 0.32f,
                    baseX - w * 0.06f, h * 0.22f,
                    baseX - w * 0.01f, h * 0.16f,
                )
            }

            // Right golden-amber trunk sweeping up and arching protectively
            val goldTrunk = Path().apply {
                moveTo(baseX + w * 0.015f, baseY)
                cubicTo(
                    baseX + w * 0.07f, h * 0.66f,
                    baseX - w * 0.04f, h * 0.56f,
                    baseX + w * 0.06f, h * 0.36f,
                )
            }
            val goldRightArch = Path().apply {
                moveTo(baseX + w * 0.02f, h * 0.58f)
                cubicTo(
                    baseX + w * 0.20f, h * 0.50f,
                    baseX + w * 0.30f, h * 0.42f,
                    baseX + w * 0.28f, h * 0.32f,
                )
            }

            val emeraldBrush = Brush.verticalGradient(
                colors = listOf(CyanLight, EmeraldGlow),
                startY = h * 0.16f,
                endY = baseY,
            )
            val goldBrush = Brush.verticalGradient(
                colors = listOf(AmberSoft, GoldWarm),
                startY = h * 0.30f,
                endY = baseY,
            )

            drawTrimmedPath(emeraldTrunk, trunkP, emeraldBrush, w * 0.030f, pathMeasure, trimmed)
            drawTrimmedPath(goldTrunk, trunkP, goldBrush, w * 0.026f, pathMeasure, trimmed)

            val branchP = subProgress(trunkP, 0.35f, 1.0f)
            if (branchP > 0f) {
                drawTrimmedPath(emeraldLeftBranch, branchP, emeraldBrush, w * 0.018f, pathMeasure, trimmed)
                drawTrimmedPath(emeraldCenterBranch, branchP, emeraldBrush, w * 0.016f, pathMeasure, trimmed)
                drawTrimmedPath(goldRightArch, branchP, goldBrush, w * 0.020f, pathMeasure, trimmed)
            }
        }

        // Joyful golden child silhouette fading & scaling beneath right golden arch
        val childP = BloomEasing.transform(subProgress(progress, 0.40f, 0.58f))
        if (childP > 0f) {
            val childScale = 0.85f + 0.15f * childP
            val cx = baseX + w * 0.16f
            val cy = h * 0.72f
            // Head
            drawCircle(
                color = AmberSoft.copy(alpha = childP * 0.92f),
                radius = w * 0.030f * childScale,
                center = Offset(cx, cy - h * 0.07f * childScale),
            )
            // Body curve
            val body = Path().apply {
                moveTo(cx, cy - h * 0.035f * childScale)
                lineTo(cx, cy + h * 0.045f * childScale)
                // Arms raised joyfully
                moveTo(cx - w * 0.042f * childScale, cy - h * 0.028f * childScale)
                quadraticTo(cx, cy + h * 0.008f * childScale, cx + w * 0.042f * childScale, cy - h * 0.036f * childScale)
                // Legs
                moveTo(cx, cy + h * 0.045f * childScale)
                lineTo(cx - w * 0.026f * childScale, cy + h * 0.10f * childScale)
                moveTo(cx, cy + h * 0.045f * childScale)
                lineTo(cx + w * 0.026f * childScale, cy + h * 0.10f * childScale)
            }
            drawPath(
                path = body,
                color = GoldWarm.copy(alpha = childP * 0.92f),
                style = Stroke(width = w * 0.018f * childScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // Phase 3: Canopy Bloom & AI Shimmer (1.1s - 1.65s -> 0.55 - 0.825)
        val leaves = listOf(
            LeafSpec(0.32f, 0.44f, 0.060f, -35f, EmeraldGlow, 0.55f),
            LeafSpec(0.68f, 0.44f, 0.060f, 35f, GoldWarm, 0.57f),
            LeafSpec(0.24f, 0.35f, 0.064f, -48f, CyanLight, 0.60f),
            LeafSpec(0.76f, 0.35f, 0.064f, 48f, AmberSoft, 0.62f),
            LeafSpec(0.37f, 0.28f, 0.068f, -20f, EmeraldGlow, 0.65f),
            LeafSpec(0.63f, 0.28f, 0.068f, 20f, CyanLight, 0.66f),
            LeafSpec(0.50f, 0.18f, 0.072f, 0f, CyanLight, 0.70f),
        )
        for (leaf in leaves) {
            val lp = BloomEasing.transform(subProgress(progress, leaf.start, leaf.start + 0.12f))
            if (lp > 0f) {
                drawLeaf(
                    center = Offset(w * leaf.x, h * leaf.y),
                    radius = w * leaf.r * lp,
                    angleDeg = leaf.angle,
                    color = leaf.color.copy(alpha = (0.35f + 0.55f * lp).coerceAtMost(0.9f)),
                )
            }
        }

        // Subtle circular AI nodes
        val nodes = listOf(
            Triple(0.38f, 0.36f, 0.64f),
            Triple(0.62f, 0.36f, 0.66f),
            Triple(0.50f, 0.28f, 0.69f),
            Triple(0.29f, 0.28f, 0.71f),
            Triple(0.71f, 0.28f, 0.72f),
        )
        for ((nx, ny, start) in nodes) {
            val np = BloomEasing.transform(subProgress(progress, start, start + 0.10f))
            if (np > 0f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f * np),
                    radius = w * 0.015f * np,
                    center = Offset(w * nx, h * ny),
                )
            }
        }

        // Soft diagonal light shimmer sweeping across canopy
        val shimmerP = subProgress(progress, 0.68f, 0.84f)
        if (shimmerP > 0f && shimmerP < 1f) {
            val sx = w * (0.05f + 0.90f * shimmerP)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.32f),
                        Color.Transparent,
                    ),
                    start = Offset(sx - w * 0.12f, h * 0.12f),
                    end = Offset(sx + w * 0.12f, h * 0.48f),
                ),
                start = Offset(sx - w * 0.12f, h * 0.12f),
                end = Offset(sx + w * 0.12f, h * 0.48f),
                strokeWidth = w * 0.10f,
                blendMode = BlendMode.Plus,
            )
        }
    }
}

private data class LeafSpec(
    val x: Float,
    val y: Float,
    val r: Float,
    val angle: Float,
    val color: Color,
    val start: Float,
)

private fun DrawScope.drawTrimmedPath(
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

private fun DrawScope.drawLeaf(
    center: Offset,
    radius: Float,
    angleDeg: Float,
    color: Color,
) {
    rotate(degrees = angleDeg, pivot = center) {
        val leafPath = Path().apply {
            moveTo(center.x, center.y + radius)
            cubicTo(
                center.x - radius * 0.95f, center.y + radius * 0.25f,
                center.x - radius * 0.75f, center.y - radius * 0.65f,
                center.x, center.y - radius,
            )
            cubicTo(
                center.x + radius * 0.75f, center.y - radius * 0.65f,
                center.x + radius * 0.95f, center.y + radius * 0.25f,
                center.x, center.y + radius,
            )
            close()
        }
        drawPath(path = leafPath, color = color)
    }
}

/**
 * Pure-Kotlin AudioTrack PCM synthesizer: warm 0.55s ascending harmonic triad (C5-E5-G5)
 * with smooth attack & exponential decay at ~22% amplitude.
 * Plays ONLY when AudioManager.ringerMode == RINGER_MODE_NORMAL.
 */
private fun playWarmHarmonicChime(context: Context) {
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
    }, "guardian-harmonic-chime").apply {
        isDaemon = true
        start()
    }
}
