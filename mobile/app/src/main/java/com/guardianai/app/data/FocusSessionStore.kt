package com.guardianai.app.data

import android.content.Context
import java.time.OffsetDateTime

/**
 * Persists the active Focus Mode deadline locally so AccessibilityService can
 * enforce redirection immediately without relying on ViewModel memory.
 */
object FocusSessionStore {
    private const val PREFS_NAME = "guardian_focus_session"
    private const val KEY_ENDS_AT_MILLIS = "focus_ends_at_millis"
    private const val KEY_SESSION_ID = "focus_session_id"
    private const val KEY_CHILD_USER_ID = "focus_child_user_id"

    val IGNORED_SYSTEM_PACKAGES = setOf(
        "com.android.dialer",
        "com.android.emergency",
        "com.android.incallui",
        "com.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.settings",
        "com.android.systemui",
        "com.google.android.dialer",
        "com.google.android.packageinstaller",
        "com.google.android.permissioncontroller",
        "com.miui.securityadd",
        "com.miui.securitycenter",
        "com.motorola.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
    )

    private val FOCUS_EXEMPT_PACKAGES = IGNORED_SYSTEM_PACKAGES

    fun saveActiveSession(
        context: Context,
        childUserId: Int,
        sessionId: Int,
        startedAtIso: String,
        durationMins: Int,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val endsAtMillis = computeFocusEndsAtMillis(startedAtIso, durationMins, nowEpochMillis)
        if (endsAtMillis == null || endsAtMillis <= nowEpochMillis) {
            clear(context)
            return
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CHILD_USER_ID, childUserId)
            .putInt(KEY_SESSION_ID, sessionId)
            .putLong(KEY_ENDS_AT_MILLIS, endsAtMillis)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_CHILD_USER_ID)
            .remove(KEY_SESSION_ID)
            .remove(KEY_ENDS_AT_MILLIS)
            .apply()
    }

    fun activeEndsAtMillis(
        context: Context,
        childUserId: Int,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Long? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedChildId = prefs.getInt(KEY_CHILD_USER_ID, -1)
        val endsAtMillis = prefs.getLong(KEY_ENDS_AT_MILLIS, 0L)
        if (endsAtMillis <= 0L || storedChildId != childUserId) {
            return null
        }
        if (nowEpochMillis >= endsAtMillis) {
            clear(context)
            return null
        }
        return endsAtMillis
    }

    fun computeFocusEndsAtMillis(
        startedAtIso: String,
        durationMins: Int,
        fallbackStartEpochMillis: Long = System.currentTimeMillis(),
    ): Long? {
        if (durationMins <= 0) return null
        val startEpochMillis = try {
            OffsetDateTime.parse(startedAtIso).toInstant().toEpochMilli()
        } catch (_: RuntimeException) {
            fallbackStartEpochMillis
        }
        return startEpochMillis + durationMins * 60_000L
    }

    fun isFocusExemptPackage(
        packageName: String,
        appPackageName: String = "com.guardianai.app",
        homePackageName: String? = null,
    ): Boolean = packageName == appPackageName ||
        packageName == "com.guardianai.app" ||
        (homePackageName != null && packageName == homePackageName) ||
        packageName in FOCUS_EXEMPT_PACKAGES
}
