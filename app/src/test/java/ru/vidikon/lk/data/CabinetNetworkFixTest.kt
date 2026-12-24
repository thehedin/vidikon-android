package ru.vidikon.lk.data

import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Точечные проверки сети и разбора: cookie входа, 401/403 смены пароля, успех тарифа. */
class CabinetNetworkFixTest {

    @Test
    fun freshLoginResetDoesNotMixStaleCookies() {
        val client = CabinetClient()
        val url = "https://cabinet.vidikon.tv/".toHttpUrl()
        val oldCookie = Cookie.Builder()
            .name("sid")
            .value("old-session")
            .domain("cabinet.vidikon.tv")
            .path("/")
            .build()
        val started = client.sessionEpochForTest()
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(url, listOf(oldCookie))
        client.unbindRequestEpochForTest()
        assertEquals(1, client.cookieCountForTest())

        val fresh = client.resetCookiesForFreshLoginForTest()
        assertEquals(started + 1, fresh)
        assertEquals(0, client.cookieCountForTest())

        // Ответ запроса, начатого до сброса, не должен вернуть cookie прежней сессии.
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(url, listOf(oldCookie))
        assertTrue(client.cookieJarForTest().loadForRequest(url).isEmpty())
        client.unbindRequestEpochForTest()
        assertEquals(0, client.cookieCountForTest())

        val newCookie = Cookie.Builder()
            .name("sid")
            .value("new-session")
            .domain("cabinet.vidikon.tv")
            .path("/")
            .build()
        client.bindRequestEpochForTest(fresh)
        client.cookieJarForTest().saveFromResponse(url, listOf(newCookie))
        client.unbindRequestEpochForTest()
        assertEquals(1, client.cookieCountForTest())
        assertEquals("new-session", client.cookieJarForTest().loadForRequest(url).single().value)
    }

    @Test
    fun cookiesStayScopedByDomainAndSkipPaymentGateway() {
        val client = CabinetClient()
        val cabinet = "https://cabinet.vidikon.tv/".toHttpUrl()
        val gateway = "https://pay.example/checkout".toHttpUrl()
        val cabinetCookie = Cookie.Builder()
            .name("sid")
            .value("cabinet-session")
            .domain("cabinet.vidikon.tv")
            .path("/")
            .build()
        val gatewayCookie = Cookie.Builder()
            .name("pay")
            .value("gateway-session")
            .domain("pay.example")
            .path("/")
            .build()
        val started = client.sessionEpochForTest()
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(cabinet, listOf(cabinetCookie))
        client.cookieJarForTest().saveFromResponse(gateway, listOf(gatewayCookie))
        client.unbindRequestEpochForTest()

        assertEquals(1, client.cookieCountForTest())
        assertEquals("cabinet-session", client.cookieJarForTest().loadForRequest(cabinet).single().value)
        assertTrue(client.cookieJarForTest().loadForRequest(gateway).isEmpty())
    }

    @Test
    fun passwordChangeUnauthorizedIsNotMappedToWrongCredentials() {
        val client = CabinetClient()
        val html = TestFixtures.read("section_password.html")
        val url = "https://cabinet.vidikon.tv/api.php?r=password/index"

        for (code in listOf(401, 403)) {
            val error = client.httpErrorForTest(code, html, url)
            assertTrue(error is PasswordChangeRequiredException)
            val requiredError = error as PasswordChangeRequiredException
            assertEquals(html, requiredError.unauthorizedHtml)
            assertEquals(url, requiredError.unauthorizedUrl)

            val result = runBlocking {
                client.passwordChangeRequiredFromLoginForTest(
                    requiredError,
                    login = "demo-login",
                    csrf = "fallback-csrf",
                )
            }
            assertTrue(result is LoginResult.PasswordChangeRequired)
            val required = result as LoginResult.PasswordChangeRequired
            assertEquals("/api.php?r=password/settings", required.form?.action)
            assertTrue(required.pendingToken.isNotBlank())
        }
        assertEquals(2, client.pendingCountForTest())
    }

    @Test
    fun loginPageUnauthorizedStaysWrongCredentials() {
        val client = CabinetClient()
        val html = """<form><input name="LoginForm[login]" /><input name="LoginForm[password]" /></form>"""
        val url = "https://cabinet.vidikon.tv/api.php?r=site/login"
        val error = client.httpErrorForTest(401, html, url)
        assertTrue(error is SessionExpiredException)
        assertFalse(error is PasswordChangeRequiredException)
        assertEquals(0, client.pendingCountForTest())
    }

    @Test
    fun loginSuccessClearsPendingPasswordTokens() {
        val client = CabinetClient()
        client.rememberPendingForTest(
            "token",
            PendingChange("login", "/password", "old-csrf", "r", "yt0", "save"),
        )
        assertEquals(1, client.pendingCountForTest())
        client.clearPendingOnSuccessForTest()
        assertEquals(0, client.pendingCountForTest())
        assertNull(client.pendingCsrfForTest("token"))
    }

    @Test
    fun tariffChangeNeedsPositiveMarker() {
        val step1 = TestFixtures.read("tariff_step1.html")
        val step1Url = "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=1"
        // Возврат к списку учёток без сообщения об успехе больше не считается «запланировано».
        assertFalse(tariffChangeSucceeded(step1, step1Url))
        assertFalse(
            tariffChangeSucceeded(
                """<div class="page-message">Тариф не изменён</div>""",
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=4",
            ),
        )
        assertEquals(
            "Тариф не изменён",
            tariffChangeFailureText("""<div class="page-message">Тариф не изменён</div>"""),
        )
        assertTrue(
            tariffChangeSucceeded(
                """<div class="page-message">Смена тарифного плана запланирована</div>""",
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=4",
            ),
        )
        // Список учёток с явным успехом по-прежнему проходит по маркеру.
        assertTrue(
            tariffChangeSucceeded(
                step1 + """<div class="page-message">Смена тарифного плана запланирована</div>""",
                step1Url,
            ),
        )
        val confirm = TestFixtures.read("tariff_step3.html")
        assertFalse(
            tariffChangeSucceeded(
                confirm,
                "https://cabinet.vidikon.tv/api.php?r=internet/tariffChanging&step=3",
            ),
        )
    }

    @Test
    fun hiddenErrorBlockIsIgnored() {
        val html = """
            <div class="error" style="display:none">Старая скрытая ошибка</div>
            <div class="error">Недостаточно средств</div>
        """.trimIndent()
        assertEquals("Недостаточно средств", errorText(html))
        assertNull(errorText("""<div class="error" hidden>Скрыто</div>"""))
    }
}
