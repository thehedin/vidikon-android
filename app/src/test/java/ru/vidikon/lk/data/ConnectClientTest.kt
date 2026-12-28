package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.ui.greetingName

/**
 * Разбор форм сайта «Подключить» и «Проверка возможности подключения»:
 * список улиц (action=city), inline-база AddressDB, ответы Elementor,
 * антибот Beget и телефонная маска.
 */
class ConnectClientTest {

    private val client = ConnectClient()

    // --- Улицы ---

    @Test
    fun parsesStreetsFromCityResponse() {
        val streets = client.parseStreets(TestFixtures.read("connect_streets.json"))
        assertEquals(
            listOf("пл Соборная", "б-р Народный", "п Элеватор", "ул Гагарина", "ш Касимовское"),
            streets,
        )
    }

    @Test
    fun emptyAndBrokenStreetsBodyGivesEmptyList() {
        assertTrue(client.parseStreets("").isEmpty())
        assertTrue(client.parseStreets("{\"error\":{}}").isEmpty())
        assertTrue(client.parseStreets("not json").isEmpty())
    }

    // --- База адресов ---

    @Test
    fun parsesAddressDbFromPageHtml() {
        val db = client.parseAddressDb(TestFixtures.read("connect_address_db.html"))
        assertNotNull(db)
        assertEquals(3, db!!.entries.size)
        assertEquals(listOf("дом 73", "дом 41 корпус 2", "дом 48"), db.entries["Гагарина"])
        assertEquals(listOf("дом 12", "дом 14"), db.entries["б-р Народный"])
    }

    @Test
    fun housesForStreetStripsOnlyUlPrefix() {
        val db = client.parseAddressDb(TestFixtures.read("connect_address_db.html"))!!
        // «ул Гагарина» → ключ «Гагарина».
        assertEquals(listOf("дом 73", "дом 41 корпус 2", "дом 48"), db.houses("ул Гагарина"))
        // Остальные типы остаются в ключе как есть.
        assertEquals(listOf("дом 12", "дом 14"), db.houses("б-р Народный"))
        // Неизвестная улица — пусто.
        assertTrue(db.houses("ул Несуществующая").isEmpty())
    }

    @Test
    fun addressDbWithoutScriptIsNull() {
        assertNull(client.parseAddressDb("<html><body>нет скрипта</body></html>"))
        assertNull(client.parseAddressDb("<script>const AddressDB = {}</script>"))
    }

    // --- Антибот Beget ---

    @Test
    fun detectsBegetChallenge() {
        assertTrue(client.isBegetChallenge(TestFixtures.read("connect_beget_challenge.html")))
        assertFalse(client.isBegetChallenge(TestFixtures.read("connect_form_success.json")))
        assertFalse(client.isBegetChallenge(""))
    }

    // --- Поля форм ---

    @Test
    fun checkFieldsMatchSiteForm() {
        val fields = client.checkFields(
            street = "ул Гагарина",
            building = "дом 73",
            flat = "5",
            name = "Иван",
            phone = "+7 999 999 99 99",
            captchaToken = "tok",
        ).toMap()
        assertEquals("elementor_pro_forms_send_form", fields["action"])
        assertEquals("1745", fields["post_id"])
        assertEquals("9eeafa3", fields["form_id"])
        assertEquals("1745", fields["queried_id"])
        assertEquals("ул Гагарина", fields["form_fields[adress]"])
        assertEquals("дом 73", fields["form_fields[build]"])
        assertEquals("5", fields["form_fields[flat]"])
        assertEquals("Иван", fields["form_fields[name]"])
        assertEquals("+7 999 999 99 99", fields["form_fields[phone_connect]"])
        assertEquals("on", fields["form_fields[field_d238af7]"])
        assertEquals("tok", fields["g-recaptcha-response"])
    }

    @Test
    fun leadFieldsMatchSitePopupForm() {
        val fields = client.leadFields(
            name = "Иван",
            phone = "+7 999 999 99 99",
            captchaToken = "tok",
        ).toMap()
        assertEquals("elementor_pro_forms_send_form", fields["action"])
        assertEquals("1745", fields["post_id"])
        assertEquals("a33b494", fields["form_id"])
        assertEquals("1745", fields["queried_id"])
        assertEquals("Иван", fields["form_fields[name]"])
        assertEquals("+7 999 999 99 99", fields["form_fields[phone]"])
        assertEquals("on", fields["form_fields[field_3500ad6]"])
        assertEquals("tok", fields["g-recaptcha-response"])
    }

    // --- Ответы Elementor ---

    @Test
    fun parsesSuccessResponse() {
        val result = client.parseFormResponse(TestFixtures.read("connect_form_success.json"))
        assertTrue(result.success)
        assertEquals("The form was sent successfully.", result.message)
    }

    @Test
    fun parsesCaptchaErrorResponse() {
        val result = client.parseFormResponse(TestFixtures.read("connect_form_captcha_error.json"))
        assertFalse(result.success)
        assertEquals("Произошла ошибка.", result.message)
    }

    @Test
    fun brokenResponseIsFailure() {
        val result = client.parseFormResponse("not json")
        assertFalse(result.success)
        assertNull(result.message)
    }

    // --- Телефонная маска ---

    @Test
    fun phoneMaskMatchesSite() {
        assertEquals("+7", ConnectClient.formatPhone(""))
        assertEquals("+7 9", ConnectClient.formatPhone("9"))
        assertEquals("+7 99", ConnectClient.formatPhone("99"))
        assertEquals("+7 999 999 99 99", ConnectClient.formatPhone("89999999999"))
        assertEquals("+7 999 999 99 99", ConnectClient.formatPhone("9999999999"))
        assertEquals("+7 999 999 99 99", ConnectClient.formatPhone("79999999999"))
        // Лишние цифры обрезаются.
        assertEquals("+7 999 999 99 99", ConnectClient.formatPhone("99999999999999"))
    }

    @Test
    fun phoneCompleteRequiresElevenDigits() {
        assertTrue(ConnectClient.isPhoneComplete("+7 999 999 99 99"))
        assertFalse(ConnectClient.isPhoneComplete("+7 999 999 99"))
    }

    // --- Имя для приветствия ---

    @Test
    fun greetingNameTakesGivenNameFromContractFio() {
        assertEquals("Иван", greetingName("Иванов Иван Иванович"))
        assertEquals("Иван", greetingName("  Иванов   Иван "))
        assertEquals("Иванов", greetingName("Иванов"))
        assertNull(greetingName(null))
        assertNull(greetingName("   "))
    }

    // --- Токен капчи ---

    @Test
    fun mintResultParserExtractsToken() {
        val token = "0cAIVhkDED-test-token"
        assertEquals(token, parseCaptchaMintResult("\"{\\\"ok\\\":true,\\\"token\\\":\\\"$token\\\"}\""))
        assertEquals(token, parseCaptchaMintResult("{\"ok\":true,\"token\":\"$token\"}"))
    }

    @Test
    fun mintResultParserRejectsFailures() {
        assertNull(parseCaptchaMintResult("{\"ok\":false,\"error\":\"x\"}"))
        assertNull(parseCaptchaMintResult("garbage"))
        assertNull(parseCaptchaMintResult(""))
    }

    @Test
    fun connectRequestsStayOnHttpsProviderHost() {
        assertTrue(connectRequestAllowed("https", "vidikon.tv"))
        assertFalse(connectRequestAllowed("http", "vidikon.tv"))
        assertFalse(connectRequestAllowed("https", "evil.example"))
        assertFalse(connectRequestAllowed("https", "cabinet.vidikon.tv"))
    }
}
