package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.ln

class OnDeviceHarmClassifierTest {

    companion object {
        private lateinit var model: HarmTextModel

        @BeforeClass
        @JvmStatic
        fun loadModel() {
            val candidates = listOf(
                File("src/main/assets/harm_text_model.json"),
                File("app/src/main/assets/harm_text_model.json"),
                File("mobile/app/src/main/assets/harm_text_model.json"),
            )
            val file = candidates.firstOrNull { it.exists() }
                ?: error("Could not locate harm_text_model.json from ${File(".").absolutePath}")
            model = file.inputStream().use { OnDeviceHarmClassifier.loadFromStream(it) }
        }
    }

    @Test
    fun safeAndShortTextDoNotEscalate() {
        val empty = OnDeviceHarmClassifier.classifyWithModel(model, "")
        assertEquals("safe", empty.label)
        assertFalse(empty.shouldEscalate)

        val short = OnDeviceHarmClassifier.classifyWithModel(model, "ok")
        assertEquals("safe", short.label)
        assertFalse(short.shouldEscalate)

        val safeChat = OnDeviceHarmClassifier.classifyWithModel(
            model,
            "hey can you send me the math homework notes for tomorrow",
        )
        assertEquals("safe", safeChat.label)
        assertFalse(safeChat.shouldEscalate)
    }

    @Test
    fun classifiesAllFourHarmfulClasses() {
        val threat = OnDeviceHarmClassifier.classifyWithModel(
            model,
            "i will kill you after school tomorrow",
        )
        assertEquals("violence_threat", threat.label)
        assertTrue(threat.confidence >= 0.4f)

        val harassment = OnDeviceHarmClassifier.classifyWithModel(
            model,
            "shut up loser everyone hates you and you are ugly",
        )
        assertEquals("harassment", harassment.label)
        assertTrue(harassment.confidence >= 0.4f)

        val selfHarm = OnDeviceHarmClassifier.classifyWithModel(
            model,
            "i want to kill myself tonight",
        )
        assertEquals("self_harm", selfHarm.label)
        assertTrue(selfHarm.confidence >= 0.4f)

        val grooming = OnDeviceHarmClassifier.classifyWithModel(
            model,
            "dont tell your parents send me a secret pic right now",
        )
        assertEquals("grooming_pressure", grooming.label)
        assertTrue(grooming.confidence >= 0.4f)
    }

    @Test
    fun routesByAggregateNonSafeProbability() {
        val safeDominantButBorderline = OnDeviceHarmClassifier.classifyWithModel(
            modelForRisk(0.40f),
            "hello",
        )
        assertEquals("safe", safeDominantButBorderline.label)
        assertEquals(HarmRiskTier.GRAY_ZONE, safeDominantButBorderline.riskTier)
        assertTrue(safeDominantButBorderline.shouldEscalate)

        assertEquals(
            HarmRiskTier.SAFE,
            OnDeviceHarmClassifier.riskTierForProbability(0.349f),
        )
        assertEquals(
            HarmRiskTier.GRAY_ZONE,
            OnDeviceHarmClassifier.riskTierForProbability(0.35f),
        )
        assertEquals(
            HarmRiskTier.GRAY_ZONE,
            OnDeviceHarmClassifier.riskTierForProbability(0.549f),
        )
        assertEquals(
            HarmRiskTier.HIGH_RISK,
            OnDeviceHarmClassifier.riskTierForProbability(0.55f),
        )

        val safe = OnDeviceHarmClassifier.classifyWithModel(modelForRisk(0.34f), "hello")
        val highRisk = OnDeviceHarmClassifier.classifyWithModel(modelForRisk(0.56f), "hello")
        assertEquals(HarmRiskTier.SAFE, safe.riskTier)
        assertFalse(safe.shouldEscalate)
        assertEquals(HarmRiskTier.HIGH_RISK, highRisk.riskTier)
    }

    @Test
    fun recognizesContextualGrayZoneCues() {
        assertTrue(OnDeviceHarmClassifier.hasSubtleHarassmentCue("Must be nice to be picked again"))
        assertFalse(OnDeviceHarmClassifier.hasSubtleHarassmentCue("Want to meet after school?"))
    }

    private fun modelForRisk(risk: Float): HarmTextModel {
        val probabilities = listOf(1.0 - risk, risk * 0.6, risk * 0.4)
        return HarmTextModel(
            classes = listOf("safe", "harassment", "grooming_pressure"),
            vocab = mapOf("hello" to 0),
            idf = listOf(1.0),
            coef = listOf(listOf(0.0), listOf(0.0), listOf(0.0)),
            intercept = probabilities.map { ln(it) },
        )
    }
}
