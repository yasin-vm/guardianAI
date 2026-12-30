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
 * Consented, on-device in-chat safety check for allowlisted messaging apps.
 * Runs strictly in memory when `notification_content` consent is GRANTED and
 * active role is UserRole.CHILD. Zero network call and zero storage on clean text.
 */
object InChatSafetyScanner {
    private const val MAX_DEPTH = 10
    private const val MAX_NODES = 120
    private const val PACKAGE_DEBOUNCE_MS = 2_000L
    internal const val DEDUPE_WINDOW_MS = 60_000L

    private val MESSAGING_APPS = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.instagram.android",
        "org.telegram.messenger",
        "com.snapchat.android",
        "com.google.android.apps.messaging",
        "com.facebook.orca",
        "com.discord",
    )

    private val RISK_KEYWORDS = listOf(
        // self-harm
        "kill yourself",
        "kill myself",
        "end your life",
        "hurt yourself",
        "hurt myself",
        "self-harm",
        "suicide",
        "want to die",
        // explicit solicitation
        "send nudes",
        "send nude",
        "naked picture",
        "naked pictures",
        "explicit photo",
        "explicit photos",
        "send explicit",
        "blackmail",
        "leak your",
        "expose your",
        // harassment
        "i will hurt you",
        "i will find you",
        "threaten you",
        "nobody likes you",
        "you are worthless",
        "kill you",
        "i will kill you",
        "going to kill you",
        "gonna kill you",
        "kidnap",
        "abduct",
        "grab you",
        "take you away",
        "hurt your family",
        "know where you live",
        "beat you up",
        "find you and",
        "stab you",
        "shoot you",
        "murder you",
        // cyberbullying
        "loser",
        "ugly",
        "shut up",
        "everyone hates you",
        "made fun of you",
    )

    private val KEYWORD_SEVERITY: List<Pair<Regex, Int>> = RISK_KEYWORDS.map { keyword ->
        val severityRank = when (keyword) {
            "kill yourself",
            "kill myself",
            "end your life",
            "hurt yourself",
            "hurt myself",
            "self-harm",
            "suicide",
            "want to die",
            "send nudes",
            "send nude",
            "naked picture",
            "naked pictures",
            "explicit photo",
            "explicit photos",
            "send explicit",
            "blackmail",
            "leak your",
            "expose your",
            "kill you",
            "i will kill you",
            "going to kill you",
            "gonna kill you",
            "kidnap",
            "abduct",
            "grab you",
            "take you away",
            "hurt your family",
            "know where you live",
            "beat you up",
            "find you and",
            "stab you",
            "shoot you",
            "murder you",
            -> 3
            "i will hurt you",
            "i will find you",
            "threaten you",
            "nobody likes you",
            "you are worthless",
            -> 2
            else -> 1
        }
        Regex("\\b${Regex.escape(keyword)}\\b", RegexOption.IGNORE_CASE) to severityRank
    }

    private val lastScanByPackage = ConcurrentHashMap<String, Long>()
    private val recentAlertHashes = ConcurrentHashMap<String, Long>()

    fun isAllowlistedMessagingApp(packageName: String): Boolean =
        packageName in MESSAGING_APPS

    /**
     * Whole-word on-device keyword check. Scans ALL visible texts and returns the
     * highest-severity matching snippet (max 280 chars) so a HIGH threat like
     * "i will kill you" is never suppressed by an earlier LOW match like "loser".
     */
    fun matchRiskSnippet(texts: List<String>): String? {
        var bestSnippet: String? = null
        var bestRank = 0
        for (raw in texts) {
            val cleaned = raw.trim()
            if (cleaned.length < 3) continue
            val lineRank = riskRank(cleaned)
            if (lineRank > bestRank) {
                bestRank = lineRank
                bestSnippet = cleaned.take(280)
                if (bestRank == 3) break
            }
        }
        return bestSnippet
    }

    internal fun matchRiskSeverity(texts: List<String>): Int =
        texts.asSequence()
            .map { riskRank(it.trim()) }
            .maxOrNull() ?: 0

    private fun riskRank(text: String): Int {
        var bestRank = 0
        for ((pattern, rank) in KEYWORD_SEVERITY) {
            if (rank > bestRank && pattern.containsMatchIn(text)) {
                bestRank = rank
            }
        }
        return bestRank
    }

    internal fun sha256Key(packageName: String, snippet: String): String {
        val input = "${packageName.lowercase(Locale.ROOT)}|${snippet.lowercase(Locale.ROOT)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    internal fun shouldSendAlert(
        packageName: String,
        snippet: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
        cache: MutableMap<String, Long> = recentAlertHashes,
    ): Boolean {
        val key = sha256Key(packageName, snippet)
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
        if (!isAllowlistedMessagingApp(pkg)) return

        // Strict privacy gate FIRST: zero node reads if consent is OFF or not CHILD.
        val container = (context.applicationContext as? GuardianApplication)?.container ?: return
        val session = container.tokenStore.currentSession()
        if (session?.role != UserRole.CHILD) return
        if (!NotificationConsentStore.isGranted(context)) return

        val now = System.currentTimeMillis()
        val lastScan = lastScanByPackage[pkg]
        if (lastScan != null && now - lastScan < PACKAGE_DEBOUNCE_MS) return
        lastScanByPackage[pkg] = now

        val node = rootNodeProvider() ?: return
        val collectedTexts = ArrayList<String>(32)
        val visited = intArrayOf(0)
        collectVisibleTexts(node, depth = 0, visited = visited, out = collectedTexts)

        // Zero network call and zero storage if no risk keyword matches.
        val matchedSnippet = matchRiskSnippet(collectedTexts) ?: return
        if (!shouldSendAlert(pkg, matchedSnippet, now)) return

        val appLabel = try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                .takeIf(String::isNotBlank)
        } catch (_: Exception) {
            null
        } ?: pkg

        scope.launch(Dispatchers.IO) {
            runCatching {
                container.api.screenNotification(
                    NotificationScreenRequest(
                        source_app = appLabel,
                        raw_text = matchedSnippet,
                    ),
                )
            }
        }
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo?,
        depth: Int,
        visited: IntArray,
        out: MutableList<String>,
    ) {
        if (node == null || depth > MAX_DEPTH || visited[0] >= MAX_NODES) return
        visited[0] += 1

        if (node.isPassword || node.isEditable) return

        val text = node.text?.toString()
        if (!text.isNullOrBlank()) {
            out.add(text)
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (visited[0] >= MAX_NODES) break
            collectVisibleTexts(node.getChild(i), depth + 1, visited, out)
        }
    }
}
