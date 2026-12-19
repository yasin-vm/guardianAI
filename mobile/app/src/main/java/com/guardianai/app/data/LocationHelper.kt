package com.guardianai.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

object LocationHelper {
    const val LOCATION_HISTORY_CONSENT = "location_history_live"
    private const val CONSENT_PREFS = "guardian_location_consent"
    private const val LIVE_LOCATION_KEY = "live_location"

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun isMockLocation(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider

    fun shouldUploadLocation(
        elapsedMillis: Long,
        distanceMeters: Float,
        intervalMillis: Long = 2 * 60 * 1000L,
        distanceThresholdMeters: Float = 50f,
    ): Boolean =
        elapsedMillis >= intervalMillis || distanceMeters >= distanceThresholdMeters

    suspend fun getBestRecentLocation(
        context: Context,
        maxAgeMillis: Long = 2 * 60 * 1000L,
    ): Location? = withContext(Dispatchers.IO) {
        if (!hasLocationPermission(context)) return@withContext null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(manager)) return@withContext null
        val providers = manager.getProviders(true).filter { provider ->
            provider == LocationManager.GPS_PROVIDER ||
                provider == LocationManager.NETWORK_PROVIDER ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    provider == LocationManager.FUSED_PROVIDER)
        }
        val now = System.currentTimeMillis()
        val recent = providers.mapNotNull(manager::getLastKnownLocation)
            .filter { now - it.time <= maxAgeMillis }
            .maxByOrNull { it.time }
        recent
    }

    fun isValidPin(pin: String): Boolean =
        pin.length in 4..6 && pin.all(Char::isDigit)

    fun cacheLiveLocationConsent(context: Context, granted: Boolean) {
        context.getSharedPreferences(CONSENT_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(LIVE_LOCATION_KEY, granted)
            .apply()
    }

    fun liveLocationConsentGranted(context: Context): Boolean =
        context.getSharedPreferences(CONSENT_PREFS, Context.MODE_PRIVATE)
            .getBoolean(LIVE_LOCATION_KEY, false)
}
