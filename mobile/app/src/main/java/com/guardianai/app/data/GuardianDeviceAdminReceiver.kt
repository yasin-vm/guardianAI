package com.guardianai.app.data

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.guardianai.app.GuardianApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Minimal Device Admin receiver for uninstall protection only.
 * Declares zero wipe/lock policies; notifies parent if removal is requested.
 */
class GuardianDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val app = context.applicationContext as? GuardianApplication
        if (app != null) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching {
                    app.container.api.reportTamperAlert(
                        TamperAlertRequest(missing_permissions = listOf("Uninstall Protection")),
                    )
                }
            }
        }
        return "Turning off Device Admin allows uninstalling GuardianAI and notifies your parent."
    }
}
