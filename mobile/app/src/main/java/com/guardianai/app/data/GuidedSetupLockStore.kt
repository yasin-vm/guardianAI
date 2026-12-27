package com.guardianai.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Isolated storage and OS-permission check helper for Guided Setup Lock.
 * Checks ONLY Android OS permissions — never checks or forces privacy consents.
 */
object GuidedSetupLockStore {
    private const val PREFS_NAME = "guardian_setup_lock"
    private const val KEY_ENABLED_PREFIX = "enabled_"
    private const val KEY_LAST_TAMPER_AT = "last_tamper_alert_at"
    private const val KEY_LAST_TAMPER_SIGNATURE = "last_tamper_signature"
    private const val TAMPER_THROTTLE_MS = 10 * 60 * 1_000L

    const val PERM_USAGE_ACCESS = "Usage Access"
    const val PERM_NOTIFICATION_LISTENER = "Notification Access"
    const val PERM_LOCATION = "Location"
    const val PERM_NOTIFICATIONS = "Notifications"

    fun setEnabled(context: Context, childUserId: Int, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_ENABLED_PREFIX$childUserId", enabled)
            .apply()
    }

    fun isEnabled(context: Context, childUserId: Int): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("$KEY_ENABLED_PREFIX$childUserId", false)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    fun missingOsPermissions(context: Context): List<String> {
        val missing = mutableListOf<String>()
        if (!UsageAccess.isGranted(context)) {
            missing.add(PERM_USAGE_ACCESS)
        }
        if (!NotificationConsentStore.isListenerEnabled(context)) {
            missing.add(PERM_NOTIFICATION_LISTENER)
        }
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            missing.add(PERM_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(PERM_NOTIFICATIONS)
        }
        return missing
    }

    fun shouldSendTamperAlert(
        context: Context,
        missing: List<String>,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (missing.isEmpty()) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastAt = prefs.getLong(KEY_LAST_TAMPER_AT, 0L)
        val lastSignature = prefs.getString(KEY_LAST_TAMPER_SIGNATURE, null)
        val signature = missing.sorted().joinToString("|")
        return signature != lastSignature || nowEpochMillis - lastAt >= TAMPER_THROTTLE_MS
    }

    fun markTamperAlertSent(
        context: Context,
        missing: List<String>,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val signature = missing.sorted().joinToString("|")
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_TAMPER_AT, nowEpochMillis)
            .putString(KEY_LAST_TAMPER_SIGNATURE, signature)
            .apply()
    }

    fun formatMissingSummary(missing: List<String>): String =
        missing.joinToString(", ")
}
