package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class GuardianMessagingService : FirebaseMessagingService() {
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
        when {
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

    private fun showNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Family updates",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications are optional; policy refresh still runs.
        }
    }

    private companion object {
        const val CHANNEL_ID = "guardian_family_updates"
        const val NOTIFICATION_ID = 5102
    }
}
