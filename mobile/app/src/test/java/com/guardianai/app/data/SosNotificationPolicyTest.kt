package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SosNotificationPolicyTest {
    @Test
    fun selectsOnlyNewUnresolvedSosIdsOnce() {
        val events = listOf(
            sosEvent(id = 1, resolved = false),
            sosEvent(id = 2, resolved = true),
            sosEvent(id = 3, resolved = false),
            sosEvent(id = 3, resolved = false),
        )

        assertEquals(listOf(3), unnotifiedActiveSosIds(events, alreadyNotifiedIds = setOf(1)))
    }

    private fun sosEvent(id: Int, resolved: Boolean) = SosEventDto(
        id = id,
        family_id = 1,
        child_user_id = 2,
        resolved = resolved,
        created_at = "2026-12-19T10:00:00Z",
    )
}
