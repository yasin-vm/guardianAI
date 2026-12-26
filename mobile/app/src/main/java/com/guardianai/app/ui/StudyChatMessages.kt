package com.guardianai.app.ui

data class StudyChatMessage(
    val id: Long,
    val role: String,
    val text: String,
    val aiSource: String? = null,
    val tutorMode: String? = null,
    val safetyFlagged: Boolean = false,
)

data class StudyChatShortcutUpdate(
    val messages: List<StudyChatMessage>,
    val hintLevel: Int,
)

fun lazyShortcutStudyChatUpdate(
    userMessage: String,
    currentHintLevel: Int,
    activeTutorMode: String?,
    firstMessageId: Long,
): StudyChatShortcutUpdate {
    val tutorMode = activeTutorMode ?: "hint_first"
    return StudyChatShortcutUpdate(
        messages = listOf(
            StudyChatMessage(
                id = firstMessageId,
                role = "user",
                text = userMessage,
                tutorMode = activeTutorMode,
            ),
            StudyChatMessage(
                id = firstMessageId + 1,
                role = "assistant",
                text = "I can't jump to the answer yet! Write your best guess or the very first step — even if you're unsure — and I'll guide you from there.",
                aiSource = "rule_fallback",
                tutorMode = tutorMode,
            ),
        ),
        hintLevel = currentHintLevel,
    )
}
