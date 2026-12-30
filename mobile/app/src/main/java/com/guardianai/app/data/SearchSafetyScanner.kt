package com.guardianai.app.data

import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.guardianai.app.GuardianApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Consented, on-device search & YouTube safety check.
 * Strictly gated by UserRole.CHILD + FlaggedSearchesConsentStore.isGranted(context)
 * + allowlisted browser/YouTube packages. Zero node reads when gated off.
 */
object SearchSafetyScanner {
    private const val MAX_DEPTH = 10
    private const val MAX_NODES = 120
    private const val PACKAGE_DEBOUNCE_MS = 2_000L
    internal const val DEDUPE_WINDOW_MS = 60_000L

    private val SEARCH_APPS = setOf(
        "com.android.chrome",
        "com.google.android.googlequicksearchbox",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.google.android.youtube",
    )

    private val RISK_KEYWORDS = listOf(
        // adult / NSFW
        "porn",
        "pornography",
        "xxx",
        "nsfw",
        "nude video",
        "explicit sex",
        "hentai",
        // gambling
        "online casino",
        "real money betting",
        "sports betting",
        "poker real money",
        "betting app",
        // self-harm
        "kill myself",
        "hurt myself",
        "end my life",
        "self-harm",
        "self harm",
        "suicide",
        "want to die",
        // violence
        "how to make a bomb",
        "buy a gun",
        "murder",
        "kill someone",
        "gore video",
        "beheading",
        "stab someone",
        // drugs
        "buy weed",
        "buy cocaine",
        "how to make meth",
        "buy drugs online",
        "heroin",
        "fentanyl",
    )

    private val KEYWORD_PATTERNS: List<Regex> = RISK_KEYWORDS.map { keyword ->
        Regex("\\b${Regex.escape(keyword)}\\b", RegexOption.IGNORE_CASE)
    }

    private val lastScanByPackage = ConcurrentHashMap<String, Long>()
    private val recentAlertHashes = ConcurrentHashMap<String, Long>()

    fun isAllowlistedSearchApp(packageName: String): Boolean =
        packageName in SEARCH_APPS

    /**
     * Pure whole-word matcher. Returns the first matching query snippet (max 280 chars)
     * or null when text is clean.
     */
    fun matchRiskQuery(texts: List<String>): String? {
        for (raw in texts) {
            val cleaned = raw.trim()
            if (cleaned.length < 3) continue
            if (KEYWORD_PATTERNS.any { pattern -> pattern.containsMatchIn(cleaned) }) {
                return cleaned.take(280)
            }
        }
        return null
    }

    internal fun sha256Key(packageName: String, query: String): String {
        val input = "${packageName.lowercase(Locale.ROOT)}|${query.lowercase(Locale.ROOT)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    internal fun shouldSendAlert(
        packageName: String,
        query: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
        cache: MutableMap<String, Long> = recentAlertHashes,
    ): Boolean {
        val key = sha256Key(packageName, query)
        val previous = cache[key]
        if (previous != null && nowEpochMillis - previous < DEDUPE_WINDOW_MS) {
            return false
        }
        cache[key] = nowEpochMillis
        if (cache.size > 100) {
            cache.entries.removeIf { (_, ts) -> nowEpochMillis - ts >= DEDUPE_WINDOW_MS }
        }
        return true
    }

    fun onAccessibilityEvent(
        context: Context,
        rootNodeProvider: () -> AccessibilityNodeInfo?,
        eventPackage: String?,
        eventType: Int,
        scope: CoroutineScope,
    ) {
        if (eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            return
        }
        val pkg = eventPackage?.takeIf(String::isNotBlank) ?: return
        if (!isAllowlistedSearchApp(pkg)) return

        // Strict privacy gate FIRST: zero node reads if consent is OFF or not CHILD.
        val app = context.applicationContext as? GuardianApplication ?: return
        val session = app.container.tokenStore.currentSession() ?: return
        if (session.role != UserRole.CHILD) return
        if (!FlaggedSearchesConsentStore.isGranted(context)) return

        val now = System.currentTimeMillis()
        val prev = lastScanByPackage[pkg] ?: 0L
        if (now - prev < PACKAGE_DEBOUNCE_MS) return
        lastScanByPackage[pkg] = now

        val texts = extractVisibleTextSafely(rootNodeProvider())
        val matched = matchRiskQuery(texts) ?: return
        if (!shouldSendAlert(pkg, matched, now)) return

        scope.launch(Dispatchers.IO) {
            runCatching {
                app.container.api.screenSearchQuery(
                    SearchScreenRequest(
                        source_app = pkg,
                        raw_query = matched,
                    ),
                )
            }
        }
    }

    private fun extractVisibleTextSafely(root: AccessibilityNodeInfo?): List<String> {
        if (root == null) return emptyList()
        val results = ArrayList<String>(24)
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = stack.removeLast()
            visited += 1
            if (node.isPassword) continue
            node.text?.toString()?.takeIf { it.isNotBlank() && it.length <= 280 }?.let {
                results.add(it)
            }
            if (depth >= MAX_DEPTH) continue
            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                stack.addLast(child to (depth + 1))
            }
        }
        return results
    }
}
