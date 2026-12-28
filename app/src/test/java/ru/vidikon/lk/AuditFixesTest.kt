package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.ConnectClient
import ru.vidikon.lk.data.MarketClient
import ru.vidikon.lk.data.VkClient
import java.util.Calendar
import java.util.TimeZone

class AuditFixesTest {
    @Test
    fun addressDbParserKeepsNestedBraces() {
        val html = """
            <script>
            const AddressDB = {"Гагарина":["дом 73"],"Тест}улица":["дом 1"],"meta":["x"]}
            </script>
        """.trimIndent()
        val json = ConnectClient().extractAddressDbJson(html)
        assertNotNull(json)
        assertTrue(json!!.contains("Тест}улица"))
        val db = ConnectClient().parseAddressDb(html)
        assertNotNull(db)
        assertEquals(listOf("дом 1"), db!!.entries["Тест}улица"])
    }

    @Test
    fun marketHtmlBodyIsDetected() {
        val client = MarketClient()
        assertTrue(client.looksLikeHtml("<html><body>login</body></html>"))
        assertFalse(client.looksLikeHtml("""{"response":{"items":[]}}"""))
    }

    @Test
    fun vkCaptchaPageIsAChallenge() {
        val client = VkClient()
        assertTrue(client.vkPageLooksLikeChallenge("<html><body>captcha required</body></html>"))
        assertFalse(
            client.vkPageLooksLikeChallenge(
                """{"apiPrefetchCache":[]} captcha in wall config""",
            ),
        )
    }

    @Test
    fun cabinetMonthRangeUsesMoscowCalendar() {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow")).apply {
            set(2026, Calendar.JANUARY, 1, 0, 30, 0)
        }
        val range = cabinetMonthRange(calendar)
        assertEquals("2026-01-01", range.first)
        assertEquals("2026-01-01", range.second)
        assertEquals("2026-01", cabinetMonthKey(calendar))
        assertTrue(range.first.startsWith(cabinetMonthKey(calendar)))
    }

    @Test
    fun tariffManualDateHonoursMinimum() {
        val min = ymdToUtcMillis("2027-01-01")!!
        assertTrue(tariffDateAllowed("2027-01-01", min))
        assertTrue(tariffDateAllowed("2027-02-15", min))
        assertFalse(tariffDateAllowed("2026-12-31", min))
        assertFalse(tariffDateAllowed("not-a-date", min))
    }

    @Test
    fun tariffMinimumUsesMoscowNextMonth() {
        val moscow = Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow")).apply {
            set(2026, Calendar.DECEMBER, 31, 23, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val min = firstOfNextMonthUtcMillis(moscow)
        assertEquals(ymdToUtcMillis("2027-01-01"), min)
    }
}
