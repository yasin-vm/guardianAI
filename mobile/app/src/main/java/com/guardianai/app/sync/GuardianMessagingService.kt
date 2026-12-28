package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.AlertRefreshSignal
import com.guardianai.app.data.PolicyRefreshSignal
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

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
        Log.d("GuardianFCM", "onMessageReceived type=$type hasNotification=${message.notification != null}")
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
                    title = message.notification?.title ?: "Emergency SOS",
                    body = message.notification?.body ?: "A child has sent an emergency SOS.",
                    urgent = true,
                    sosAlarm = true,
                )
            }
            "GEOFENCE_ENTRY" -> showNotification(
                title = message.notification?.title ?: "Safe zone entered",
                body = message.notification?.body ?: "A child entered a safe zone.",
                urgent = true,
            )
            "GEOFENCE_EXIT" -> showNotification(
                title = message.notification?.title ?: "Safe zone exited",
                body = message.notification?.body ?: "A child left a safe zone.",
                urgent = true,
            )
            "RESTRICTED_ZONE_ENTRY" -> showNotification(
                title = message.notification?.title ?: "Restricted zone entered",
                body = message.notification?.body ?: "A child entered a restricted zone.",
                urgent = true,
            )
            "MOCK_GPS_DETECTED" -> showNotification(
                title = message.notification?.title ?: "Fake GPS detected",
                body = message.notification?.body ?: "A device reported a mock location.",
                urgent = true,
            )
            "FLAGGED_NOTIFICATION" -> showNotification(
                title = message.notification?.title ?: "Safety alert",
                body = message.notification?.body ?: "A notification was flagged for review.",
                urgent = true,
            )
            "FLAGGED_SEARCH" -> showNotification(
                title = message.notification?.title ?: "Search Safety Alert",
                body = message.notification?.body ?: "A risky search was detected.",
                urgent = true,
            )
            "PERMISSION_TAMPER" -> showNotification(
                title = message.notification?.title ?: "Safety Permission Off",
                body = message.notification?.body ?: "A required safety permission was turned off.",
                urgent = true,
            )
            "PURCHASE_ATTEMPT" -> showNotification(
                title = message.notification?.title ?: "Purchase Attempt",
                body = message.notification?.body ?: "A purchase screen was opened on the child device.",
                urgent = true,
            )
            "PAYMENT_LIMIT_REACHED" -> showNotification(
                title = message.notification?.title ?: "Allowance Limit Reached",
                body = message.notification?.body ?: "The child reached their agreed spending limit.",
                urgent = true,
            )
            else -> when {
                type.contains("APPROVED") || type.contains("DENIED") -> showNotification(
                    title = "Request update",
                    body = "Your parent responded to your extra-time request.",
                )
                type.contains("REQUEST") -> showNotification(
                    title = "New family request",
                    body = "Your child sent a request for you to review.",
                )
                else -> showNotification(
                    title = "Family rules updated",
                    body = "Your device is syncing the latest family settings.",
                )
            }
        }
    }

    private fun showNotification(
        title: String,
        body: String,
        urgent: Boolean = false,
        sosAlarm: Boolean = false,
    ) {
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
        val notificationId = if (urgent) System.currentTimeMillis().toInt() else FAMILY_NOTIFICATION_ID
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
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(if (sosAlarm) android.R.drawable.ic_dialog_alert else android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pendingIntent)
            .setAutoCancel(!sosAlarm)
            .setPriority(if (sosAlarm) NotificationCompat.PRIORITY_MAX else if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
        if (urgent) {
            builder.setColor(0xFFDC2626.toInt())
            builder.setColorized(false)
        }
        if (sosAlarm) {
            builder.setOngoing(true)
            builder.setFullScreenIntent(pendingIntent, true)
        }
        val notification = builder.build()
        try {
            NotificationManagerCompat.from(this).notify(notificationId, notification)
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
        private val _liveAlertBannerFlow = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)
        val liveAlertBannerFlow = _liveAlertBannerFlow.asSharedFlow()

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
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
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
