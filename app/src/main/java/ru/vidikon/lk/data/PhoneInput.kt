package ru.vidikon.lk.data

/**
 * Результат правки телефона: маска сайта и позиция курсора.
 * Без типов Compose, чтобы считать курсор в unit-тестах.
 */
data class PhoneInputEdit(
    val text: String,
    val cursor: Int,
)

/**
 * Форматирует ввод телефона и ставит курсор.
 *
 * Если текст не менялся, курсор остаётся там, куда его поставил пользователь.
 * Набор и вставка в конец — курсор в конце маски. Правка в середине —
 * курсор после тех же цифр, что были слева до форматирования.
 */
fun applyPhoneInput(
    previousText: String,
    incomingText: String,
    incomingCursor: Int,
): PhoneInputEdit {
    val cursor = incomingCursor.coerceIn(0, incomingText.length)
    if (incomingText == previousText) {
        return PhoneInputEdit(previousText, cursor)
    }
    val formatted = ConnectClient.formatPhone(incomingText)
    return PhoneInputEdit(
        text = formatted,
        cursor = phoneCursorAfterFormat(incomingText, cursor, formatted),
    )
}

/**
 * Курсор после маски [ConnectClient.formatPhone].
 * В конец сырого ввода всегда соответствует концу отформатированной строки.
 */
internal fun phoneCursorAfterFormat(
    raw: String,
    rawCursor: Int,
    formatted: String,
): Int {
    val cursor = rawCursor.coerceIn(0, raw.length)
    if (cursor >= raw.length) return formatted.length

    val rawDigits = raw.filter { it.isDigit() }
    var digitsBefore = raw.take(cursor).count { it.isDigit() }
    // formatPhone дописывает код «7», если номер начинается не с 7 и не с 8.
    if (rawDigits.isNotEmpty() &&
        rawDigits[0] != '7' &&
        rawDigits[0] != '8' &&
        digitsBefore > 0
    ) {
        digitsBefore += 1
    }
    return indexAfterDigitCount(formatted, digitsBefore)
}

/** Индекс сразу после [digitCount]-й цифры; 0 цифр — начало строки. */
internal fun indexAfterDigitCount(text: String, digitCount: Int): Int {
    if (digitCount <= 0) return 0
    var seen = 0
    for (index in text.indices) {
        if (text[index].isDigit()) {
            seen++
            if (seen == digitCount) return index + 1
        }
    }
    return text.length
}
