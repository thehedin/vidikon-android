package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.CabinetClient
import ru.vidikon.lk.data.ConnectClient
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.VkClient
import ru.vidikon.lk.data.parseAccountMeta
import ru.vidikon.lk.data.tariffChangeSucceeded
import java.util.Calendar
import java.util.TimeZone

class Wave3AuditTest {
    @Test
    fun unparsedRentDoesNotHideOtherServices() {
        val rents = listOf("500,00", "не число", "300,00").mapNotNull { raw ->
            parseMoney(raw)?.takeIf { it > 0 }
        }
        assertEquals(listOf(500.0, 300.0), rents)
    }

    @Test
    fun oneChargeDoesNotCoverTwoEqualRents() {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow")).apply {
            set(2026, Calendar.DECEMBER, 21, 12, 0, 0)
        }
        val payments = listOf(
            Payment(date = "01.12.2026", amount = "-500,00", status = "Списание", paymentId = "1"),
        )
        assertFalse(rentsWereCharged(payments, listOf(500.0, 500.0), calendar))
        assertTrue(rentsWereCharged(payments, listOf(500.0), calendar))
        val topUp = listOf(
            Payment(date = "01.12.2026", amount = "500,00", status = "Принят", paymentId = "2"),
        )
        assertFalse(rentsWereCharged(topUp, listOf(500.0), calendar))
    }

    @Test
    fun tariffSuccessNeedsPositiveMarker() {
        val client = CabinetClient()
        assertFalse(
            tariffChangeSucceeded(
                """<div class="page-message">Не удалось сменить тариф</div>""",
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=4",
            ),
        )
        assertTrue(
            tariffChangeSucceeded(
                """<div class="page-message">Смена тарифного плана запланирована</div>""",
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=4",
            ),
        )
        assertFalse(
            tariffChangeSucceeded(
                "<html><body>пустая страница</body></html>",
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=4",
            ),
        )
        // Парсер клиента остаётся доступен для остальных tariff-тестов.
        assertTrue(client.parseTariffChangeAccounts("").isEmpty())
    }

    @Test
    fun multipleAgreementsWithoutSelectionAreNotCachedAsFirst() {
        val html = """
            <a class="show-vgroups" id="show-vgroups-90001" url="/grid" crf="a"></a>
            <a class="show-vgroups" id="show-vgroups-90002" url="/grid" crf="b"></a>
        """.trimIndent()
        assertNull(parseAccountMeta(html).agrmid)
    }

    @Test
    fun selectedAgreementWinsOverFirstLink() {
        val html = """
            <select id="locationsList"><option value="90002" selected>Договор 2</option></select>
            <a class="show-vgroups" id="show-vgroups-90001" url="/grid" crf="a"></a>
            <a class="show-vgroups" id="show-vgroups-90002" url="/grid" crf="b"></a>
        """.trimIndent()
        assertEquals("90002", parseAccountMeta(html).agrmid)
    }

    @Test
    fun brokenStreetsBodyIsNotAValidList() {
        val client = ConnectClient()
        assertFalse(client.streetsBodyIsList("not json"))
        assertFalse(client.streetsBodyIsList("""{"error":{}}"""))
        assertTrue(client.streetsBodyIsList("[]"))
    }

    @Test
    fun vkPageWithoutWallCacheIsDetected() {
        val client = VkClient()
        assertFalse(client.vkWallCachePresent("<html><body>ok</body></html>"))
        assertFalse(client.vkWallCachePresent("""{"apiPrefetchCache":[{"method":"wall.get"}]}"""))
        assertTrue(client.vkWallCachePresent("""{"apiPrefetchCache":[{"method":"wall.get","response":{"items":[]}}]}"""))
    }

    @Test
    fun notificationSlotIsStableAndInRange() {
        val first = stableProfileSlot("profile-a")
        assertEquals(first, stableProfileSlot("profile-a"))
        assertTrue(first in 0 until 1_000_000)
    }

    @Test
    fun pendingTtlExpiresAfterDeadline() {
        assertFalse(pendingPaymentExpired(0L, 100L, 50L))
        assertFalse(pendingPaymentExpired(100L, 140L, 50L))
        assertTrue(pendingPaymentExpired(100L, 150L, 50L))
    }
}
