package com.guardianai.app.data

import android.content.Context
import java.time.LocalDate
import java.util.Locale

enum class DnsDecision {
    ALLOW,
    BLOCK,
    SAFE_SEARCH_YOUTUBE,
    SAFE_SEARCH_GOOGLE,
}

/**
 * Pure local DNS filter policy + privacy-preserving blocked count.
 * Stores ONLY an integer count for the current day — ZERO domain names stored.
 */
object DnsFilterPolicy {
    private const val PREFS_NAME = "guardian_dns_filter"
    private const val KEY_COUNT_DAY = "blocked_count_day"
    private const val KEY_COUNT_VALUE = "blocked_count_value"

    private val BLOCKED_DOMAINS = setOf(
        // Safe local demo test domains
        "adult-test.guardianai.local",
        "betting-test.guardianai.local",
        "phishing-test.guardianai.local",
        // Adult / NSFW
        "pornhub.com",
        "xvideos.com",
        "xnxx.com",
        "xhamster.com",
        "redtube.com",
        "youporn.com",
        "chaturbate.com",
        "onlyfans.com",
        "brazzers.com",
        // Gambling / betting
        "bet365.com",
        "betway.com",
        "1xbet.com",
        "draftkings.com",
        "fanduel.com",
        "stake.com",
        "dream11.com",
        "parimatch.com",
        // Common phishing test / known bad examples
        "malware.testing.google.test",
    )

    private val YOUTUBE_SAFE_DOMAINS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
    )

    private val GOOGLE_SAFE_DOMAINS = setOf(
        "google.com",
        "www.google.com",
    )

    fun classifyDomain(rawDomain: String): DnsDecision {
        val domain = rawDomain.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (domain.isEmpty()) return DnsDecision.ALLOW

        if (BLOCKED_DOMAINS.any { blocked -> domain == blocked || domain.endsWith(".$blocked") }) {
            return DnsDecision.BLOCK
        }
        if (domain in YOUTUBE_SAFE_DOMAINS) {
            return DnsDecision.SAFE_SEARCH_YOUTUBE
        }
        if (domain in GOOGLE_SAFE_DOMAINS) {
            return DnsDecision.SAFE_SEARCH_GOOGLE
        }
        return DnsDecision.ALLOW
    }

    fun getBlockedCountToday(
        context: Context,
        dayKey: String = LocalDate.now().toString(),
    ): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedDay = prefs.getString(KEY_COUNT_DAY, null)
        return if (storedDay == dayKey) prefs.getInt(KEY_COUNT_VALUE, 0) else 0
    }

    fun incrementBlockedCountToday(
        context: Context,
        dayKey: String = LocalDate.now().toString(),
    ): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = getBlockedCountToday(context, dayKey) + 1
        prefs.edit()
            .putString(KEY_COUNT_DAY, dayKey)
            .putInt(KEY_COUNT_VALUE, next)
            .apply()
        return next
    }
}
