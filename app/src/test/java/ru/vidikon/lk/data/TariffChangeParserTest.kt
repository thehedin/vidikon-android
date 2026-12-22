package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверка парсеров смены тарифного плана (step=1..3 кабинета). */
class TariffChangeParserTest {
    private val client = CabinetClient()

    @Test
    fun parsesTariffChangeAccounts() {
        val accounts = client.parseTariffChangeAccounts(TestFixtures.read("tariff_step1.html"))
        assertEquals(1, accounts.size)
        assertEquals("91001", accounts[0].vgid)
        assertEquals("demo-account-2", accounts[0].account)
        assertEquals("Интернет-100", accounts[0].currentTariff)
        assertEquals("500,00 руб.", accounts[0].fee)
    }

    @Test
    fun parsesTariffOptions() {
        val options = client.parseTariffOptions(TestFixtures.read("tariff_step2.html"))
        assertEquals(2, options.size)
        assertEquals("720", options[0].tarid)
        assertEquals("Интернет-400", options[0].name)
        assertTrue(options[0].description.contains("Интернет 400 Мбит"))
        assertEquals("670,00 руб.", options[0].fee)
        assertEquals("722", options[1].tarid)
        assertEquals("Интернет-700", options[1].name)
    }

    @Test
    fun parsesTariffChangeInfo() {
        val info = client.parseTariffChangeInfo(TestFixtures.read("tariff_step3.html"))
        assertEquals("91001", info!!.vgid)
        assertEquals("722", info.tarid)
        assertEquals("demo-account-2", info.account)
        assertEquals("Интернет-700", info.tariff)
        assertEquals("2027-01-01", info.defaultDate)
    }
}
