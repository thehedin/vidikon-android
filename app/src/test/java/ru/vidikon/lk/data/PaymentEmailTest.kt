package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PaymentEmailTest {

    @Test
    fun emptyEmailRejected() {
        val error = assertThrows(IllegalStateException::class.java) {
            receiptEmailOrThrow("")
        }
        assertEquals("Укажите email для чека", error.message)
    }

    @Test
    fun whitespaceOnlyEmailRejected() {
        assertThrows(IllegalStateException::class.java) {
            receiptEmailOrThrow("   \t\n")
        }
    }

    @Test
    fun emailIsTrimmed() {
        assertEquals("user@example.com", receiptEmailOrThrow("  user@example.com  "))
    }
}
