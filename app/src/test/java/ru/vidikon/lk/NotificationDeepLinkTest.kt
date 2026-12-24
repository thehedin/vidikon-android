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
    fun retriesTransientLoginFailuresButNotBadCredentials() {
        assertTrue(isDefinitiveLoginFailure("Неверный логин или пароль"))
        assertTrue(isDefinitiveLoginFailure("Кабинет запросил капчу — откройте сайт в браузере"))
        assertFalse(isDefinitiveLoginFailure("Не удалось получить CSRF-токен кабинета"))
        assertFalse(isDefinitiveLoginFailure("timeout"))
        assertFalse(isDefinitiveLoginFailure(null))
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

    @Test
    fun waitsWhileAutoLoginWipeOrDamagedProfiles() {
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
                autoLoggingIn = true,
            ),
        )
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
                wipePending = true,
            ),
        )
        assertFalse(
            shouldStartNotificationLogin(
                token = null,
                alreadyAttempted = false,
                pendingToken = null,
                loading = false,
                profileBusy = false,
                profilesLoaded = true,
                hasActiveProfile = true,
                profilesDamaged = true,
            ),
        )
    }

    @Test
    fun manualTerminalRefusalClearsDeepLinkWhenQuietLoginIsImpossible() {
        assertTrue(
            shouldClearNotificationOpenOnManualLoginRefusal(
                silent = false,
                quietAutoLoginPossible = false,
                terminalRefusal = true,
            ),
        )
        assertFalse(
            shouldClearNotificationOpenOnManualLoginRefusal(
                silent = true,
                quietAutoLoginPossible = false,
                terminalRefusal = true,
            ),
        )
        assertFalse(
            shouldClearNotificationOpenOnManualLoginRefusal(
                silent = false,
                quietAutoLoginPossible = true,
                terminalRefusal = true,
            ),
        )
        assertFalse(
            shouldClearNotificationOpenOnManualLoginRefusal(
                silent = false,
                quietAutoLoginPossible = false,
                terminalRefusal = false,
            ),
        )
    }
}
