package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentDateTest {
    @Test
    fun parsesRussianMonthNames() {
        assertEquals(Triple(28, 9, 2026), parseCabinetDate("28 сентября 2026"))
        assertEquals(Triple(1, 1, 2026), parseCabinetDate("1 января 2026"))
        assertEquals(Triple(31, 12, 2025), parseCabinetDate("31 декабря 2025"))
    }

    @Test
    fun parsesNumericDates() {
        assertEquals(Triple(28, 9, 2026), parseCabinetDate("28.09.2026"))
        assertEquals(Triple(28, 9, 2026), parseCabinetDate("28/09/2026"))
        assertEquals(Triple(28, 9, 2026), parseCabinetDate("2026-09-28"))
        assertEquals(Triple(28, 9, 2026), parseCabinetDate("28.09.26"))
    }

    @Test
    fun ignoresUnknownFormats() {
        assertNull(parseCabinetDate(null))
        assertNull(parseCabinetDate("вчера"))
        assertNull(parseCabinetDate("28 мартобря 2026"))
    }
}
