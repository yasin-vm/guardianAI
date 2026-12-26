package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.guardianai.app.ui.MainActivity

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
        if (type == "SYNC_POLICIES" || type.contains("APPROVED") ||
            type.contains("DENIED")
        ) {
            TelemetryWork.syncNow(applicationContext)
        }
        when (type) {
            "SOS_EMERGENCY" -> showNotification(
                title = message.notification?.title ?: "Emergency SOS",
                body = message.notification?.body ?: "A child has sent an emergency SOS.",
                urgent = true,
            )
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

    private fun showNotification(title: String, body: String, urgent: Boolean = false) {
        createFamilyChannel()
        if (urgent) ensureEmergencyChannel(this)
        val channelId = if (urgent) EMERGENCY_CHANNEL_ID else FAMILY_CHANNEL_ID
        val notificationId = if (urgent) System.currentTimeMillis().toInt() else FAMILY_NOTIFICATION_ID
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Notifications are optional; policy refresh still runs.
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
        private const val FAMILY_NOTIFICATION_ID = 5102
        private const val SOS_NOTIFICATION_ID_BASE = 0x53000000

        fun showLocalSosNotification(context: Context, sosId: Int): Boolean {
            val appContext = context.applicationContext
            ensureEmergencyChannel(appContext)
            val notificationManager = NotificationManagerCompat.from(appContext)
            if (!notificationManager.areNotificationsEnabled()) return false
            val notificationId = SOS_NOTIFICATION_ID_BASE + sosId
            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(appContext, EMERGENCY_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Emergency SOS")
                .setContentText("An active emergency SOS needs your attention.")
                .setContentIntent(pendingIntent)
                .setAutoCancel(false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .build()
            return try {
                notificationManager.notify(notificationId, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }

        fun cancelLocalSosNotification(context: Context, sosId: Int) {
            val notificationId = SOS_NOTIFICATION_ID_BASE + sosId
            try {
                NotificationManagerCompat.from(context.applicationContext)
                    .cancel(notificationId)
            } catch (_: SecurityException) {
                // Notification permission is optional; resolving the SOS must still succeed.
            }
        }

        private fun ensureEmergencyChannel(context: Context) {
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
