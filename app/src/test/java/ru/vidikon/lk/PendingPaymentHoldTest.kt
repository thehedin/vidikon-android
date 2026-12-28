package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.Payment
import java.util.Calendar
import java.util.TimeZone

class PendingPaymentHoldTest {
    private val startedAt: Long = Calendar.getInstance(
        TimeZone.getTimeZone("Europe/Moscow"),
    ).apply {
        set(2026, Calendar.DECEMBER, 15, 10, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun payment(id: String) = Payment(
        date = "15 декабря 2026",
        amount = "100,00",
        status = "Принят",
        paymentId = id,
    )

    @Test
    fun `periodic merge does not mark the pending payment seen`() {
        val payments = listOf(payment("7"))
        val hold = holdPendingPaymentKey(
            payments,
            seenKeys = emptySet(),
            startedAt = startedAt,
            now = startedAt + 1_000L,
        )
        assertEquals("id:7", hold)
        val merged = mergeSeenPaymentKeys(listOf("id:7", "id:1"), seen = setOf("id:1"), holdKey = hold)
        assertFalse("id:7" in merged)
        assertTrue("id:1" in merged)
        // Заявка всё ещё может сопоставиться: ключ не попал в seen.
        assertEquals(
            "7",
            matchPendingPayment(payments, seenKeys = merged, startedAt = startedAt)?.paymentId,
        )
    }

    @Test
    fun `without a pending request keys are marked seen as before`() {
        assertNull(holdPendingPaymentKey(listOf(payment("7")), emptySet(), startedAt = 0L, now = startedAt))
        val merged = mergeSeenPaymentKeys(listOf("id:7"), seen = emptySet(), holdKey = null)
        assertTrue("id:7" in merged)
    }

    @Test
    fun `seen limit keeps the freshly shown payment key`() {
        val seen = (1..500).map { "id:$it" }.toSet()
        val merged = mergeSeenPaymentKeys(listOf("id:new"), seen = seen, holdKey = null, limit = 500)
        assertEquals(500, merged.size)
        assertTrue("id:new" in merged)
    }

    @Test
    fun `fresh candidates stay inside the seen window and keep current history keys`() {
        val known = (1..501).map { "id:$it" }
        assertEquals(500, paymentHistoryWindow(known).size)
        assertFalse("id:501" in paymentHistoryWindow(known))

        val seen = known.take(500).toSet()
        val merged = mergeSeenPaymentKeys(known, seen = seen, holdKey = null, limit = 500)
        assertEquals(500, merged.size)
        assertTrue("id:1" in merged)
        assertTrue("id:500" in merged)
        assertFalse("id:501" in merged)
    }

    @Test
    fun `processing payment stays out of seen until credited`() {
        val processing = Payment(
            date = "15 декабря 2026",
            amount = "100,00",
            status = "В обработке",
            paymentId = "7",
        )
        val hold = holdPendingPaymentKey(
            listOf(processing),
            seenKeys = emptySet(),
            startedAt = startedAt,
            now = startedAt + 1_000L,
        )
        assertEquals("id:7", hold)
        assertNull(matchPendingPayment(listOf(processing), emptySet(), startedAt))
    }
}
