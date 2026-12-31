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
    fun incompleteDashboardWithoutBalanceIsRejected() {
        val client = cabinetClientSource()
        val load = functionBody(client, "private suspend fun loadDashboard()")
        assertTrue(load.contains("if (dashboard.balance.balance == null)"))
        assertTrue(load.contains("Кабинет вернул неожиданную страницу"))
        assertFalse(load.contains("balance == null && dashboard.accounts"))
    }

    @Test
    fun notificationProfileSwitchRetriesAfterSessionBusy() {
        val activity = mainActivitySource()
        val effect = activity.substring(
            activity.indexOf("var profileSwitchAccepted"),
            activity.indexOf("val lockVisible"),
        )
        assertTrue(effect.contains("state.loading"))
        assertTrue(effect.contains("state.passwordChangeBusy"))
        assertTrue(effect.contains("state.voluntaryBusy"))
        assertTrue(effect.contains("state.tariffListBusy"))
        assertTrue(effect.contains("state.tariffChangeBusy"))
        assertTrue(effect.contains("switchProfile(id, silent = true)"))
    }

    @Test
    fun startupBatteryPromptSurvivesActivityRecreation() {
        val activity = mainActivitySource()
        assertTrue(activity.contains("var batteryLaunchInFlight"))
        assertTrue(activity.contains("var startupBatteryPromptPending by rememberSaveable"))
        assertTrue(activity.contains("var startupBatteryPromptLeft by rememberSaveable"))
        assertTrue(activity.contains("ActivityResultContracts.StartActivityForResult()"))
        assertTrue(activity.contains("StartupPermissionGate.batteryLaunchInFlight"))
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

    private fun mainActivitySource(): String = source("MainActivity.kt")

    private fun cabinetClientSource(): String = source("data/CabinetClient.kt")

    private fun source(name: String): String {
        val candidates = listOf(
            java.io.File("src/main/java/ru/vidikon/lk/$name"),
            java.io.File("app/src/main/java/ru/vidikon/lk/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Не найден $name, cwd=${java.io.File(".").canonicalPath}")
        return file.readText()
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        check(start >= 0) { "Нет $signature" }
        val nextFun = listOf(
            source.indexOf("\n    private suspend fun ", start + signature.length),
            source.indexOf("\n    suspend fun ", start + signature.length),
            source.indexOf("\n    private fun ", start + signature.length),
            source.indexOf("\n    fun ", start + signature.length),
        ).filter { it >= 0 }.minOrNull() ?: source.length
        return source.substring(start, nextFun)
    }
}
