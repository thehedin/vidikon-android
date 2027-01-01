package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.parseVgroups

class BalanceBlockTest {
    @Test
    fun parsesCabinetBalanceBlockLineFromVgroups() {
        val accounts = parseVgroups(
            """
            {"body":[{
              "login":"user",
              "tarifdescr":"Интернет",
              "rent":"720,00 руб.",
              "state":{"state":"Заблокирована из-за баланса","blocked":4},
              "address":"адрес"
            }]}
            """.trimIndent(),
        )
        assertEquals(1, accounts.size)
        assertEquals("Заблокирована из-за баланса", accounts[0].status)
        assertTrue(isBalanceBlockedStatus(accounts[0].status))
        assertTrue(accountsBalanceBlocked(accounts))
        assertNull(parseBalanceBlockAmountFromLine(accounts[0].status))
    }

    @Test
    fun ignoresActiveAndVoluntaryBlockLines() {
        assertFalse(isBalanceBlockedStatus("Активна"))
        assertFalse(isBalanceBlockedStatus("Добровольная блокировка"))
        assertFalse(isBalanceBlockedStatus(null))
        assertFalse(
            accountsBalanceBlocked(
                listOf(ServiceAccount(status = "Активна", rent = "720,00 руб.")),
            ),
        )
    }

    @Test
    fun parsesMissingAmountWhenCabinetLineStatesIt() {
        assertEquals(
            335.0,
            parseBalanceBlockAmountFromLine(
                "Заблокирована из-за баланса, необходимо пополнить счет на 335 руб.",
            )!!,
            0.001,
        )
        assertEquals(
            12.5,
            parseBalanceBlockAmountFromLine(
                "Блокировка по балансу: пополните счет на 12,50 рубля",
            )!!,
            0.001,
        )
    }

    @Test
    fun resumeAmountIsShortfallNotTariffOrBalance() {
        val accounts = listOf(
            ServiceAccount(
                status = "Заблокирована из-за баланса",
                rent = "720,00 руб.",
            ),
        )
        val amount = balanceBlockResumeAmount("385,00 руб.", accounts)
        assertEquals(335.0, amount!!, 0.001)
        assertTrue(amount != 720.0)
        assertTrue(amount != 385.0)
    }

    @Test
    fun resumeAmountPrefersSumStatedOnCabinetLine() {
        val accounts = listOf(
            ServiceAccount(
                status = "Заблокирована из-за баланса, необходимо пополнить счет на 200 руб.",
                rent = "720,00 руб.",
            ),
        )
        assertEquals(200.0, balanceBlockResumeAmount("385,00 руб.", accounts)!!, 0.001)
    }

    @Test
    fun homeTextUsesExactBlockedWording() {
        assertEquals(
            "Блокировка по балансу, необходимо пополнить счет на 335 рублей для возобновления услуг",
            balanceBlockHomeText(335.0),
        )
        assertEquals(
            "Блокировка по балансу, необходимо пополнить счет на 12,50 рублей для возобновления услуг",
            balanceBlockHomeText(12.5),
        )
    }

    @Test
    fun blockedHomeHidesNextChargeForecast() {
        assertFalse(homeChargeForecastVisible(balanceBlocked = true, showForecast = true))
        assertTrue(homeChargeForecastVisible(balanceBlocked = false, showForecast = true))
        assertFalse(homeChargeForecastVisible(balanceBlocked = false, showForecast = false))
    }

    @Test
    fun unblockedHomeKeepsForecastPath() {
        val accounts = listOf(ServiceAccount(status = "Активна", rent = "720,00 руб."))
        assertFalse(accountsBalanceBlocked(accounts))
        assertNull(balanceBlockResumeAmount("385,00 руб.", accounts).takeIf {
            accountsBalanceBlocked(accounts)
        })
        assertTrue(homeChargeForecastVisible(balanceBlocked = false, showForecast = true))
    }
}
