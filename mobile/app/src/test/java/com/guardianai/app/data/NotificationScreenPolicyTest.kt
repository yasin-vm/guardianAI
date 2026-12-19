package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationScreenPolicyTest {
    @Test
    fun revokedConsentDoesNotReadOrSubmitPreview() {
        val policy = NotificationScreenPolicy()
        var previewRead = false
        var submitted = false

        policy.dispatch(
            consentGranted = false,
            packageName = "com.example.chat",
            ongoing = false,
            preview = {
                previewRead = true
                "Title" to "Message"
            },
            nowMillis = 1_000L,
            submit = { submitted = true },
        )

        assertEquals(false, previewRead)
        assertEquals(false, submitted)
    }

    @Test
    fun grantedConsentSubmitsOnceAndDeduplicatesForThirtySeconds() {
        val policy = NotificationScreenPolicy()
        val submitted = mutableListOf<NotificationPreview>()
        val preview = { "A title" to "A short preview" }

        repeat(2) {
            policy.dispatch(
                consentGranted = true,
                packageName = "com.example.chat",
                ongoing = false,
                preview = preview,
                nowMillis = 5_000L + it,
                submit = submitted::add,
            )
        }
        policy.dispatch(
            consentGranted = true,
            packageName = "com.example.chat",
            ongoing = false,
            preview = preview,
            nowMillis = 36_000L,
            submit = submitted::add,
        )

        assertEquals(2, submitted.size)
        assertEquals("A title: A short preview", submitted.first().text)
        assertTrue(submitted.all { it.text.length <= 280 })
    }

    @Test
    fun ignoredAndOngoingNotificationsAreDiscarded() {
        val policy = NotificationScreenPolicy()
        var submissions = 0
        val submit: (NotificationPreview) -> Unit = { submissions += 1 }
        val preview = { "Title" to "Body" }

        policy.dispatch(true, "android", false, preview, 0L, submit)
        policy.dispatch(true, "com.example.chat", true, preview, 0L, submit)
        policy.dispatch(true, "com.example.chat", false, { null to " " }, 0L, submit)

        assertEquals(0, submissions)
    }
}
