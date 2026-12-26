package com.guardianai.app.ui

import com.guardianai.app.data.AppPolicyDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildHomeScreenTest {
    @Test
    fun familyRulesCardIsHiddenWithoutAnActiveRuleOrInstantLock() {
        assertFalse(GuardianUiState().shouldShowFamilyRules())
        assertFalse(
            GuardianUiState(
                policies = listOf(policy(isBlocked = false, timeLimitMins = null)),
            ).shouldShowFamilyRules(),
        )
    }

    @Test
    fun familyRulesCardIsShownForActiveRulesAndInstantLock() {
        assertTrue(
            GuardianUiState(
                policies = listOf(policy(isBlocked = true, timeLimitMins = null)),
            ).shouldShowFamilyRules(),
        )
        assertTrue(
            GuardianUiState(
                policies = listOf(policy(isBlocked = false, timeLimitMins = 30)),
            ).shouldShowFamilyRules(),
        )
        assertTrue(GuardianUiState(instantLocked = true).shouldShowFamilyRules())
    }

    @Test
    fun studyChatCaptionsAreHumanFriendlyAndHideDirectChat() {
        assertEquals("Hint", studyChatCaption("hint_first", true, false))
        assertEquals("Step-by-step", studyChatCaption("step_by_step", true, false))
        assertEquals("Explanation", studyChatCaption("answer_revealed", true, false))
        assertNull(studyChatCaption("direct_chat", true, false))
        assertNull(studyChatCaption("hint_first", false, false))
        assertEquals("Support", studyChatCaption("direct_chat", true, true))
    }

    private fun policy(isBlocked: Boolean, timeLimitMins: Int?) = AppPolicyDto(
        id = 1,
        family_id = 1,
        child_user_id = 1,
        app_name = "Example",
        package_name = "com.example",
        time_limit_mins = timeLimitMins,
        is_blocked = isBlocked,
        updated_at = "",
    )
}
