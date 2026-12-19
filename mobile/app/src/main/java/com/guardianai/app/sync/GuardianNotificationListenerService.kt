package com.guardianai.app.sync

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.NotificationConsentStore
import com.guardianai.app.data.NotificationPreview
import com.guardianai.app.data.NotificationScreenPolicy
import com.guardianai.app.data.NotificationScreenRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

class GuardianNotificationListenerService : NotificationListenerService() {
    companion object {
        private const val TAG = "GuardianNotification"

        fun ensureBound(context: Context) {
            if (NotificationManagerCompat.getEnabledListenerPackages(context)
                    .contains(context.packageName)
            ) {
                NotificationListenerService.requestRebind(
                    ComponentName(context, GuardianNotificationListenerService::class.java),
                )
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screenPolicy = NotificationScreenPolicy()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Consent is checked before touching notification extras or scheduling any network work.
        if (!NotificationConsentStore.isGranted(applicationContext)) return

        screenPolicy.dispatch(
            consentGranted = true,
            packageName = sbn.packageName,
            ongoing = sbn.isOngoing ||
                (sbn.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0,
            preview = {
                val extras = sbn.notification.extras
                extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() to
                    extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
            },
            nowMillis = System.currentTimeMillis(),
            submit = ::submitPreview,
        )
    }

    private fun submitPreview(preview: NotificationPreview) {
        serviceScope.launch {
            try {
                (application as GuardianApplication).container.api.screenNotification(
                    NotificationScreenRequest(
                        source_app = preview.sourceApp,
                        raw_text = preview.text,
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: HttpException) {
                Log.e(TAG, "Notification preview screening failed (HTTP ${error.code()}).")
            } catch (error: IOException) {
                Log.e(TAG, "Network failure while screening notification preview.", error)
            } catch (error: SerializationException) {
                Log.e(TAG, "Could not read the notification screening response.", error)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
