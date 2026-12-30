package com.guardianai.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ParentHomeScreenTest {
    @Test
    fun notificationPackageIdsUseFriendlyAppNames() {
        assertEquals("WhatsApp", friendlyNotificationAppName("com.whatsapp"))
        assertEquals("Instagram", friendlyNotificationAppName("com.instagram.android"))
        assertEquals("Chrome", friendlyNotificationAppName("com.google.android.chrome"))
        assertEquals("Custom app", friendlyNotificationAppName("Custom app"))
    }
}
