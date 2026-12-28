package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.Payment
import java.util.Calendar
import java.util.TimeZone

/**
 * Сопоставление истории кабинета с заявкой на оплату: первый новый платёж,
 * появившийся не раньше отправки на шлюз, закрывает заявку — даже если сумма
 * изменилась (её можно поправить на странице шлюза).
 */
class PendingPaymentMatchTest {

    private fun payment(
        date: String,
        amount: String,
        paymentId: String = "1",
        status: String? = "Принят",
    ) = Payment(date = date, amount = amount, status = status, paymentId = paymentId)

    /** Заявка отправлена 15 декабря 2026 в 10:00 — сравнение идёт по дням. */
    private val startedAt: Long = Calendar.getInstance(
        TimeZone.getTimeZone("Europe/Moscow"),
    ).apply {
        set(2026, Calendar.DECEMBER, 15, 10, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `новый платёж в день заявки закрывает её`() {
        val payments = listOf(payment("15 декабря 2026", "100,00", paymentId = "7"))
        val match = matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt)
        assertEquals("7", match?.paymentId)
    }

    @Test
    fun `платёж позже дня заявки тоже закрывает её`() {
        val payments = listOf(payment("18 декабря 2026", "150,00", paymentId = "9"))
        val match = matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt)
        assertEquals("9", match?.paymentId)
    }

    @Test
    fun `платёж раньше заявки не закрывает её`() {
        val payments = listOf(payment("10 декабря 2026", "100,00", paymentId = "3"))
        assertNull(matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `уже увиденные платежи не сопоставляются`() {
        val payments = listOf(payment("15 декабря 2026", "100,00", paymentId = "7"))
        val seen = setOf("id:7")
        assertNull(matchPendingPayment(payments, seenKeys = seen, startedAt = startedAt))
    }

    @Test
    fun `изменённая на шлюзе сумма не мешает сопоставлению`() {
        // Отправляли заявку на 100, а оплатили 250: любой новый платёж
        // после заявки считается её зачислением.
        val payments = listOf(payment("16 декабря 2026", "250,00", paymentId = "11"))
        val match = matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt)
        assertEquals("11", match?.paymentId)
    }

    @Test
    fun `из нескольких новых выбирается самая ранняя запись`() {
        val payments = listOf(
            payment("17 декабря 2026", "50,00", paymentId = "13"),
            payment("15 декабря 2026", "100,00", paymentId = "7"),
        )
        val match = matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt)
        assertEquals("7", match?.paymentId)
    }

    @Test
    fun `пустая история ничего не закрывает`() {
        assertNull(matchPendingPayment(emptyList(), seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `отклонённый платёж не закрывает заявку`() {
        val payments = listOf(
            payment("15 декабря 2026", "100,00", paymentId = "8", status = "Отклонён"),
        )
        assertNull(matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `нечитаемая дата не закрывает заявку`() {
        val payments = listOf(payment("неизвестно", "100,00", paymentId = "8"))
        assertNull(matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `пустой статус не закрывает заявку`() {
        val payments = listOf(
            payment("15 декабря 2026", "100,00", paymentId = "8", status = null),
        )
        assertNull(matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `неизвестный статус не закрывает заявку`() {
        val payments = listOf(
            payment("15 декабря 2026", "100,00", paymentId = "8", status = "Новое состояние"),
        )
        assertNull(matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt))
    }

    @Test
    fun `статус Принят закрывает заявку`() {
        val payments = listOf(
            payment("15 декабря 2026", "100,00", paymentId = "8", status = "Принят"),
        )
        assertEquals(
            "8",
            matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt)?.paymentId,
        )
    }

    @Test
    fun `отрицание известных статусов зачисления не закрывает заявку`() {
        // «выполнен»/«принят»/«провед» входят в положительные маркеры, поэтому
        // «Не выполнен» без отдельной проверки отказа закрывал бы заявку.
        for (status in listOf("Не выполнен", "Не принят", "Не проведён", "Не проведен")) {
            val payments = listOf(
                payment("15 декабря 2026", "100,00", paymentId = "8", status = status),
            )
            assertNull(
                matchPendingPayment(payments, seenKeys = emptySet(), startedAt = startedAt),
            )
            assertFalse(paymentIsCredited(status))
            assertTrue(paymentIsRejected(status))
        }
    }

    @Test
    fun `при равных днях предпочитается сумма заявки`() {
        val payments = listOf(
            payment("15 декабря 2026", "100,00", paymentId = "21"),
            payment("15 декабря 2026", "250,00", paymentId = "22"),
        )
        val match = matchPendingPayment(
            payments,
            seenKeys = emptySet(),
            startedAt = startedAt,
            expectedSum = "250,00",
        )
        assertEquals("22", match?.paymentId)
    }

    @Test
    fun `чужой платёж другой суммы того же дня не закрывает заявку`() {
        val payments = listOf(
            payment("15 декабря 2026", "250,00", paymentId = "22"),
            payment("15 декабря 2026", "80,00", paymentId = "23"),
        )
        assertNull(
            matchPendingPayment(
                payments,
                seenKeys = emptySet(),
                startedAt = startedAt,
                expectedSum = "100,00",
            ),
        )
    }

    @Test
    fun `единственный платёж с изменённой суммой закрывает заявку`() {
        val payments = listOf(payment("16 декабря 2026", "250,00", paymentId = "11"))
        val match = matchPendingPayment(
            payments,
            seenKeys = emptySet(),
            startedAt = startedAt,
            expectedSum = "100,00",
        )
        assertEquals("11", match?.paymentId)
    }
}
