package com.guardianai.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

data class MlClassification(
    val label: String,
    val confidence: Float,
    val riskProbability: Float,
    val riskTier: HarmRiskTier,
    val shouldEscalate: Boolean,
)

enum class HarmRiskTier {
    SAFE,
    GRAY_ZONE,
    HIGH_RISK,
}

@Serializable
data class HarmTextModel(
    val version: Int = 1,
    val classes: List<String>,
    val vocab: Map<String, Int>,
    val idf: List<Double>,
    val coef: List<List<Double>>,
    val intercept: List<Double>,
    val sublinear_tf: Boolean = true,
)

/**
 * Pure-Kotlin sparse TF-IDF + LogisticRegression inference engine (< 2 ms CPU, zero heavy ML runtimes).
 * Loads `harm_text_model.json` lazily once into memory.
 */
object OnDeviceHarmClassifier {
    private const val ASSET_NAME = "harm_text_model.json"
    private const val GRAY_ZONE_THRESHOLD = 0.35f
    private const val HIGH_RISK_THRESHOLD = 0.55f
    private val TOKEN_REGEX = Regex("[a-z0-9']+")
    private val SUBTLE_HARASSMENT_CUES = listOf(
        "must be nice",
        "nobody asked",
        "no one wants you",
        "nobody wants you",
        "we don't need you",
        "we dont need you",
        "everyone hates you",
        "made fun of you",
        "you are a loser",
        "you're a loser",
        "you are ugly",
        "you're ugly",
        "why are you even here",
        "no one invited you",
        "yeah right",
        "thanks for nothing",
        "wow, genius",
    )
    private val jsonParser = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedModel: HarmTextModel? = null

    fun ensureLoaded(context: Context): HarmTextModel? {
        cachedModel?.let { return it }
        return synchronized(this) {
            cachedModel ?: runCatching {
                context.assets.open(ASSET_NAME).use { loadFromStream(it) }
            }.getOrNull()?.also { cachedModel = it }
        }
    }

    internal fun loadFromStream(stream: InputStream): HarmTextModel {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return jsonParser.decodeFromString(HarmTextModel.serializer(), raw)
    }

    fun classify(context: Context, text: String): MlClassification {
        val model = ensureLoaded(context)
            ?: return safeClassification()
        return classifyWithModel(model, text)
    }

    internal fun classifyWithModel(model: HarmTextModel, text: String): MlClassification {
        val normalized = text.trim().lowercase(Locale.ROOT)
        if (normalized.length < 3 || model.classes.isEmpty()) {
            return safeClassification()
        }

        val tokens = TOKEN_REGEX.findAll(normalized).map { it.value }.toList()
        if (tokens.isEmpty()) {
            return safeClassification()
        }

        // Build unigram + bigram term counts matching sklearn ngram_range=(1, 2)
        val counts = HashMap<Int, Int>(tokens.size * 2)
        val matchedUnigramTokens = HashSet<Int>()
        for (i in tokens.indices) {
            model.vocab[tokens[i]]?.let { idx ->
                counts[idx] = (counts[idx] ?: 0) + 1
                matchedUnigramTokens.add(idx)
            }
            if (i + 1 < tokens.size) {
                val bigram = "${tokens[i]} ${tokens[i + 1]}"
                model.vocab[bigram]?.let { idx ->
                    counts[idx] = (counts[idx] ?: 0) + 1
                }
            }
        }

        if (counts.isEmpty() || matchedUnigramTokens.size < 2) {
            return safeClassification()
        }

        // Compute sublinear TF * IDF and L2 normalize
        val tfidf = HashMap<Int, Double>(counts.size)
        var normSq = 0.0
        for ((idx, count) in counts) {
            val tf = if (model.sublinear_tf) 1.0 + ln(count.toDouble()) else count.toDouble()
            val idfVal = model.idf.getOrElse(idx) { 1.0 }
            val value = tf * idfVal
            tfidf[idx] = value
            normSq += value * value
        }
        val norm = sqrt(normSq)
        if (norm <= 0.0) {
            return safeClassification()
        }

        // Sparse dot products + softmax
        val numClasses = model.classes.size
        val logits = DoubleArray(numClasses)
        var maxLogit = Double.NEGATIVE_INFINITY
        for (c in 0 until numClasses) {
            var score = model.intercept.getOrElse(c) { 0.0 }
            val row = model.coef.getOrElse(c) { emptyList() }
            for ((idx, value) in tfidf) {
                score += (value / norm) * row.getOrElse(idx) { 0.0 }
            }
            logits[c] = score
            if (score > maxLogit) maxLogit = score
        }

        var expSum = 0.0
        val probs = DoubleArray(numClasses)
        for (c in 0 until numClasses) {
            val e = exp(logits[c] - maxLogit)
            probs[c] = e
            expSum += e
        }

        var bestIdx = 0
        var bestProb = 0.0
        var riskProbability = 0.0
        for (c in 0 until numClasses) {
            val p = if (expSum > 0.0) probs[c] / expSum else 0.0
            if (!model.classes[c].equals("safe", ignoreCase = true)) {
                riskProbability += p
            }
            if (p > bestProb) {
                bestProb = p
                bestIdx = c
            }
        }

        val label = model.classes[bestIdx]
        val confidence = bestProb.toFloat()
        val aggregateRisk = riskProbability.toFloat().coerceIn(0f, 1f)
        val tier = riskTierForProbability(aggregateRisk)
        return MlClassification(
            label = label,
            confidence = confidence,
            riskProbability = aggregateRisk,
            riskTier = tier,
            shouldEscalate = tier != HarmRiskTier.SAFE,
        )
    }

    internal fun riskTierForProbability(probability: Float): HarmRiskTier = when {
        probability >= HIGH_RISK_THRESHOLD -> HarmRiskTier.HIGH_RISK
        probability >= GRAY_ZONE_THRESHOLD -> HarmRiskTier.GRAY_ZONE
        else -> HarmRiskTier.SAFE
    }

    internal fun hasSubtleHarassmentCue(text: String): Boolean {
        val normalized = text.lowercase(Locale.ROOT)
        return SUBTLE_HARASSMENT_CUES.any(normalized::contains)
    }

    internal fun safeClassification() = MlClassification(
        label = "safe",
        confidence = 1f,
        riskProbability = 0f,
        riskTier = HarmRiskTier.SAFE,
        shouldEscalate = false,
    )
}
