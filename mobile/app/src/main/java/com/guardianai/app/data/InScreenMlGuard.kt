package com.guardianai.app.data

import android.content.Context
import android.os.BatteryManager
import android.util.Log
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
 * Battery-friendly on-device ML in-screen safety guard for messaging/social apps.
 * Works even when notifications are turned off or while actively inside a chat.
 *
 * Strictly gated by:
 * - UserRole.CHILD
 * - NotificationConsentStore.isGranted(context) (zero bypass!)
 * - Allowlisted messaging/social packages
 * - Battery-aware debounce (15 s when < 20% and not charging, else 3 s) + 60 s SHA-256 dedupe
 */
object InScreenMlGuard {
    private const val TAG = "GuardianOnDeviceMl"
    private const val MAX_DEPTH = 10
    private const val MAX_NODES = 100
    private const val NORMAL_DEBOUNCE_MS = 3_000L
    private const val LOW_BATTERY_DEBOUNCE_MS = 15_000L
    private const val LOW_BATTERY_PCT = 20
    private const val DEDUPE_WINDOW_MS = 60_000L

    private val MONITORED_APPS = setOf(
        "com.whatsapp",
        "com.instagram.android",
        "org.telegram.messenger",
        "com.snapchat.android",
    )

    private val EMAIL_RE = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val PHONE_RE = Regex("\\b(?:\\+?91[\\s.-]?)?[6-9]\\d{9}\\b|\\b\\d{10,}\\b")
    private val URL_RE = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    private val lastScanByPackage = ConcurrentHashMap<String, Long>()
    private val recentHashes = ConcurrentHashMap<String, Long>()

    fun isAllowlistedApp(packageName: String): Boolean = packageName in MONITORED_APPS

    private fun debounceMsForBattery(context: Context): Long {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return NORMAL_DEBOUNCE_MS
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return if (!charging && pct in 1 until LOW_BATTERY_PCT) {
            LOW_BATTERY_DEBOUNCE_MS
        } else {
            NORMAL_DEBOUNCE_MS
        }
    }

    private fun scrubPii(text: String): String =
        text
            .replace(EMAIL_RE, "[email]")
            .replace(URL_RE, "[url]")
            .replace(PHONE_RE, "[phone]")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(280)

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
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
        if (!isAllowlistedApp(pkg)) return

        // Strict privacy gate FIRST: zero node reads if consent is OFF or not CHILD.
        val app = context.applicationContext as? GuardianApplication ?: return
        val session = app.container.tokenStore.currentSession() ?: return
        if (session.role != UserRole.CHILD) return
        if (!NotificationConsentStore.isGranted(context)) return

        val now = System.currentTimeMillis()
        val debounceMs = debounceMsForBattery(context)
        val prev = lastScanByPackage[pkg] ?: 0L
        if (now - prev < debounceMs) return
        lastScanByPackage[pkg] = now

        val texts = extractVisibleTextSafely(rootNodeProvider())
        if (texts.isEmpty()) return

        var bestCleaned: String? = null
        var bestResult: MlClassification? = null
        var bestRank = -1
        for (raw in texts) {
            val cleaned = raw.trim()
            if (cleaned.length < 4) continue
            val result = OnDeviceHarmClassifier.classify(context, cleaned)
            val hasSubtleCue = OnDeviceHarmClassifier.hasSubtleHarassmentCue(cleaned)
            if (result.riskTier == HarmRiskTier.SAFE && !hasSubtleCue) continue

            val key = sha256("${pkg.lowercase(Locale.ROOT)}|${cleaned.lowercase(Locale.ROOT)}")
            val lastSent = recentHashes[key]
            if (lastSent != null && now - lastSent < DEDUPE_WINDOW_MS) continue

            val rank = when (result.riskTier) {
                HarmRiskTier.HIGH_RISK -> 3
                HarmRiskTier.GRAY_ZONE -> 2
                HarmRiskTier.SAFE -> if (hasSubtleCue) 1 else 0
            }
            if (rank > bestRank ||
                (rank == bestRank && result.riskProbability > (bestResult?.riskProbability ?: 0f))
            ) {
                bestRank = rank
                bestCleaned = cleaned
                bestResult = result
            }
        }

        val chosenText = bestCleaned ?: return
        val chosenResult = bestResult ?: return
        val chosenKey = sha256("${pkg.lowercase(Locale.ROOT)}|${chosenText.lowercase(Locale.ROOT)}")
        recentHashes[chosenKey] = now
        if (recentHashes.size > 100) {
            recentHashes.entries.removeIf { (_, ts) -> now - ts >= DEDUPE_WINDOW_MS }
        }

        val scrubbed = scrubPii(chosenText)
        val routedTier = chosenResult.riskTier.takeUnless { it == HarmRiskTier.SAFE }
            ?: HarmRiskTier.GRAY_ZONE
        Log.d(
            TAG,
            "Routing on-device screening pkg=$pkg tier=$routedTier " +
                "label=${chosenResult.label} risk=${chosenResult.riskProbability}",
        )
        val tierMarker = if (routedTier == HarmRiskTier.HIGH_RISK) "high" else "gray"
        scope.launch(Dispatchers.IO) {
            runCatching {
                app.container.api.screenNotification(
                    NotificationScreenRequest(
                        source_app = pkg,
                        raw_text = scrubbed,
                        ml_tier = tierMarker,
                    ),
                )
            }.onFailure {
                Log.w(TAG, "ML escalation failed: ${it.javaClass.simpleName}")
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
            if (node.isPassword || node.isEditable) continue
            val className = node.className?.toString().orEmpty()
            if (className.contains("EditText", ignoreCase = true)) continue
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
