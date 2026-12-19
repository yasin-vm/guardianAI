package com.guardianai.app.data

import android.content.Context
import androidx.core.app.NotificationManagerCompat

object NotificationConsentStore {
    private const val PREFERENCES = "notification_consent"
    private const val GRANTED_KEY = "notification_content_granted"

    fun isGranted(context: Context): Boolean = context
        .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        .getBoolean(GRANTED_KEY, false)

    fun cache(context: Context, granted: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(GRANTED_KEY, granted)
            .apply()
    }

    fun isListenerEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
}
