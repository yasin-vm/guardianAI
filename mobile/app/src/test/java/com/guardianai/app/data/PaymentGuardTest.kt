package com.guardianai.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentGuardTest {

    @Test
    fun nonPaymentAppNeverTriggers() {
        val rule = CachedPaymentRule(mode = "BLOCKED", blockGamePacks = true, limitReached = true)
        assertFalse(
            PaymentGuard.isCheckoutTrigger(
                packageName = "com.example.calculator",
                texts = listOf("Buy", "1-tap buy", "Robux"),
                rule = rule,
            ),
        )
    }

    @Test
    fun upiAppsRespectAllThreeModes() {
        val phonePe = "com.phonepe.app"

        assertTrue(
            PaymentGuard.isCheckoutTrigger(
                phonePe,
                emptyList(),
                CachedPaymentRule(mode = "BLOCKED"),
            ),
        )
        assertTrue(
            PaymentGuard.isCheckoutTrigger(
                phonePe,
                emptyList(),
                CachedPaymentRule(mode = "APPROVAL_REQUIRED"),
            ),
        )
        assertFalse(
            PaymentGuard.isCheckoutTrigger(
                phonePe,
                emptyList(),
                CachedPaymentRule(mode = "ALLOWANCE_LIMITED", limitReached = false),
            ),
        )
        assertTrue(
            PaymentGuard.isCheckoutTrigger(
                phonePe,
                emptyList(),
                CachedPaymentRule(mode = "ALLOWANCE_LIMITED", limitReached = true),
            ),
        )
    }

    @Test
    fun playStoreAllowsNormalBrowsingAndBlocksCheckoutCues() {
        val rule = CachedPaymentRule(mode = "ALLOWANCE_LIMITED", blockGamePacks = true)

        assertFalse(
            PaymentGuard.isCheckoutTrigger(
                PaymentGuard.PLAY_STORE_PACKAGE,
                listOf("Install", "Free", "Productivity", "Search apps"),
                rule,
            ),
        )
        assertTrue(
            PaymentGuard.isCheckoutTrigger(
                PaymentGuard.PLAY_STORE_PACKAGE,
                listOf("800 Robux", "1-tap buy"),
                rule,
            ),
        )
        assertTrue(
            PaymentGuard.isCheckoutTrigger(
                PaymentGuard.PLAY_STORE_PACKAGE,
                listOf("Subscribe monthly"),
                rule,
            ),
        )
    }

    @Test
    fun playStoreDoesNotTriggerWhenBlockGamePacksDisabled() {
        val rule = CachedPaymentRule(mode = "BLOCKED", blockGamePacks = false)
        assertFalse(
            PaymentGuard.isCheckoutTrigger(
                PaymentGuard.PLAY_STORE_PACKAGE,
                listOf("Buy 600 Diamonds"),
                rule,
            ),
        )
    }
}
