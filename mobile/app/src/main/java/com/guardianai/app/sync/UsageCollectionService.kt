package com.guardianai.app.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.R
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class UsageCollectionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectionJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        val database = (application as GuardianApplication).container.database
        collectionJob = serviceScope.launch {
            while (isActive) {
                if (!UsageAccess.isGranted(this@UsageCollectionService)) {
                    stopSelf()
                    break
                }
                UsageCollector.collectToday(this@UsageCollectionService, database)
                delay(COLLECTION_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onDestroy() {
        collectionJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "On-device usage collection",
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Usage is saved on this device; sharing follows your consent.")
            .setOngoing(true)
            .build()

    private companion object {
        const val CHANNEL_ID = "guardian-usage-collection"
        const val NOTIFICATION_ID = 2701
        const val COLLECTION_INTERVAL_MS = 15 * 60 * 1000L
    }
}
