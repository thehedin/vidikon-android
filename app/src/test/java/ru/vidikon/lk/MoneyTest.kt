package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun parsesCabinetAmounts() {
        assertEquals(600.0, parseMoney("600,00  руб.")!!, 0.001)
        assertEquals(1234.56, parseMoney("1 234,56 руб.")!!, 0.001)
        assertEquals(1234.56, parseMoney("1.234,56")!!, 0.001)
        assertEquals(1234.56, parseMoney("1,234.56")!!, 0.001)
        assertEquals(1234.0, parseMoney("1.234")!!, 0.001)
        assertEquals(1234567.0, parseMoney("1.234.567")!!, 0.001)
        assertEquals(-150.0, parseMoney("−150")!!, 0.001)
        // Ведущий разделитель — это дробная часть, а не «мусор» в начале.
        assertEquals(0.5, parseMoney(",50")!!, 0.001)
        assertEquals(0.5, parseMoney(".50")!!, 0.001)
        assertEquals(-0.5, parseMoney("-,50")!!, 0.001)
        // Валюта перед числом: точка от «руб.» не должна стать дробной частью.
        assertEquals(600.0, parseMoney("руб. 600")!!, 0.001)
        assertEquals(600.5, parseMoney("р. 600,50")!!, 0.001)
    }

    @Test
    fun formatsRublesWithPlural() {
        assertEquals("600 рублей", formatRubles(600.0))
        assertEquals("1 рубль", formatRubles(1.0))
        assertEquals("2 рубля", formatRubles(2.0))
        assertEquals("12,50 рубля", formatRubles(12.5))
        assertEquals("21 рубль", formatRubles(21.0))
        assertEquals("-1 рубль", formatRubles(-1.0))
    }

    @Test
    fun normalizesAmountsForCabinet() {
        assertEquals("600", cabinetAmount("600,00  руб."))
        assertEquals("1234.56", cabinetAmount("1 234,56"))
        assertEquals("12.50", cabinetAmount("12,50"))
        assertEquals("0.50", cabinetAmount(",50"))
        assertEquals("150", cabinetAmount("150"))
        // Пользовательский ввод: одиночная точка — копейки, не тысячи.
        assertEquals("1.23", cabinetAmount("1.234"))
        assertEquals("1.01", cabinetAmount("1.005"))
        assertNull(cabinetAmount("1e5"))
        // Округление через BigDecimal: 1,005 * 100 в double меньше 100.5.
        // Точка здесь означала бы тысячи («1.234» → 1234), поэтому копейки
        // проверяем с запятой.
        assertEquals("1.01", cabinetAmount("1,005"))
        assertEquals("2.68", cabinetAmount("2,675"))
        assertNull(cabinetAmount("нет данных"))
        // Отрицательная и нулевая суммы не должны уходить в кабинет.
        assertNull(cabinetAmount("-10"))
        assertNull(cabinetAmount("0"))
        assertNull(cabinetAmount("−150"))
    }

    @Test
    fun ignoresEmptyAndBrokenValues() {
        assertEquals(null, parseMoney(null))
        assertEquals(null, parseMoney("  "))
        assertEquals(null, parseMoney("нет данных"))
        // Кабинет по-прежнему читает «1.234» как тысячи.
        assertEquals(1234.0, parseMoney("1.234")!!, 0.001)
    }

    @Test
    fun parsesUserTypedAmounts() {
        assertEquals(15.0, parseUserMoney("15")!!, 0.001)
        assertEquals(1.005, parseUserMoney("1.005")!!, 0.0001)
        assertEquals(1.5, parseUserMoney("1,5")!!, 0.001)
        assertNull(parseUserMoney("1e5"))
        assertNull(parseUserMoney("abc"))
    }
}
