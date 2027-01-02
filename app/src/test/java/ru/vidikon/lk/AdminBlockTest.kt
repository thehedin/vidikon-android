package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.parseVgroups

class AdminBlockTest {
    @Test
    fun cabinetDisabledStatusIsAdminBlockNotBalanceBlock() {
        val accounts = parseVgroups(
            """
            {"body":[{
              "login":"user",
              "tarifdescr":"Интернет",
              "rent":"720,00 руб.",
              "state":{"state":"Отключена","blocked":10},
              "address":"адрес"
            }]}
            """.trimIndent(),
        )
        assertEquals(1, accounts.size)
        assertEquals("Отключена", accounts[0].status)
        assertTrue(isAdministrativeBlockedStatus(accounts[0].status))
        assertFalse(isBalanceBlockedStatus(accounts[0].status))
        assertTrue(accountsAdministrativeBlocked(accounts))
        assertFalse(accountsBalanceBlocked(accounts))
        assertFalse(availableInternetButtonVisible(accounts))
    }

    @Test
    fun disabledWordingVariantsAreAdminBlock() {
        assertTrue(isAdministrativeBlockedStatus("Отключено"))
        assertTrue(isAdministrativeBlockedStatus("отключено"))
        assertTrue(isAdministrativeBlockedStatus("Отключена"))
        assertTrue(isAdministrativeBlockedStatus("Административная блокировка"))
        assertFalse(isAdministrativeBlockedStatus("Заблокирована из-за баланса"))
        assertFalse(isAdministrativeBlockedStatus("Добровольная блокировка"))
        assertFalse(isAdministrativeBlockedStatus("Активна"))
        assertFalse(isAdministrativeBlockedStatus(null))
    }

    @Test
    fun balanceBlockStaysDistinctFromAdminDisable() {
        val balanceAccounts = listOf(
            ServiceAccount(status = "Заблокирована из-за баланса", rent = "720,00 руб."),
        )
        assertTrue(accountsBalanceBlocked(balanceAccounts))
        assertFalse(accountsAdministrativeBlocked(balanceAccounts))
        assertTrue(availableInternetButtonVisible(balanceAccounts))
        assertFalse(isAdministrativeBlockedStatus(balanceAccounts[0].status))
        assertEquals(
            "Блокировка по балансу, необходимо пополнить счет на 335 рублей для возобновления услуг",
            balanceBlockHomeText(335.0),
        )
    }

    @Test
    fun adminHomeCopyIsExactAndForecastHidden() {
        assertEquals(
            "Учётная запись заблокирована",
            ADMIN_BLOCK_HOME_LINE,
        )
        assertEquals("Для возобновления услуг", ADMIN_BLOCK_CALL_PREFIX)
        assertEquals("звоните", ADMIN_BLOCK_CALL_WORD)
        assertEquals("Для возобновления услуг звоните", ADMIN_BLOCK_CALL_LINE)
        assertEquals("+74912709709", ADMIN_BLOCK_PHONE)
        assertEquals("tel:+74912709709", adminBlockDialUri())
        assertEquals(0xFFD32F2F, ADMIN_BLOCK_BALANCE_RED)
        assertFalse(
            homeChargeForecastVisible(
                balanceBlocked = false,
                showForecast = true,
                adminBlocked = true,
            ),
        )
        assertTrue(
            homeChargeForecastVisible(
                balanceBlocked = false,
                showForecast = true,
                adminBlocked = false,
            ),
        )
        assertFalse(
            homeChargeForecastVisible(
                balanceBlocked = true,
                showForecast = true,
                adminBlocked = false,
            ),
        )
    }
}
