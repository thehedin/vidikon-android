package ru.vidikon.lk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeepLinkTest {
    @Test
    fun startsSilentLoginWhenNotificationOpensWithoutSession() {
        assertTrue(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
            ),
        )
    }

    @Test
    fun doesNotRetryFailedSilentLoginForever() {
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = true,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
            ),
        )
    }

    @Test
    fun waitsForExistingSessionAndOperations() {
        assertFalse(
            shouldStartNotificationLogin(
                token = "token",
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
            ),
        )
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = "pending",
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
            ),
        )
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = true,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
            ),
        )
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = false,
                hasActiveProfile = true,
            ),
        )
    }
}
