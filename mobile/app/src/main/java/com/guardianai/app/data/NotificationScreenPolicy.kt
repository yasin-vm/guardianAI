package com.guardianai.app.data

import java.security.MessageDigest

data class NotificationPreview(
    val sourceApp: String,
    val text: String,
)

/** In-memory-only gate and short-lived deduplicator for consented previews. */
class NotificationScreenPolicy(
    private val deduplicationWindowMillis: Long = 30_000L,
    private val maxEntries: Int = 100,
) {
    private val recent = LinkedHashMap<String, Long>()

    @Synchronized
    fun dispatch(
        consentGranted: Boolean,
        packageName: String,
        ongoing: Boolean,
        preview: () -> Pair<String?, String?>,
        nowMillis: Long,
        submit: (NotificationPreview) -> Unit,
    ) {
        if (!consentGranted || packageName in IGNORED_PACKAGES || ongoing) return

        val (title, text) = preview()
        val combined = listOfNotNull(title, text)
            .map { it.trim() }
            .filter(String::isNotEmpty)
            .joinToString(": ")
            .take(MAX_PREVIEW_CHARS)
        if (combined.isBlank()) return

        val expiry = nowMillis - deduplicationWindowMillis
        recent.entries.removeAll { it.value < expiry }
        val key = sha256("$packageName\u0000$combined")
        if (recent.containsKey(key)) return
        recent[key] = nowMillis
        while (recent.size > maxEntries) {
            recent.remove(recent.entries.first().key)
        }
        submit(NotificationPreview(sourceApp = packageName, text = combined))
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private companion object {
        const val MAX_PREVIEW_CHARS = 280
        val IGNORED_PACKAGES = setOf("com.guardianai.app", "com.android.systemui", "android")
    }
}
