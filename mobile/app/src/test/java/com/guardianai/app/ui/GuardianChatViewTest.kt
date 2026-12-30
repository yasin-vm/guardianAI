package com.guardianai.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GuardianChatViewTest {
    @Test
    fun assistantRepliesRemoveMarkdownArtifactsAndKeepParagraphSpacing() {
        assertEquals(
            "First paragraph\n\nSecond paragraph",
            cleanAssistantReplyMarkdown("> **First paragraph**\n\n> Second paragraph"),
        )
    }
}
