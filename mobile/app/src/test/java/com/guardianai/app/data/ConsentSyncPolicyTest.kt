package com.guardianai.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentSyncPolicyTest {
    @Test
    fun usageUploadsRequireExplicitGrant() {
        assertFalse(hasGrantedConsent(emptyList(), ConsentType.USAGE_SUMMARY))
        assertFalse(
            hasGrantedConsent(
                listOf(
                    ConsentPermissionDto(
                        ConsentType.USAGE_SUMMARY,
                        ConsentStatus.REVOKED,
                        "2026-01-01T00:00:00Z",
                    ),
                ),
                ConsentType.USAGE_SUMMARY,
            ),
        )
        assertTrue(
            hasGrantedConsent(
                listOf(
                    ConsentPermissionDto(
                        ConsentType.USAGE_SUMMARY,
                        ConsentStatus.GRANTED,
                        "2026-01-01T00:00:00Z",
                    ),
                ),
                ConsentType.USAGE_SUMMARY,
            ),
        )
    }
}
