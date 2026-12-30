package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.guardianai.app.GuardianApplication
import com.guardianai.app.R
import com.guardianai.app.data.AlertRefreshSignal
import com.guardianai.app.data.PaymentGuardStore
import com.guardianai.app.data.PolicyRefreshSignal
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.Locale

class GuardianMessagingService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        ensureEmergencyChannel(this)
    }

    override fun onNewToken(token: String) {
        FcmRegistration.registerIfConfigured(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val type = message.data["type"].orEmpty()
        val childId = message.data["child_id"]
        val alertId = message.data["alert_id"]
        val messageTitle = message.data["title"] ?: message.notification?.title
        val messageBody = message.data["body"] ?: message.notification?.body
        val notificationTag = message.data["notification_tag"]
        val severity = message.data["severity"]
        val riskCategory = message.data["category"].orEmpty()
        Log.d("GuardianFCM", "onMessageReceived type=$type hasNotification=${message.notification != null}")
        if (type in ALERT_REFRESH_TYPES) {
            AlertRefreshSignal.notifyAlertReceived()
        }
        fun showAlert(title: String, body: String, urgent: Boolean = false) {
            showNotification(
                title = title,
                body = body,
                urgent = urgent,
                type = type,
                childId = childId,
                alertId = alertId,
                notificationTag = notificationTag,
                severity = severity,
                riskCategory = riskCategory,
            )
        }
        if (type == "SYNC_POLICIES" || type.contains("APPROVED") ||
            type.contains("DENIED")
        ) {
            TelemetryWork.syncNow(applicationContext)
        }
        if (type == "SYNC_POLICIES") {
            val container = (applicationContext as? GuardianApplication)?.container
            val session = container?.tokenStore?.currentSession()
            if (container != null && session?.role == UserRole.CHILD) {
                val dao = container.database.telemetryDao()
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        syncChildPoliciesToCache(
                            container.api,
                            dao,
                            session.userId,
                            minIntervalMs = 0L,
                        )
                        PolicyRefreshSignal.notifyPoliciesUpdated()
                    }
                }
            }
        }
        when (type) {
            "SOS_EMERGENCY" -> {
                SosAlarmPlayer.start(applicationContext)
                showNotification(
                    title = messageTitle ?: "Emergency SOS",
                    body = messageBody ?: "A child has sent an emergency SOS.",
                    urgent = true,
                    sosAlarm = true,
                    type = type,
                    childId = childId,
                    alertId = alertId,
                    notificationTag = notificationTag,
                )
            }
            "GEOFENCE_ENTRY" -> showAlert(
                title = messageTitle ?: "Safe zone entered",
                body = messageBody ?: "A child entered a safe zone.",
                urgent = true,
            )
            "GEOFENCE_EXIT" -> showAlert(
                title = messageTitle ?: "Safe zone exited",
                body = messageBody ?: "A child left a safe zone.",
                urgent = true,
            )
            "RESTRICTED_ZONE_ENTRY" -> showAlert(
                title = messageTitle ?: "Restricted zone entered",
                body = messageBody ?: "A child entered a restricted zone.",
                urgent = true,
            )
            "MOCK_GPS_DETECTED" -> showAlert(
                title = messageTitle ?: "Fake GPS detected",
                body = messageBody ?: "A device reported a mock location.",
                urgent = true,
            )
            "FLAGGED_NOTIFICATION" -> showAlert(
                title = messageTitle ?: "Safety alert",
                body = messageBody ?: "A notification was flagged for review.",
                urgent = true,
            )
            "FLAGGED_SEARCH" -> showAlert(
                title = messageTitle ?: "Search Safety Alert",
                body = messageBody ?: "A risky search was detected.",
                urgent = true,
            )
            "PERMISSION_TAMPER" -> showAlert(
                title = messageTitle ?: "Safety Permission Off",
                body = messageBody ?: "A required safety permission was turned off.",
                urgent = true,
            )
            "PURCHASE_ATTEMPT" -> showAlert(
                title = messageTitle ?: "Purchase Attempt",
                body = messageBody ?: "A purchase screen was opened on the child device.",
                urgent = true,
            )
            "PAYMENT_LIMIT_REACHED" -> showAlert(
                title = messageTitle ?: "Allowance Limit Reached",
                body = messageBody ?: "The child reached their agreed spending limit.",
                urgent = true,
            )
            "PAYMENT_APPROVED" -> {
                val approvedPackage = message.data["package_name"]
                    ?: message.notification?.body
                        ?.substringAfterLast(" for ", "")
                        ?.removeSuffix(".")
                        ?.takeIf(String::isNotBlank)
                approvedPackage?.let {
                    PaymentGuardStore.grantTemporaryApproval(this, it)
                    PaymentGuardStore.approvalFlow.tryEmit(it)
                }
                showAlert(
                    title = "Purchase approved",
                    body = "Your parent approved this purchase.",
                    urgent = true,
                )
            }
            "PAYMENT_DENIED" -> showAlert(
                title = "Purchase denied",
                body = "Your parent denied this purchase.",
                urgent = true,
            )
            else -> when {
                type.contains("APPROVED") || type.contains("DENIED") -> showAlert(
                    title = messageTitle ?: "Request update",
                    body = messageBody ?: "Your parent responded to your extra-time request.",
                    urgent = type.startsWith("TIME_EXTENSION_"),
                )
                type.contains("REQUEST") -> showAlert(
                    title = messageTitle ?: "New family request",
                    body = messageBody ?: "Your child sent a request for you to review.",
                    urgent = type == "TIME_EXTENSION_REQUEST",
                )
                else -> showAlert(
                    title = messageTitle ?: "Family rules updated",
                    body = messageBody ?: "Your device is syncing the latest family settings.",
                )
            }
        }
    }

    private fun showNotification(
        title: String,
        body: String,
        urgent: Boolean = false,
        sosAlarm: Boolean = false,
        type: String = "FAMILY",
        childId: String? = null,
        alertId: String? = null,
        notificationTag: String? = null,
        severity: String? = null,
        riskCategory: String = "",
    ) {
        if (!sosAlarm && shouldSuppressDuplicateNotification(type, childId, title, body)) {
            Log.d("GuardianFCM", "Suppressed duplicate notification type=$type")
            return
        }
        createFamilyChannel()
        if (sosAlarm) {
            ensureSosAlarmChannel(this)
        } else if (urgent) {
            ensureSafetyAlertsChannel(this)
            _liveAlertBannerFlow.tryEmit(title to body)
            AlertRefreshSignal.notifyAlertReceived()
        }
        val channelId = when {
            sosAlarm -> SOS_ALARM_CHANNEL_ID
            urgent -> SAFETY_ALERTS_CHANNEL_ID
            else -> FAMILY_CHANNEL_ID
        }
        val notificationIdentity = if (alertId != null) {
            "$type:$alertId"
        } else {
            "$type:${childId.orEmpty()}:${normalizeNotificationText(title)}:${normalizeNotificationText(body)}"
        }
        val notificationHash = stableNotificationHash(notificationIdentity)
        val notificationId = when {
            sosAlarm -> System.currentTimeMillis().toInt()
            urgent -> notificationHash.take(8).toLong(16).toInt()
            else -> FAMILY_NOTIFICATION_ID
        }
        val resolvedNotificationTag = notificationTag ?: if (urgent && !sosAlarm) {
            "guardian-$type-${alertId ?: notificationHash.take(24)}"
        } else {
            null
        }
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            if (sosAlarm) {
                putExtra(MainActivity.EXTRA_OPEN_SOS_ALERT, true)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val highRiskSafetyAlert = urgent && (
            severity.equals("HIGH", ignoreCase = true) ||
                severity.equals("CRITICAL", ignoreCase = true) ||
                riskCategory.contains("harass", ignoreCase = true) ||
                riskCategory.contains("bully", ignoreCase = true)
            )
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notification_shield)
            .setColor(
                if (sosAlarm || highRiskSafetyAlert) 0xFFDC2626.toInt() else 0xFF0F766E.toInt(),
            )
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pendingIntent)
            .setAutoCancel(!sosAlarm)
            .setPriority(if (sosAlarm) NotificationCompat.PRIORITY_MAX else if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
        if (urgent) {
            builder.setColorized(false)
        }
        if (sosAlarm) {
            builder.setOngoing(true)
            builder.setFullScreenIntent(pendingIntent, true)
        }
        val notification = builder.build()
        try {
            NotificationManagerCompat.from(this).notify(
                resolvedNotificationTag,
                notificationId,
                notification,
            )
            Log.d("GuardianFCM", "Posted notification id=$notificationId channel=$channelId title=$title")
        } catch (_: SecurityException) {
            Log.w("GuardianFCM", "Notification blocked by OS permission on channel=$channelId")
        }
    }

    private fun createFamilyChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                FAMILY_CHANNEL_ID,
                "Family updates",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        private const val FAMILY_CHANNEL_ID = "guardian_family_updates"
        private const val EMERGENCY_CHANNEL_ID = "guardian_emergency_alerts"
        private const val SAFETY_ALERTS_CHANNEL_ID = "guardian_safety_alerts_v2"
        private const val SOS_ALARM_CHANNEL_ID = "guardian_sos_alarm_v2"
        private const val FAMILY_NOTIFICATION_ID = 5102
        private const val SOS_NOTIFICATION_ID_BASE = 0x53000000
        private const val NOTIFICATION_DEDUPE_WINDOW_MS = 20_000L
        private val ALERT_REFRESH_TYPES = setOf(
            "SOS_EMERGENCY",
            "TIME_EXTENSION_REQUEST",
            "PERMISSION_TAMPER",
            "GEOFENCE_ENTRY",
            "GEOFENCE_EXIT",
            "RESTRICTED_ZONE_ENTRY",
            "MOCK_GPS_DETECTED",
            "FLAGGED_NOTIFICATION",
            "FLAGGED_SEARCH",
            "PURCHASE_ATTEMPT",
            "PAYMENT_LIMIT_REACHED",
        )
        private val recentNotificationKeys = HashMap<String, Long>()
        private val _liveAlertBannerFlow = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)
        val liveAlertBannerFlow = _liveAlertBannerFlow.asSharedFlow()

        internal fun shouldSuppressDuplicateNotification(
            type: String,
            childId: String?,
            title: String,
            body: String,
            nowElapsedMillis: Long = SystemClock.elapsedRealtime(),
        ): Boolean {
            val key = listOf(
                type.trim().uppercase(Locale.ROOT),
                childId.orEmpty().trim(),
                normalizeNotificationText(title),
                normalizeNotificationText(body),
            ).joinToString("|")
            synchronized(recentNotificationKeys) {
                val previous = recentNotificationKeys[key]
                if (previous != null && nowElapsedMillis - previous < NOTIFICATION_DEDUPE_WINDOW_MS) {
                    return true
                }
                recentNotificationKeys[key] = nowElapsedMillis
                recentNotificationKeys.entries.removeAll { (_, timestamp) ->
                    nowElapsedMillis - timestamp >= NOTIFICATION_DEDUPE_WINDOW_MS
                }
            }
            return false
        }

        private fun normalizeNotificationText(text: String): String =
            text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

        private fun stableNotificationHash(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun showLocalSosNotification(context: Context, sosId: Int): Boolean {
            val appContext = context.applicationContext
            ensureSosAlarmChannel(appContext)
            SosAlarmPlayer.start(appContext)
            val notificationManager = NotificationManagerCompat.from(appContext)
            if (!notificationManager.areNotificationsEnabled()) return false
            val notificationId = SOS_NOTIFICATION_ID_BASE + sosId
            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_SOS_ALERT, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(appContext, SOS_ALARM_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_shield)
                .setColor(0xFFDC2626.toInt())
                .setContentTitle("Emergency SOS")
                .setContentText("An active emergency SOS needs your attention.")
                .setContentIntent(pendingIntent)
                .setFullScreenIntent(pendingIntent, true)
                .setAutoCancel(false)
                .setOngoing(true)
                .setOnlyAlertOnce(false)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
                .build()
            return try {
                notificationManager.notify(notificationId, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }

        fun cancelLocalSosNotification(context: Context, sosId: Int) {
            SosAlarmPlayer.stop()
            val notificationId = SOS_NOTIFICATION_ID_BASE + sosId
            try {
                NotificationManagerCompat.from(context.applicationContext)
                    .cancel(notificationId)
            } catch (_: SecurityException) {
                // Notification permission is optional; resolving the SOS must still succeed.
            }
        }

        private fun ensureSosAlarmChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val channel = NotificationChannel(
                    SOS_ALARM_CHANNEL_ID,
                    "SOS emergency alarm",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Loud alarm for active child Emergency SOS alerts."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 600, 200, 600, 200, 800)
                    try {
                        setBypassDnd(true)
                    } catch (_: SecurityException) {
                        // DND bypass requires user/system permission; alarm stream still plays.
                    }
                    setSound(
                        alarmUri,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(channel)
            }
        }

        private fun ensureSafetyAlertsChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    SAFETY_ALERTS_CHANNEL_ID,
                    "Safety alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "High-priority alerts for flagged content, searches, permissions, and payments."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 400, 200, 400)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(channel)
            }
        }

        private fun ensureEmergencyChannel(context: Context) {
            ensureSafetyAlertsChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    EMERGENCY_CHANNEL_ID,
                    "Emergency alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 400, 200, 400)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(channel)
            }
        }
    }
}
