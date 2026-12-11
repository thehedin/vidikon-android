package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Test

class VoluntaryDateTest {
    @Test
    fun countsEndDateFromSelectedStart() {
        // Кабинет прибавляет выбранный период к дате начала.
        assertEquals("02.12.2026", voluntaryEndDate("25.11.2026", 7))
        assertEquals("07.02.2026", voluntaryEndDate("31.01.2026", 7))
    }

    @Test
    fun keepsCabinetFormatForRequestAndDisplay() {
        // Эта же строка показывается на экране и уходит в params[2][dtto].
        assertEquals("31.12.2026", voluntaryEndDate("24.12.2026", 7))
        assertEquals("01.01.2027", voluntaryEndDate("25.12.2026", 7))
    }

    @Test
    fun keepsEmptyAndUnknownDatesUntouched() {
        assertEquals("", voluntaryEndDate("", 7))
        assertEquals("", voluntaryEndDate("не дата", 7))
    }
}
