package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Токен смены пароля теряется, когда проверка нового пароля выполняется
 * через attemptLogin → login(): тот очищает сессию вместе с pendingChanges.
 * Восстанавливать токен нужно только когда пароль НЕ подтверждён и НЕ сменён
 * (`passwordChanged = false`): при passwordChanged = true прежняя сессия и
 * форма уже бесполезны, а при успехе токен очищается самим login().
 */
class PendingChangeRestoreTest {

    @Test
    fun failureWithoutPasswordChangeRestoresToken() {
        assertTrue(
            shouldRestorePendingChange(
                LoginResult.Failure(
                    message = "Не удалось подтвердить смену пароля: нет связи с кабинетом",
                    passwordChanged = false,
                ),
            ),
        )
    }

    @Test
    fun failureWithPasswordChangeDoesNotRestoreToken() {
        assertFalse(
            shouldRestorePendingChange(
                LoginResult.Failure(
                    message = "Пароль изменён, но кабинет требует сменить его ещё раз.",
                    passwordChanged = true,
                ),
            ),
        )
    }

    @Test
    fun successDoesNotRestoreToken() {
        assertFalse(
            shouldRestorePendingChange(
                LoginResult.Success(
                    token = "t",
                    balance = null,
                    accounts = emptyList(),
                ),
            ),
        )
    }

    @Test
    fun passwordChangeRequiredDoesNotRestoreToken() {
        assertFalse(
            shouldRestorePendingChange(
                LoginResult.PasswordChangeRequired(
                    pendingToken = "next",
                    form = null,
                ),
            ),
        )
    }

    @Test
    fun restoreUsesFreshCsrfAndDropsTokenWithoutForm() {
        val previous = PendingChange(
            login = "demo",
            action = "/api.php?r=password/settings",
            csrf = "old-session-csrf",
            r = "password/settings",
            submitName = "yt0",
            submitValue = "Сменить",
        )
        val refreshed = pendingChangeFromRefreshedForm(
            previous,
            PasswordChangeForm(
                action = "/api.php?r=password/settings",
                csrf = "fresh-csrf",
            ),
        )
        assertEquals("fresh-csrf", refreshed?.csrf)
        assertEquals(
            null,
            pendingChangeFromRefreshedForm(previous, refreshed = null),
        )
        assertEquals(
            null,
            pendingChangeFromRefreshedForm(
                previous,
                PasswordChangeForm(action = "/password", csrf = "  "),
            ),
        )
    }
}
