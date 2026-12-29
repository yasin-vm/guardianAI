package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicalWellbeingPolicyTest {
    @Test
    fun chargingOverheatThresholdAndCooldown() {
        val policy = PhysicalWellbeingPolicy(TestStore())
        assertNull(policy.onBatteryChanged(38.9f, true, 1_000L))
        assertNull(policy.onBatteryChanged(39.0f, false, 1_000L))

        val first = policy.onBatteryChanged(39.0f, true, 1_000L)
        assertEquals(PhysicalWellbeingGuard.CHARGING_OVERHEAT, first?.guard)
        assertNull(policy.onBatteryChanged(40.0f, true, 1_000L + 20 * 60_000L - 1))
        assertEquals(
            PhysicalWellbeingGuard.CHARGING_OVERHEAT,
            policy.onBatteryChanged(39.0f, true, 1_000L + 20 * 60_000L)?.guard,
        )
    }

    @Test
    fun walkingBurstTriggersButScatteredStepsDoNot() {
        val burstPolicy = PhysicalWellbeingPolicy(TestStore())
        burstPolicy.onScreenInteractive(true, 0L)
        val burst = (0 until 8).mapNotNull { burstPolicy.onStepDetected(it * 1_000L) }
        assertEquals(1, burst.size)
        assertEquals(PhysicalWellbeingGuard.WALKING, burst.single().guard)
        assertEquals(
            "Eyes up! Please pause your screen while walking.",
            burst.single().message,
        )

        val scatteredPolicy = PhysicalWellbeingPolicy(TestStore())
        scatteredPolicy.onScreenInteractive(true, 0L)
        val scattered = (0 until 8).mapNotNull {
            scatteredPolicy.onStepDetected(it * 2_000L)
        }
        assertTrue(scattered.isEmpty())
    }

    @Test
    fun darkRoomRequiresTwentyContinuousSecondsBelowTenLux() {
        val policy = PhysicalWellbeingPolicy(TestStore())
        policy.onScreenInteractive(true, 0L)
        assertNull(policy.onLightChanged(9.9f, 0L))
        assertNull(policy.onLightChanged(9.9f, 19_999L))
        assertEquals(
            PhysicalWellbeingGuard.DARK_ROOM,
            policy.onLightChanged(9.9f, 20_000L)?.guard,
        )

        val interruptedPolicy = PhysicalWellbeingPolicy(TestStore())
        interruptedPolicy.onScreenInteractive(true, 0L)
        interruptedPolicy.onLightChanged(9.0f, 0L)
        interruptedPolicy.onLightChanged(10.0f, 10_000L)
        interruptedPolicy.onLightChanged(9.0f, 15_000L)
        assertNull(interruptedPolicy.onLightChanged(9.0f, 34_999L))
        assertEquals(
            PhysicalWellbeingGuard.DARK_ROOM,
            interruptedPolicy.onLightChanged(9.0f, 35_000L)?.guard,
        )
    }

    @Test
    fun screenOnTimersTriggerEyeWaterAndBreathingReminders() {
        val policy = PhysicalWellbeingPolicy(TestStore())
        policy.onScreenInteractive(true, 0L)
        assertTrue(policy.evaluateScreenOnTimers(20 * 60_000L - 1).isEmpty())
        assertEquals(
            listOf(PhysicalWellbeingGuard.EYE_REST),
            policy.evaluateScreenOnTimers(20 * 60_000L).map { it.guard },
        )
        assertEquals(
            listOf(PhysicalWellbeingGuard.BREATHING),
            policy.evaluateScreenOnTimers(30 * 60_000L).map { it.guard },
        )
        assertEquals(
            listOf(PhysicalWellbeingGuard.EYE_REST),
            policy.evaluateScreenOnTimers(40 * 60_000L).map { it.guard },
        )
        assertEquals(
            listOf(PhysicalWellbeingGuard.EYE_REST, PhysicalWellbeingGuard.WATER),
            policy.evaluateScreenOnTimers(60 * 60_000L).map { it.guard },
        )

        policy.onScreenInteractive(false, 60 * 60_000L)
        assertTrue(policy.evaluateScreenOnTimers(120 * 60_000L).isEmpty())
    }

    @Test
    fun disabledGuardsSuppressTheirNudges() {
        val store = TestStore()
        PhysicalWellbeingGuard.values().forEach { store.setEnabled(it, false) }
        val policy = PhysicalWellbeingPolicy(store)
        policy.onScreenInteractive(true, 0L)
        assertNull(policy.onBatteryChanged(39.0f, true, 1_000L))
        repeat(8) { assertNull(policy.onStepDetected(2_000L + it)) }
        assertNull(policy.onLightChanged(1.0f, 0L))
        assertNull(policy.onLightChanged(1.0f, 20_000L))
        assertTrue(policy.evaluateScreenOnTimers(60 * 60_000L).isEmpty())
    }

    private class TestStore : PhysicalWellbeingPolicyStore {
        private val enabled = mutableMapOf<PhysicalWellbeingGuard, Boolean>()
        private val timestamps = mutableMapOf<PhysicalWellbeingGuard, Long>()

        override fun isEnabled(guard: PhysicalWellbeingGuard): Boolean =
            enabled[guard] ?: true

        override fun setEnabled(guard: PhysicalWellbeingGuard, enabled: Boolean) {
            this.enabled[guard] = enabled
        }

        override fun lastTriggeredAt(guard: PhysicalWellbeingGuard): Long? =
            timestamps[guard]

        override fun setLastTriggeredAt(guard: PhysicalWellbeingGuard, timestampMillis: Long) {
            timestamps[guard] = timestampMillis
        }
    }
}
