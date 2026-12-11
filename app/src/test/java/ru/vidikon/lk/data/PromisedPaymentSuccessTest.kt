package ru.vidikon.lk.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверка распознавания успеха обещанного платежа по ответу кабинета. */
class PromisedPaymentSuccessTest {
    private val promisedUrl = "https://cabinet.vidikon.tv/api.php?r=payment/promised"

    @Test
    fun acceptsSuccessMessageWithDifferentSpelling() {
        val html = """
            <html><body>
            <div class="alert alert-block alert-success">Обещанный платёж успешно проведён</div>
            </body></html>
        """.trimIndent()
        assertTrue(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun acceptsRedirectToPromisedHistory() {
        assertTrue(
            promisedPaymentSucceeded(
                "<html><body>История обещанных платежей</body></html>",
                "https://cabinet.vidikon.tv/api.php?r=payment/promisedhistory",
            ),
        )
    }

    @Test
    fun acceptsGreenAlert() {
        val html = """
            <html><body>
            <div class="alert alert-success">Платёж проведён</div>
            </body></html>
        """.trimIndent()
        assertTrue(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun rejectsGreenAlertWithNegation() {
        val html = """
            <html><body>
            <div class="alert alert-success">Платёж не проведён, попробуйте ещё раз</div>
            </body></html>
        """.trimIndent()
        assertFalse(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun rejectsFuturePromisedPaymentAsSuccess() {
        // «будет проведён после пополнения» — описание, а не выполненная операция.
        val html = """
            <html><body>
            <div class="alert alert-success">Обещанный платёж будет проведён после пополнения</div>
            </body></html>
        """.trimIndent()
        assertFalse(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun rejectsAlreadyDoneError() {
        val html = TestFixtures.read("section_payment_promised_already_done.html")
        assertFalse(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun rejectsRedirectToHistoryWhenPageHasError() {
        // URL обещанной истории сам по себе не доказывает успех: на странице
        // может быть alert с отказом кабинета.
        val html = """
            <html><body>
            <div class="alert alert-error">Обещанный платёж не проведён</div>
            </body></html>
        """.trimIndent()
        assertFalse(
            promisedPaymentSucceeded(
                html,
                "https://cabinet.vidikon.tv/api.php?r=payment/promisedhistory",
            ),
        )
    }

    @Test
    fun rejectsStepOneForm() {
        val html = TestFixtures.read("payment_promised_step1.html")
        assertFalse(promisedPaymentSucceeded(html, promisedUrl))
    }

    @Test
    fun rejectsSuccessPhraseOutsideMessageBlock() {
        // Та же фраза в справке/старой записи не должна означать успех операции.
        val html = """
            <html><body>
            <div class="help-text">Обещанный платёж успешно проведён</div>
            </body></html>
        """.trimIndent()
        assertFalse(promisedPaymentSucceeded(html, promisedUrl))
    }
}
