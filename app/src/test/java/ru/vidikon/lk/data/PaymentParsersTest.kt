package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверка парсеров новых нативных форм на сохранённых страницах кабинета. */
class PaymentParsersTest {
    @Test
    fun parsesPaymentForm() {
        val form = parsePaymentForm(TestFixtures.read("payment_pay_live.html"))
        assertNotNull(form)
        assertEquals("000000", form!!.agreement)
        assertEquals("90001", form.agrmid)
        assertEquals(java.math.BigDecimal("10"), form.minAmount)
        assertNotNull(form.csrf)
    }

    @Test
    fun parsesPromisedPaymentInfo() {
        val info = parsePromisedInfo(TestFixtures.read("payment_promised_step1.html"))
        assertNotNull(info)
        assertEquals("000000", info!!.agreement)
        assertEquals("90001", info.agrmid)
        assertEquals("25 ноября 2026", info.validUntil)
        assertEquals("1,00", info.minAmount)
        assertEquals("150,00", info.maxAmount)
        assertEquals(java.math.BigDecimal("0"), info.fee)
        assertNotNull(info.csrf)
    }

    @Test
    fun keepsExactKopecksInMinAmountAndFee() {
        val payHtml = """
            <html><body><input id="params_2_agrmid" value="90001">
            <script>var cfg = { minAmount = 10.005 };</script></body></html>
        """.trimIndent()
        assertEquals(java.math.BigDecimal("10.005"), parsePaymentForm(payHtml)?.minAmount)

        val promisedHtml = """
            <html><body><form action="/payment/promised">
            <input id="params_1_agrmid" value="90001"></form>
            <script>var cfg = { fee = 1,005 };</script></body></html>
        """.trimIndent()
        assertEquals(java.math.BigDecimal("1.005"), parsePromisedInfo(promisedHtml)?.fee)
    }

    @Test
    fun parsesPromisedHistoryDetails() {
        val items = parsePayments(TestFixtures.read("section_payment_promisedhistory_live.html"))
        assertEquals(1, items.size)
        assertEquals("25 ноября 2026 22:24", items[0].validUntil)
        assertTrue(items[0].fee?.contains("0,00") == true)
        assertEquals("Оператор Тестовый", items[0].operator)
        assertEquals("Действует", items[0].status)
    }

    @Test
    fun parsesFilteredHistory() {
        val items = parsePayments(TestFixtures.read("payment_history_filtered.html"))
        assertEquals(4, items.size)
        assertTrue(items.all { it.contract == "000000" })
    }

    @Test
    fun historyPageWithoutTableFails() {
        val plain = try {
            parsePayments("<html><body>Платежей не найдено</body></html>")
            null
        } catch (error: IllegalStateException) {
            error.message
        }
        assertEquals("Не удалось загрузить историю платежей", plain)

        val withAlert = try {
            parsePayments("<html><body><div class=\"alert-error\">Сбой кабинета</div></body></html>")
            null
        } catch (error: IllegalStateException) {
            error.message
        }
        assertEquals("Сбой кабинета", withAlert)
    }

    @Test
    fun usesSiteMessageWhenPromisedAlreadyMade() {
        val message = promisedErrorMessage(TestFixtures.read("section_payment_promised_already_done.html"))
        assertEquals("Обещанный платеж был совершен ранее", message)
    }

    @Test
    fun usesSiteMessageWhenPromisedUnavailable() {
        val message = promisedErrorMessage(TestFixtures.read("section_payment_promised.html"))
        assertEquals("Обещанный платеж недоступен. Обратитесь к менеджеру", message)
    }

    @Test
    fun detectsPaymentValidationErrorInsteadOfSuccess() {
        // Кабинет вернул ту же форму с ошибкой — это не переход к оплате.
        val renderedForm = """
            <html><body>
            <div class="alert alert-error">Минимальная сумма платежа — 10 руб.</div>
            <form action="/api.php?r=payment/paymaster">
              <input id="params_2_sum" name="params[2][sum]" value="5">
              <input id="params_2_agrmid" name="params[2][agrmid]" value="90001">
            </form>
            </body></html>
        """.trimIndent()
        assertEquals("Минимальная сумма платежа — 10 руб.", paymentRejection(renderedForm))

        val formWithoutError = """
            <html><body>
            <form action="/api.php?r=payment/paymaster">
              <input id="params_2_sum" name="params[2][sum]" value="150">
            </form>
            </body></html>
        """.trimIndent()
        assertEquals("Кабинет не принял параметры оплаты", paymentRejection(formWithoutError))
    }

    @Test
    fun allowsPaymentGatewayPage() {
        val gateway = """
            <html><body>
            <p>Переходим на страницу оплаты…</p>
            <form action="https://paymaster.ru/payment/start"></form>
            </body></html>
        """.trimIndent()
        assertNull(paymentRejection(gateway))
    }
}
