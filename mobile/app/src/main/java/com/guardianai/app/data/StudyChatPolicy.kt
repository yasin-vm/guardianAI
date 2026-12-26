package com.guardianai.app.data

private val lazyStudyChatReplies = setOf(
    "idk",
    "i don't know",
    "i don t know",
    "dont know",
    "don't know",
    "don t know",
    "skip",
    "next",
    "hint",
    "answer",
    "tell me",
    "give answer",
    "give me the answer",
    "show answer",
    "show me the answer",
    "just tell me",
    "pls",
    "ok",
)

private val shortMathAttempt = Regex("""\b[a-z]\s*=\s*-?\d+\b""", RegexOption.IGNORE_CASE)

fun isLazyShortcutAttempt(text: String): Boolean {
    val normalized = text.trim()
        .lowercase()
        .replace('’', '\'')
        .replace(Regex("[^a-z0-9']+"), " ")
        .trim()

    if (normalized in lazyStudyChatReplies) return true
    if (shortMathAttempt.containsMatchIn(text)) return false

    return normalized.count(Char::isLetterOrDigit) < 4
}

fun nextStudyChatHintLevel(
    userMessage: String,
    currentTutorMode: String,
    currentHintLevel: Int,
    responseTutorMode: String,
    responseNextHintLevel: Int,
): Int {
    val activeProblem = currentHintLevel >= 2 ||
        currentTutorMode == "hint_first" ||
        currentTutorMode == "step_by_step"
    if (activeProblem && isLazyShortcutAttempt(userMessage)) {
        return currentHintLevel
    }

    if (responseTutorMode == "answer_revealed" || responseTutorMode == "direct_chat") {
        return 1
    }
    return responseNextHintLevel.coerceIn(1, 3)
}
