package com.guardianai.app.sync

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.FcmTokenRequest
import com.guardianai.app.data.UserRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object FcmRegistration {
    fun registerIfConfigured(context: Context) {
        try {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    val application = context.applicationContext as? GuardianApplication ?: return@addOnSuccessListener
                    val session = application.container.tokenStore.currentSession() ?: return@addOnSuccessListener
                    val deviceId = when (session.role) {
                        UserRole.CHILD -> session.deviceId ?: return@addOnSuccessListener
                        UserRole.PARENT -> null
                        else -> return@addOnSuccessListener
                    }
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        runCatching {
                            application.container.api.registerFcmToken(
                                FcmTokenRequest(fcm_token = token, device_id = deviceId),
                            )
                            Log.d("GuardianFCM", "Token registered role=${session.role} suffix=${token.takeLast(6)}")
                        }.onFailure { error ->
                            Log.w("GuardianFCM", "Token registration failed: ${error.javaClass.simpleName}")
                        }
                    }
                }
        } catch (_: IllegalStateException) {
            // Firebase is optional until the app has a Firebase configuration.
        } catch (_: RuntimeException) {
            // A missing or invalid Firebase project must not affect core app startup.
        }
    }
}
