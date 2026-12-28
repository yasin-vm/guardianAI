package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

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
}
