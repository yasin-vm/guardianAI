package com.guardianai.app.data

import android.content.Context

/**
 * Mirrors NotificationConsentStore for the child's `flagged_searches` consent.
 * Defaults to false (REVOKED) and is cleared on sign-out.
 */
object FlaggedSearchesConsentStore {
    private const val PREFERENCES = "flagged_searches_consent"
    private const val GRANTED_KEY = "flagged_searches_granted"

    fun isGranted(context: Context): Boolean = context
        .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        .getBoolean(GRANTED_KEY, false)

    fun cache(context: Context, granted: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(GRANTED_KEY, granted)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
