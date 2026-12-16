package com.guardianai.app.sync

import com.guardianai.app.data.UserRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSyncPolicyTest {
    @Test
    fun revokedSharingConsentKeepsLocalCollectionAndDisablesUpload() {
        assertTrue(UsageSyncPolicy.shouldCollectLocally(UserRole.CHILD))
        assertFalse(UsageSyncPolicy.shouldCollectLocally(UserRole.PARENT))
        assertFalse(
            UsageSyncPolicy.shouldUploadToServer(
                role = UserRole.CHILD,
                deviceId = 12,
                sharingConsentGranted = false,
            ),
        )
        assertTrue(
            UsageSyncPolicy.shouldUploadToServer(
                role = UserRole.CHILD,
                deviceId = 12,
                sharingConsentGranted = true,
            ),
        )
    }
}
