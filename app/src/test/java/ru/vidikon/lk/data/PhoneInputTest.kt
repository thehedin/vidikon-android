package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Маска телефона и курсор: набор с конца, 7/8 как код страны,
 * backspace, вставка и правка в середине.
 */
class PhoneInputTest {

    @Test
    fun firstDigitNineInsertsCountryCodeAndCursorAtEnd() {
        val edit = typeFromEmpty("9")
        assertEquals("+7 9", edit.text)
        assertEquals(edit.text.length, edit.cursor)
        assertTrue(edit.text.startsWith("+7 9"))
    }

    @Test
    fun fullNumberTypedDigitByDigitKeepsCursorAtEnd() {
        var state = PhoneInputEdit("", 0)
        val digits = "9999999999"
        for (digit in digits) {
            state = typeAtCursor(state, digit)
            assertEquals(
                "после цифры $digit курсор должен быть в конце «${state.text}»",
                state.text.length,
                state.cursor,
            )
        }
        assertEquals("+7 999 999 99 99", state.text)
        assertEquals(state.text.length, state.cursor)
        assertTrue(ConnectClient.isPhoneComplete(state.text))
    }

    @Test
    fun firstDigitSevenKeepsCurrentCountryCodeBehavior() {
        val seven = typeFromEmpty("7")
        assertEquals(ConnectClient.formatPhone("7"), seven.text)
        assertEquals("+7", seven.text)
        assertEquals(seven.text.length, seven.cursor)

        val next = typeAtCursor(seven, '9')
        assertEquals(ConnectClient.formatPhone("79"), next.text)
        assertEquals("+7 9", next.text)
        assertEquals(next.text.length, next.cursor)
    }

    @Test
    fun firstDigitEightKeepsCurrentCountryCodeBehavior() {
        val eight = typeFromEmpty("8")
        assertEquals(ConnectClient.formatPhone("8"), eight.text)
        assertEquals("+7", eight.text)
        assertEquals(eight.text.length, eight.cursor)

        val next = typeAtCursor(eight, '9')
        assertEquals(ConnectClient.formatPhone("79"), next.text)
        assertEquals("+7 9", next.text)
        assertEquals(next.text.length, next.cursor)
    }

    @Test
    fun backspaceFromEndKeepsCursorAtEnd() {
        var state = typeDigits("9999")
        assertEquals("+7 999 9", state.text)

        state = backspaceAtCursor(state)
        assertEquals("+7 999", state.text)
        assertEquals(state.text.length, state.cursor)

        state = backspaceAtCursor(state)
        assertEquals("+7 99", state.text)
        assertEquals(state.text.length, state.cursor)

        state = typeDigitsFrom(state, "9")
        state = backspaceAtCursor(state)
        assertEquals("+7 99", state.text)
        assertEquals(state.text.length, state.cursor)
    }

    @Test
    fun pasteWholeNumberNormalizesAndCursorAtEnd() {
        val fromEight = pasteIntoEmpty("89999999999")
        assertEquals(ConnectClient.formatPhone("89999999999"), fromEight.text)
        assertEquals("+7 999 999 99 99", fromEight.text)
        assertEquals(fromEight.text.length, fromEight.cursor)

        val fromPlusSeven = pasteIntoEmpty("+79999999999")
        assertEquals(ConnectClient.formatPhone("+79999999999"), fromPlusSeven.text)
        assertEquals("+7 999 999 99 99", fromPlusSeven.text)
        assertEquals(fromPlusSeven.text.length, fromPlusSeven.cursor)

        val fromNine = pasteIntoEmpty("9999999999")
        assertEquals(ConnectClient.formatPhone("9999999999"), fromNine.text)
        assertEquals("+7 999 999 99 99", fromNine.text)
        assertEquals(fromNine.text.length, fromNine.cursor)
    }

    @Test
    fun editInTheMiddleKeepsCursorAtTheEdit() {
        val full = pasteIntoEmpty("9999999999")
        assertEquals("+7 999 999 99 99", full.text)

        // Курсор после первой девятки абонента: «+7 9|99 999 99 99».
        val placed = applyPhoneInput(full.text, full.text, 4)
        assertEquals(full.text, placed.text)
        assertEquals(4, placed.cursor)

        val replaced = replaceAt(placed, start = 4, end = 5, insertion = "8")
        assertEquals("+7 989 999 99 99", replaced.text)
        assertEquals(5, replaced.cursor)

        val inserted = typeAtCursor(placed, '1')
        assertEquals("+7 919 999 99 99", inserted.text)
        assertEquals(5, inserted.cursor)
    }

    @Test
    fun movingCursorWithoutEditKeepsRequestedPosition() {
        val full = pasteIntoEmpty("9999999999")
        val moved = applyPhoneInput(full.text, full.text, 0)
        assertEquals(full.text, moved.text)
        assertEquals(0, moved.cursor)

        val atEnd = applyPhoneInput(full.text, full.text, full.text.length)
        assertEquals(full.text.length, atEnd.cursor)
    }

    private fun typeFromEmpty(text: String): PhoneInputEdit =
        applyPhoneInput("", text, text.length)

    private fun pasteIntoEmpty(text: String): PhoneInputEdit =
        applyPhoneInput("", text, text.length)

    private fun typeDigits(digits: String): PhoneInputEdit {
        var state = PhoneInputEdit("", 0)
        return typeDigitsFrom(state, digits)
    }

    private fun typeDigitsFrom(start: PhoneInputEdit, digits: String): PhoneInputEdit {
        var state = start
        for (digit in digits) {
            state = typeAtCursor(state, digit)
        }
        return state
    }

    private fun typeAtCursor(state: PhoneInputEdit, digit: Char): PhoneInputEdit {
        val incoming = state.text.substring(0, state.cursor) + digit +
            state.text.substring(state.cursor)
        return applyPhoneInput(state.text, incoming, state.cursor + 1)
    }

    private fun backspaceAtCursor(state: PhoneInputEdit): PhoneInputEdit {
        if (state.cursor <= 0) return state
        val incoming = state.text.removeRange(state.cursor - 1, state.cursor)
        return applyPhoneInput(state.text, incoming, state.cursor - 1)
    }

    private fun replaceAt(
        state: PhoneInputEdit,
        start: Int,
        end: Int,
        insertion: String,
    ): PhoneInputEdit {
        val incoming = state.text.substring(0, start) + insertion + state.text.substring(end)
        return applyPhoneInput(state.text, incoming, start + insertion.length)
    }
}
