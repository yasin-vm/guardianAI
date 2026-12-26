package com.guardianai.app

import com.guardianai.app.data.StudyChatRequest
import com.guardianai.app.data.StudyChatResponse
import com.guardianai.app.data.StudyChatTurnDto
import com.guardianai.app.data.isLazyShortcutAttempt
import com.guardianai.app.data.nextStudyChatHintLevel
import com.guardianai.app.ui.lazyShortcutStudyChatUpdate
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyChatTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun studyChatDtosSerializeAndApplyResponseDefaults() {
        val request = StudyChatRequest(
            message = "Help me solve this",
            history = listOf(StudyChatTurnDto(role = "user", text = "I tried x = 4")),
            hint_level = 2,
        )
        val encodedRequest = json.encodeToString(request)
        assertTrue(encodedRequest.contains(""""hint_level":2"""))
        assertTrue(encodedRequest.contains(""""role":"user""""))
        assertEquals(
            request,
            json.decodeFromString<StudyChatRequest>(encodedRequest),
        )
        val olderRequest = json.decodeFromString<StudyChatRequest>(
            """{"message":"A question"}""",
        )
        assertTrue(olderRequest.history.isEmpty())
        assertEquals(1, olderRequest.hint_level)

        val response = json.decodeFromString<StudyChatResponse>(
            """{"reply":"Try checking your first step."}""",
        )
        assertEquals("rule_fallback", response.ai_source)
        assertFalse(response.safety_flagged)
        assertEquals("hint_first", response.tutor_mode)
        assertEquals(1, response.next_hint_level)
    }

    @Test
    fun lazyShortcutsAreBlockedAndRealAttemptsAreAccepted() {
        listOf("idk", "give answer", "skip", "tell me", "ok", "pls").forEach {
            assertTrue("$it should be a lazy shortcut", isLazyShortcutAttempt(it))
        }
        listOf("x = 4", "I subtracted 5 first", "why does rain fall?").forEach {
            assertFalse("$it should be a genuine attempt", isLazyShortcutAttempt(it))
        }
    }

    @Test
    fun hintLevelStaysPinnedForLazyRepliesAndResetsAfterCompletedModes() {
        assertEquals(
            2,
            nextStudyChatHintLevel(
                userMessage = "idk",
                currentTutorMode = "hint_first",
                currentHintLevel = 2,
                responseTutorMode = "answer_revealed",
                responseNextHintLevel = 1,
            ),
        )
        assertEquals(
            3,
            nextStudyChatHintLevel(
                userMessage = "I tried subtracting 5",
                currentTutorMode = "step_by_step",
                currentHintLevel = 3,
                responseTutorMode = "step_by_step",
                responseNextHintLevel = 4,
            ),
        )
        listOf("answer_revealed", "direct_chat").forEach { mode ->
            assertEquals(
                1,
                nextStudyChatHintLevel(
                    userMessage = "I tried the next step",
                    currentTutorMode = "step_by_step",
                    currentHintLevel = 2,
                    responseTutorMode = mode,
                    responseNextHintLevel = 3,
                ),
            )
        }
    }

    @Test
    fun lazyShortcutAppendsUserAndCoachingBubblesWithoutAdvancingHintLevel() {
        val update = lazyShortcutStudyChatUpdate(
            userMessage = "give answer",
            currentHintLevel = 2,
            activeTutorMode = "step_by_step",
            firstMessageId = 40L,
        )

        assertEquals(2, update.hintLevel)
        assertEquals(2, update.messages.size)
        assertEquals("user", update.messages[0].role)
        assertEquals("give answer", update.messages[0].text)
        assertEquals("assistant", update.messages[1].role)
        assertEquals(
            "I can't jump to the answer yet! Write your best guess or the very first step — even if you're unsure — and I'll guide you from there.",
            update.messages[1].text,
        )
        assertEquals("rule_fallback", update.messages[1].aiSource)
        assertEquals("step_by_step", update.messages[1].tutorMode)

        val firstHintUpdate = lazyShortcutStudyChatUpdate(
            userMessage = "idk",
            currentHintLevel = 1,
            activeTutorMode = null,
            firstMessageId = 42L,
        )
        assertEquals(1, firstHintUpdate.hintLevel)
        assertEquals("hint_first", firstHintUpdate.messages[1].tutorMode)
    }
}
