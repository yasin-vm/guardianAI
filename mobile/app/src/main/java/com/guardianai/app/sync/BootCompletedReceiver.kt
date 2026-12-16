package com.guardianai.app.sync

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UserRole

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val appContext = context.applicationContext
        val application = appContext as? GuardianApplication ?: return
        val session = application.container.tokenStore.currentSession() ?: return
        if (session.role != UserRole.CHILD || !UsageAccess.isGranted(appContext)) return

        TelemetryWork.schedule(appContext)
        DeviceWatchdog.inspect(appContext)
        startUsageService(appContext)
    }

    private fun startUsageService(context: Context) {
        val serviceIntent = Intent(context, UsageCollectionService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (error: ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Android deferred usage service startup after device restart.", error)
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Usage service cannot start from this background state.", error)
            } catch (error: SecurityException) {
                Log.w(TAG, "Android denied usage service startup.", error)
            }
        } else {
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Usage service cannot start from this background state.", error)
            } catch (error: SecurityException) {
                Log.w(TAG, "Android denied usage service startup.", error)
            }
        }
    }

    private companion object {
        const val TAG = "GuardianBootReceiver"
    }
}
