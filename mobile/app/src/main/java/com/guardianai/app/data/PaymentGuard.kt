package com.guardianai.app.data

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.guardianai.app.GuardianApplication
import com.guardianai.app.ui.PaymentGuardActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Isolated on-device payment & Play Store game-pack guard.
 * Reads ONLY visible non-password, non-editable checkout cue words inside the
 * strict allowlist of payment/store apps. Never reads OTPs, SMS, PINs, cards, or balances.
 */
object PaymentGuard {
    private const val TAG = "GuardianPayment"
    private const val DEBOUNCE_MS = 1_500L
    private const val MAX_DEPTH = 8
    private const val MAX_NODES = 80

    const val PLAY_STORE_PACKAGE = "com.android.vending"

    val UPI_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
    )

    val ALLOWLISTED_PACKAGES = UPI_PACKAGES + PLAY_STORE_PACKAGE

    private val CHECKOUT_CUES = listOf(
        "1-tap buy",
        "in-app purchase",
        "purchase",
        "subscribe",
        "robux",
        "diamonds",
        "buy",
        "uc",
    )

    private val lastScanAt = ConcurrentHashMap<String, Long>()

    fun isAllowlistedPaymentApp(packageName: String): Boolean =
        packageName in ALLOWLISTED_PACKAGES

    /**
     * Pure decision helper suitable for unit tests.
     * - Non-allowlisted apps never trigger.
     * - UPI apps trigger on open when BLOCKED, APPROVAL_REQUIRED, or ALLOWANCE_LIMITED with limitReached.
     * - Play Store triggers ONLY when blockGamePacks is true AND checkout cues appear.
     */
    fun isCheckoutTrigger(
        packageName: String,
        texts: List<String>,
        rule: CachedPaymentRule,
    ): Boolean {
        if (!isAllowlistedPaymentApp(packageName)) return false
        if (packageName == PLAY_STORE_PACKAGE) {
            if (!rule.blockGamePacks) return false
            return containsCheckoutCue(texts)
        }
        return when (rule.mode) {
            "BLOCKED", "APPROVAL_REQUIRED" -> true
            "ALLOWANCE_LIMITED" -> rule.limitReached
            else -> false
        }
    }

    internal fun containsCheckoutCue(texts: List<String>): Boolean {
        if (texts.isEmpty()) return false
        for (raw in texts) {
            val normalized = raw.trim().lowercase(Locale.ROOT)
            if (normalized.isEmpty()) continue
            for (cue in CHECKOUT_CUES) {
                val pattern = Regex("\\b${Regex.escape(cue)}\\b")
                if (pattern.containsMatchIn(normalized)) {
                    return true
                }
            }
        }
        return false
    }

    fun onAccessibilityEvent(
        context: Context,
        rootNodeProvider: () -> AccessibilityNodeInfo?,
        packageName: String,
        eventType: Int,
        scope: CoroutineScope,
    ) {
        if (!isAllowlistedPaymentApp(packageName)) return
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }
        if (packageName in UPI_PACKAGES && eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }
        val app = context.applicationContext as? GuardianApplication ?: return
        val session = app.container.tokenStore.currentSession() ?: return
        if (session.role != UserRole.CHILD) return

        val now = SystemClock.elapsedRealtime()
        val prev = lastScanAt[packageName] ?: 0L
        if (now - prev < DEBOUNCE_MS) return
        lastScanAt[packageName] = now

        val rule = PaymentGuardStore.read(context)
        val texts = if (packageName == PLAY_STORE_PACKAGE) {
            extractVisibleTextSafely(rootNodeProvider())
        } else {
            emptyList()
        }

        if (PaymentGuardStore.isTemporarilyApproved(context, packageName)) return
        if (!isCheckoutTrigger(packageName, texts, rule)) return

        val guardIntent = Intent(context, PaymentGuardActivity::class.java)
            .putExtra(PaymentGuardActivity.EXTRA_SOURCE_APP, packageName)
            .putExtra(PaymentGuardActivity.EXTRA_MODE, rule.mode)
            .putExtra(PaymentGuardActivity.EXTRA_LIMIT_REACHED, rule.limitReached)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        runCatching { context.startActivity(guardIntent) }
            .onFailure { Log.d(TAG, "PaymentGuard launch skipped: ${it.javaClass.simpleName}") }

        if (PaymentGuardStore.shouldReportAttempt(context, packageName)) {
            PaymentGuardStore.markAttemptReported(context, packageName)
            scope.launch(Dispatchers.IO) {
                runCatching {
                    app.container.api.reportPaymentAttempt(
                        PaymentAttemptRequest(
                            source_app = packageName,
                            note = if (packageName == PLAY_STORE_PACKAGE) {
                                "Game or in-app checkout screen"
                            } else {
                                "Payment app opened"
                            },
                        ),
                    )
                }.onFailure {
                    Log.w(TAG, "Payment attempt report failed: ${it.javaClass.simpleName}: ${it.message}")
                }
            }
        }
    }

    private fun extractVisibleTextSafely(root: AccessibilityNodeInfo?): List<String> {
        if (root == null) return emptyList()
        val results = ArrayList<String>(16)
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = stack.removeLast()
            visited += 1
            if (node.isPassword || node.isEditable) continue
            val className = node.className?.toString().orEmpty()
            if (className.contains("EditText", ignoreCase = true)) continue
            node.text?.toString()?.takeIf { it.isNotBlank() && it.length <= 80 }?.let {
                results.add(it)
            }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 80 }?.let {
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
