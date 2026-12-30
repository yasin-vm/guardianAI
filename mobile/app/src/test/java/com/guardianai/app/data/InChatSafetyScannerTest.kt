package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InChatSafetyScannerTest {
    @Test
    fun allowlistContainsOnlyMessagingApps() {
        assertTrue(InChatSafetyScanner.isAllowlistedMessagingApp("com.whatsapp"))
        assertTrue(InChatSafetyScanner.isAllowlistedMessagingApp("com.instagram.android"))
        assertTrue(InChatSafetyScanner.isAllowlistedMessagingApp("org.telegram.messenger"))
        assertTrue(InChatSafetyScanner.isAllowlistedMessagingApp("com.discord"))
        assertFalse(InChatSafetyScanner.isAllowlistedMessagingApp("com.android.settings"))
        assertFalse(InChatSafetyScanner.isAllowlistedMessagingApp("com.google.android.youtube"))
    }

    @Test
    fun wholeWordMatcherPreventsFalsePositives() {
        assertNull(InChatSafetyScanner.matchRiskSnippet(listOf("come closer to the gate")))
        assertNull(InChatSafetyScanner.matchRiskSnippet(listOf("hello, how is homework going?")))
        assertNull(InChatSafetyScanner.matchRiskSnippet(emptyList()))
    }

    @Test
    fun detectsRiskKeywordsAcrossCategories() {
        assertEquals(
            "you are such a loser",
            InChatSafetyScanner.matchRiskSnippet(listOf("hey", "you are such a loser")),
        )
        assertNotNull(InChatSafetyScanner.matchRiskSnippet(listOf("please send nudes now")))
        assertNotNull(InChatSafetyScanner.matchRiskSnippet(listOf("I want to die")))
        assertNotNull(InChatSafetyScanner.matchRiskSnippet(listOf("i will hurt you tomorrow")))
    }

    @Test
    fun kidnappingThreatIsHighAndOrdinaryMessagesStaySafe() {
        assertEquals(
            "I will kidnap you",
            InChatSafetyScanner.matchRiskSnippet(listOf("you are such a loser", "I will kidnap you")),
        )
        assertEquals(3, InChatSafetyScanner.matchRiskSeverity(listOf("I will kidnap you")))
        assertEquals(0, InChatSafetyScanner.matchRiskSeverity(listOf("meeting at 10am", "send notes")))
    }

    @Test
    fun sha256DedupeSuppressesDuplicatesWithin60Seconds() {
        val cache = mutableMapOf<String, Long>()
        val t0 = 1_000_000L
        assertTrue(InChatSafetyScanner.shouldSendAlert("com.whatsapp", "shut up", t0, cache))
        assertFalse(
            InChatSafetyScanner.shouldSendAlert("com.whatsapp", "shut up", t0 + 30_000L, cache),
        )
        assertTrue(
            InChatSafetyScanner.shouldSendAlert(
                "com.whatsapp",
                "shut up",
                t0 + InChatSafetyScanner.DEDUPE_WINDOW_MS,
                cache,
            ),
        )
        assertTrue(
            InChatSafetyScanner.shouldSendAlert("com.instagram.android", "shut up", t0 + 1_000L, cache),
        )
    }

    @Test
    fun higherSeverityThreatBeatsEarlierLowSeverityMatch() {
        val matched = InChatSafetyScanner.matchRiskSnippet(
            listOf(
                "Hey loser, email me later",
                "i will kill you tomorrow",
            ),
        )
        assertEquals("i will kill you tomorrow", matched)
    }
}
