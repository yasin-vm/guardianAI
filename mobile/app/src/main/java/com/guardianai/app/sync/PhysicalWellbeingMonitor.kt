package com.guardianai.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.guardianai.app.R
import com.guardianai.app.data.PhysicalWellbeingGuard
import com.guardianai.app.data.PhysicalWellbeingNudge
import com.guardianai.app.data.PhysicalWellbeingPolicy
import com.guardianai.app.data.PhysicalWellbeingPolicyStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow

data class PhysicalWellbeingMonitorState(
    val batteryTempCelsius: Float? = null,
    val isCharging: Boolean? = null,
    val ambientLux: Float? = null,
    val stepSensorAvailable: Boolean = false,
    val lightSensorAvailable: Boolean = false,
    val screenInteractive: Boolean = false,
    val notificationsAllowed: Boolean = false,
    val enabledGuards: Set<PhysicalWellbeingGuard> = emptySet(),
    val testNudgeStatus: String? = null,
)

class PhysicalWellbeingMonitor(
    context: Context,
    childUserId: Int,
) : SensorEventListener {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        "$PREFERENCES_NAME-$childUserId",
        Context.MODE_PRIVATE,
    )
    private val policyStore = PreferencesPolicyStore(preferences)
    private val policy = PhysicalWellbeingPolicy(policyStore)
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val powerManager =
        appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val notificationManager = NotificationManagerCompat.from(appContext)
    private val _state = MutableStateFlow(
        PhysicalWellbeingMonitorState(
            enabledGuards = PhysicalWellbeingGuard.values()
                .filterTo(mutableSetOf(), policy::isEnabled),
            notificationsAllowed = canPostNotifications(),
        ),
    )
    val state: StateFlow<PhysicalWellbeingMonitorState> = _state.asStateFlow()
    private val _companionNudges = MutableSharedFlow<PhysicalWellbeingNudge>(
        extraBufferCapacity = 1,
    )
    val companionNudges = _companionNudges.asSharedFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var screenReceiverRegistered = false
    private var started = false
    private var stepSensor: Sensor? = null
    private var lightSensor: Sensor? = null

    private val timerTick = object : Runnable {
        override fun run() {
            if (!_state.value.screenInteractive) return
            policy.evaluateScreenOnTimers(System.currentTimeMillis()).forEach(::postNudge)
            handler.postDelayed(this, TIMER_POLL_MILLIS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> setScreenInteractive(false)
                Intent.ACTION_SCREEN_ON -> setScreenInteractive(true)
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        createNotificationChannel()
        stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        _state.value = _state.value.copy(
            stepSensorAvailable = stepSensor != null,
            lightSensorAvailable = lightSensor != null,
            notificationsAllowed = canPostNotifications(),
        )
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(
            appContext,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenReceiverRegistered = true
        appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.let(::updateBattery)
        setScreenInteractive(powerManager.isInteractive)
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(timerTick)
        unregisterSensors()
        if (screenReceiverRegistered) {
            appContext.unregisterReceiver(screenReceiver)
            screenReceiverRegistered = false
        }
        policy.onScreenInteractive(false, System.currentTimeMillis())
        _state.value = _state.value.copy(screenInteractive = false)
    }

    fun setEnabled(guard: PhysicalWellbeingGuard, enabled: Boolean) {
        policy.setEnabled(guard, enabled)
        _state.value = _state.value.copy(
            enabledGuards = _state.value.enabledGuards.toMutableSet().apply {
                if (enabled) add(guard) else remove(guard)
            },
        )
    }

    fun setReminderGroupEnabled(enabled: Boolean) {
        REMINDER_GUARDS.forEach { setEnabled(it, enabled) }
    }

    fun testNudge(
        guard: PhysicalWellbeingGuard = PhysicalWellbeingGuard.EYE_REST,
    ): Boolean {
        val posted = postNudge(
            PhysicalWellbeingNudge(
                guard,
                previewMessage(guard),
            ),
        )
        _state.value = _state.value.copy(
            testNudgeStatus = if (posted) {
                "Preview reminder sent."
            } else {
                "Allow notifications to show the preview reminder."
            },
        )
        return posted
    }

    private fun previewMessage(guard: PhysicalWellbeingGuard): String = when (guard) {
        PhysicalWellbeingGuard.WATER -> "Drink some water—you've been busy!"
        PhysicalWellbeingGuard.EYE_REST -> "Give your eyes a quick 20-second break!"
        PhysicalWellbeingGuard.DARK_ROOM -> "It's a bit dark—turn on a light!"
        PhysicalWellbeingGuard.WALKING -> "Heads up while walking!"
        PhysicalWellbeingGuard.CHARGING_OVERHEAT ->
            "Your phone is getting warm—take a short pause!"
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                policy.onStepDetected(now)?.let(::postNudge)
            }
            Sensor.TYPE_LIGHT -> {
                val lux = event.values.firstOrNull() ?: return
                _state.value = _state.value.copy(ambientLux = lux)
                policy.onLightChanged(lux, now)?.let(::postNudge)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun updateBattery(intent: Intent) {
        val rawTemperature = intent.getIntExtra(
            android.os.BatteryManager.EXTRA_TEMPERATURE,
            Int.MIN_VALUE,
        )
        val temperature = rawTemperature.takeIf { it != Int.MIN_VALUE }?.div(10f)
        val charging = intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        _state.value = _state.value.copy(
            batteryTempCelsius = temperature,
            isCharging = charging,
            notificationsAllowed = canPostNotifications(),
        )
        temperature?.let {
            policy.onBatteryChanged(it, charging, System.currentTimeMillis())?.let(::postNudge)
        }
    }

    private fun setScreenInteractive(interactive: Boolean) {
        if (_state.value.screenInteractive == interactive) return
        policy.onScreenInteractive(interactive, System.currentTimeMillis())
        _state.value = _state.value.copy(
            screenInteractive = interactive,
            ambientLux = if (interactive) _state.value.ambientLux else null,
        )
        handler.removeCallbacks(timerTick)
        if (interactive) {
            registerSensors()
            handler.postDelayed(timerTick, TIMER_POLL_MILLIS)
        } else {
            unregisterSensors()
        }
    }

    private fun registerSensors() {
        stepSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        lightSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    private fun unregisterSensors() {
        sensorManager.unregisterListener(this)
    }

    private fun postNudge(nudge: PhysicalWellbeingNudge): Boolean {
        _companionNudges.tryEmit(nudge)
        if (!canPostNotifications()) return false
        return try {
            notificationManager.notify(
                NOTIFICATION_ID_BASE + nudge.guard.ordinal,
                NotificationCompat.Builder(appContext, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification_shield)
                    .setColor(0xFF0F766E.toInt())
                    .setContentTitle("A gentle wellbeing reminder")
                    .setContentText(nudge.message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(nudge.message))
                    .setAutoCancel(true)
                    .setSilent(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .build(),
            )
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun canPostNotifications(): Boolean =
        notificationManager.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED)

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Wellbeing nudges",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Gentle, on-device physical wellbeing reminders."
            setSound(null, null)
            enableVibration(false)
        }
        appContext.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    private class PreferencesPolicyStore(
        private val preferences: android.content.SharedPreferences,
    ) : PhysicalWellbeingPolicyStore {
        override fun isEnabled(guard: PhysicalWellbeingGuard): Boolean =
            synchronized(preferences) {
                try {
                    preferences.getBoolean(enabledKey(guard), true)
                } catch (_: ClassCastException) {
                    true
                }
            }

        override fun setEnabled(guard: PhysicalWellbeingGuard, enabled: Boolean) {
            synchronized(preferences) {
                preferences.edit().putBoolean(enabledKey(guard), enabled).apply()
            }
        }

        override fun lastTriggeredAt(guard: PhysicalWellbeingGuard): Long? =
            synchronized(preferences) {
                try {
                    if (preferences.contains(timestampKey(guard))) {
                        preferences.getLong(timestampKey(guard), 0L)
                    } else {
                        null
                    }
                } catch (_: ClassCastException) {
                    null
                }
            }

        override fun setLastTriggeredAt(guard: PhysicalWellbeingGuard, timestampMillis: Long) {
            synchronized(preferences) {
                preferences.edit().putLong(timestampKey(guard), timestampMillis).apply()
            }
        }

        private fun enabledKey(guard: PhysicalWellbeingGuard) = "enabled_${guard.name}"
        private fun timestampKey(guard: PhysicalWellbeingGuard) = "triggered_${guard.name}"
    }

    private companion object {
        const val CHANNEL_ID = "guardian_wellbeing_nudges"
        const val PREFERENCES_NAME = "guardian_physical_wellbeing"
        const val NOTIFICATION_ID_BASE = 72_000
        const val TIMER_POLL_MILLIS = 1_000L
        val REMINDER_GUARDS = listOf(
            PhysicalWellbeingGuard.EYE_REST,
            PhysicalWellbeingGuard.WATER,
        )
    }
}
