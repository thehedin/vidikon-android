package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class MoscowCalendarTest {
    @Test
    fun cabinetCalendarIsMoscowWithoutDeviceFallback() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val calendar = cabinetCalendar()
            assertEquals("Europe/Moscow", calendar.timeZone.id)
            assertFalse(calendar.timeZone.id == TimeZone.getDefault().id)
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun historyPeriodUsesMoscowDay() {
        val moscow = moscowCalendar(2026, Calendar.JANUARY, 1, 0, 30)
        val period = historyDefaultPeriod(moscow)
        assertEquals("2025-10-01", period.first)
        assertEquals("2026-01-01", period.second)
    }

    @Test
    fun daysUntilNextChargeUsesMoscowMonth() {
        val moscowNewYearEve = moscowCalendar(2026, Calendar.DECEMBER, 31, 23, 30)
        assertEquals(1, daysUntilNextCharge(moscowNewYearEve))
        val moscowNewYear = moscowCalendar(2027, Calendar.JANUARY, 1, 0, 30)
        assertEquals(31, daysUntilNextCharge(moscowNewYear))
    }

    @Test
    fun lockCalendarTodayUsesMoscowDay() {
        val moscow = moscowCalendar(2026, Calendar.JANUARY, 1, 0, 30)
        assertEquals("01.01.2026", cabinetTodayDdMmYyyy(moscow))
        val today = voluntaryStartDateMillis(cabinetTodayDdMmYyyy(moscow))!!
        val dayMillis = 86_400_000L
        assertTrue(voluntaryStartSelectable(today + dayMillis, moscow))
        assertFalse(voluntaryStartSelectable(today, moscow))
        assertTrue(voluntaryStartSelectable(today + 10 * dayMillis, moscow))
        assertFalse(voluntaryStartSelectable(today + 11 * dayMillis, moscow))
    }

    @Test
    fun voluntaryEndDateIgnoresDeviceTimeZone() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            assertEquals("01.01.2027", voluntaryEndDate("25.12.2026", 7))
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
            assertEquals("02.12.2026", voluntaryEndDate("25.11.2026", 7))
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun historyChargeAndLockSourcesUseMoscowCalendar() {
        val viewModel = source("VidikonViewModel.kt")
        val activity = source("MainActivity.kt")
        val history = functionBody(viewModel, "internal fun historyDefaultPeriod")
        val days = functionBody(activity, "internal fun daysUntilNextCharge")
        val lockToday = functionBody(activity, "internal fun cabinetTodayDdMmYyyy")
        val lockSelect = functionBody(activity, "internal fun voluntaryStartSelectable")
        assertTrue(history.contains("cabinetCalendar()"))
        assertFalse(history.contains("Calendar.getInstance()"))
        assertTrue(days.contains("cabinetCalendar()"))
        assertFalse(days.contains("Calendar.getInstance()"))
        assertTrue(lockToday.contains("cabinetCalendar()"))
        assertFalse(lockToday.contains("Calendar.getInstance()"))
        assertTrue(lockSelect.contains("cabinetTodayDdMmYyyy"))
        assertFalse(activity.contains("val calendar = Calendar.getInstance()\n                val today = voluntaryStartDateMillis"))
        val cabinet = functionBody(source("VidikonSyncWorker.kt"), "internal fun cabinetCalendar")
        assertTrue(cabinet.contains("Europe/Moscow"))
        assertFalse(cabinet.contains("getDefault()"))
        assertFalse(cabinet.contains("?:"))
    }

    private fun moscowCalendar(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Calendar = Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow")).apply {
        set(year, month, day, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun source(name: String): String {
        val candidates = listOf(
            File("src/main/java/ru/vidikon/lk/$name"),
            File("app/src/main/java/ru/vidikon/lk/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Не найден $name, cwd=${File(".").canonicalPath}")
        return file.readText()
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        check(start >= 0) { "Нет $signature" }
        val nextFun = source.indexOf("\ninternal fun ", start + signature.length)
            .takeIf { it >= 0 }
            ?: source.indexOf("\nprivate fun ", start + signature.length)
                .takeIf { it >= 0 }
            ?: source.indexOf("\nfun ", start + signature.length).takeIf { it >= 0 }
            ?: source.length
        return source.substring(start, nextFun)
    }
}
