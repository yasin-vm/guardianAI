package com.guardianai.app.data

import java.util.ArrayDeque

enum class PhysicalWellbeingGuard(val cooldownMillis: Long) {
    CHARGING_OVERHEAT(20 * 60_000L),
    WALKING(10 * 60_000L),
    DARK_ROOM(20 * 60_000L),
    EYE_REST(20 * 60_000L),
    WATER(60 * 60_000L),
    BREATHING(30 * 60_000L),
}

data class PhysicalWellbeingNudge(
    val guard: PhysicalWellbeingGuard,
    val message: String,
)

interface PhysicalWellbeingPolicyStore {
    fun isEnabled(guard: PhysicalWellbeingGuard): Boolean
    fun setEnabled(guard: PhysicalWellbeingGuard, enabled: Boolean)
    fun lastTriggeredAt(guard: PhysicalWellbeingGuard): Long?
    fun setLastTriggeredAt(guard: PhysicalWellbeingGuard, timestampMillis: Long)
}

class PhysicalWellbeingPolicy(
    private val store: PhysicalWellbeingPolicyStore,
) {
    private val stepEvents = ArrayDeque<Long>()
    private var screenOnSince: Long? = null
    private var nextEyeReminderAt: Long? = null
    private var nextWaterReminderAt: Long? = null
    private var darkRoomSince: Long? = null
    private var breathingNudgedThisSession = false

    @Synchronized
    fun isEnabled(guard: PhysicalWellbeingGuard): Boolean = store.isEnabled(guard)

    @Synchronized
    fun setEnabled(guard: PhysicalWellbeingGuard, enabled: Boolean) {
        store.setEnabled(guard, enabled)
    }

    @Synchronized
    fun onScreenInteractive(interactive: Boolean, nowMillis: Long) {
        if (interactive && screenOnSince == null) {
            screenOnSince = nowMillis
            nextEyeReminderAt = nowMillis + EYE_REST_INTERVAL_MILLIS
            nextWaterReminderAt = nowMillis + WATER_INTERVAL_MILLIS
            breathingNudgedThisSession = false
        } else if (!interactive) {
            screenOnSince = null
            nextEyeReminderAt = null
            nextWaterReminderAt = null
            darkRoomSince = null
            stepEvents.clear()
            breathingNudgedThisSession = false
        }
    }

    @Synchronized
    fun onBatteryChanged(
        tempCelsius: Float,
        isCharging: Boolean,
        nowMillis: Long,
    ): PhysicalWellbeingNudge? {
        if (!isCharging ||
            !tempCelsius.isFinite() ||
            tempCelsius < OVERHEAT_TEMPERATURE_CELSIUS
        ) return null
        return trigger(
            PhysicalWellbeingGuard.CHARGING_OVERHEAT,
            "Your phone is warm while charging. Please let it cool for a bit.",
            nowMillis,
        )
    }

    @Synchronized
    fun onStepDetected(nowMillis: Long): PhysicalWellbeingNudge? {
        if (screenOnSince == null || !store.isEnabled(PhysicalWellbeingGuard.WALKING)) {
            stepEvents.clear()
            return null
        }
        while (stepEvents.isNotEmpty() && nowMillis - stepEvents.first > STEP_WINDOW_MILLIS) {
            stepEvents.removeFirst()
        }
        stepEvents.addLast(nowMillis)
        if (stepEvents.size < WALKING_STEP_THRESHOLD) return null
        stepEvents.clear()
        return trigger(
            PhysicalWellbeingGuard.WALKING,
            "Eyes up! Please pause your screen while walking.",
            nowMillis,
        )
    }

    @Synchronized
    fun onLightChanged(lux: Float, nowMillis: Long): PhysicalWellbeingNudge? {
        if (screenOnSince == null ||
            !store.isEnabled(PhysicalWellbeingGuard.DARK_ROOM) ||
            !lux.isFinite() ||
            lux >= DARK_ROOM_LUX_THRESHOLD
        ) {
            darkRoomSince = null
            return null
        }
        val darkSince = darkRoomSince ?: nowMillis.also { darkRoomSince = it }
        if (nowMillis - darkSince < DARK_ROOM_DURATION_MILLIS) return null
        return trigger(
            PhysicalWellbeingGuard.DARK_ROOM,
            "Room looks dark — turn on a light or lower brightness to protect your eyes.",
            nowMillis,
        )
    }

    @Synchronized
    fun evaluateScreenOnTimers(nowMillis: Long): List<PhysicalWellbeingNudge> {
        val startedAt = screenOnSince ?: return emptyList()
        val nudges = mutableListOf<PhysicalWellbeingNudge>()
        if (nextEyeReminderAt?.let { nowMillis >= it } == true) {
            trigger(
                PhysicalWellbeingGuard.EYE_REST,
                "20-20-20 eye break: look at something 20 feet away for 20 seconds.",
                nowMillis,
            )?.let(nudges::add)
            nextEyeReminderAt = nowMillis + EYE_REST_INTERVAL_MILLIS
        }
        if (nextWaterReminderAt?.let { nowMillis >= it } == true) {
            trigger(
                PhysicalWellbeingGuard.WATER,
                "Time for a water break — take a sip when you can.",
                nowMillis,
            )?.let(nudges::add)
            nextWaterReminderAt = nowMillis + WATER_INTERVAL_MILLIS
        }
        if (!breathingNudgedThisSession &&
            nowMillis - startedAt >= DOOMSCROLL_DURATION_MILLIS &&
            store.isEnabled(PhysicalWellbeingGuard.BREATHING)
        ) {
            trigger(
                PhysicalWellbeingGuard.BREATHING,
                "Pause for a calm 4-4-4 breath: inhale, hold, and exhale for 4 seconds each.",
                nowMillis,
            )?.let {
                nudges.add(it)
                breathingNudgedThisSession = true
            }
        }
        return nudges
    }

    private fun trigger(
        guard: PhysicalWellbeingGuard,
        message: String,
        nowMillis: Long,
    ): PhysicalWellbeingNudge? {
        if (!store.isEnabled(guard)) return null
        val lastTriggeredAt = store.lastTriggeredAt(guard)
        if (lastTriggeredAt != null &&
            (nowMillis <= lastTriggeredAt ||
                nowMillis - lastTriggeredAt < guard.cooldownMillis)
        ) {
            return null
        }
        store.setLastTriggeredAt(guard, nowMillis)
        return PhysicalWellbeingNudge(guard, message)
    }

    private companion object {
        const val OVERHEAT_TEMPERATURE_CELSIUS = 39.0f
        const val WALKING_STEP_THRESHOLD = 8
        const val STEP_WINDOW_MILLIS = 10_000L
        const val DARK_ROOM_LUX_THRESHOLD = 10f
        const val DARK_ROOM_DURATION_MILLIS = 20_000L
        const val EYE_REST_INTERVAL_MILLIS = 20 * 60_000L
        const val WATER_INTERVAL_MILLIS = 60 * 60_000L
        const val DOOMSCROLL_DURATION_MILLIS = 30 * 60_000L
    }
}
