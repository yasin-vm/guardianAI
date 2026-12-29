package com.guardianai.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow

data class CachedPaymentRule(
    val mode: String = "APPROVAL_REQUIRED",
    val dailyLimitInr: Int = 0,
    val monthlyLimitInr: Int = 0,
    val spentTodayInr: Int = 0,
    val spentMonthInr: Int = 0,
    val limitReached: Boolean = false,
    val blockGamePacks: Boolean = true,
)

/**
 * Isolated local cache for the child's active payment/game-pack limit rule
 * and 60-second purchase-attempt alert throttle.
 */
object PaymentGuardStore {
    private const val PREFS_NAME = "guardian_payment_guard"
    private const val KEY_MODE = "mode"
    private const val KEY_DAILY_LIMIT = "daily_limit_inr"
    private const val KEY_MONTHLY_LIMIT = "monthly_limit_inr"
    private const val KEY_SPENT_TODAY = "spent_today_inr"
    private const val KEY_SPENT_MONTH = "spent_month_inr"
    private const val KEY_LIMIT_REACHED = "limit_reached"
    private const val KEY_BLOCK_GAME_PACKS = "block_game_packs"
    private const val KEY_LAST_ATTEMPT_PREFIX = "last_attempt_"
    private const val ATTEMPT_THROTTLE_MS = 60_000L
    private const val KEY_APPROVAL_PREFIX = "approval_until_"
    val approvalFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)

    fun saveSummary(context: Context, summary: PaymentSummaryDto) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, summary.rule.mode)
            .putInt(KEY_DAILY_LIMIT, summary.rule.daily_limit_inr)
            .putInt(KEY_MONTHLY_LIMIT, summary.rule.monthly_limit_inr)
            .putInt(KEY_SPENT_TODAY, summary.spent_today_inr)
            .putInt(KEY_SPENT_MONTH, summary.spent_month_inr)
            .putBoolean(KEY_LIMIT_REACHED, summary.limit_reached)
            .putBoolean(KEY_BLOCK_GAME_PACKS, summary.rule.block_game_packs)
            .apply()
    }

    fun read(context: Context): CachedPaymentRule {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return CachedPaymentRule(
            mode = prefs.getString(KEY_MODE, "APPROVAL_REQUIRED") ?: "APPROVAL_REQUIRED",
            dailyLimitInr = prefs.getInt(KEY_DAILY_LIMIT, 0),
            monthlyLimitInr = prefs.getInt(KEY_MONTHLY_LIMIT, 0),
            spentTodayInr = prefs.getInt(KEY_SPENT_TODAY, 0),
            spentMonthInr = prefs.getInt(KEY_SPENT_MONTH, 0),
            limitReached = prefs.getBoolean(KEY_LIMIT_REACHED, false),
            blockGamePacks = prefs.getBoolean(KEY_BLOCK_GAME_PACKS, true),
        )
    }

    fun grantTemporaryApproval(
        context: Context,
        packageName: String?,
        durationMs: Long = 10 * 60 * 1000L,
    ) {
        val packageKey = packageName?.takeIf(String::isNotBlank) ?: return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong("$KEY_APPROVAL_PREFIX$packageKey", System.currentTimeMillis() + durationMs)
            .apply()
    }

    fun isTemporarilyApproved(context: Context, packageName: String?): Boolean {
        val packageKey = packageName?.takeIf(String::isNotBlank) ?: return false
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$KEY_APPROVAL_PREFIX$packageKey"
        val approvedUntil = preferences.getLong(key, 0L)
        if (approvedUntil > System.currentTimeMillis()) return true
        if (approvedUntil != 0L) preferences.edit().remove(key).apply()
        return false
    }

    fun shouldReportAttempt(
        context: Context,
        sourceApp: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastAt = prefs.getLong("$KEY_LAST_ATTEMPT_PREFIX$sourceApp", 0L)
        return nowEpochMillis - lastAt >= ATTEMPT_THROTTLE_MS
    }

    fun markAttemptReported(
        context: Context,
        sourceApp: String,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong("$KEY_LAST_ATTEMPT_PREFIX$sourceApp", nowEpochMillis)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
