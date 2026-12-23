package ru.vidikon.lk

/**
 * Разбор денежных строк из кабинета: «1 234,56 руб.», «600,00 руб.», «150.00».
 * Разделитель тысяч (пробел или точка при наличии запятой) отбрасывается.
 */
internal fun parseMoney(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    // Ведущий разделитель означает дробную часть (",50" → 0,50) только если
    // он действительно стоит в начале строки. У «руб. 600» точка осталась
    // от сокращения валюты, и старое правило превращало 600 в 0,6.
    val leadingSeparator = trimmed.startsWith('.') || trimmed.startsWith(',') ||
        trimmed.startsWith("-.") || trimmed.startsWith("-,")
    var cleaned = raw
        .replace('\u00a0', ' ')
        .replace('−', '-')
        // Оставляем только цифры и разделители, затем убираем пробелы-разделители тысяч.
        .replace(Regex("""[^\d,.\-\s]"""), "")
        .replace(Regex("""\s+"""), "")
        // Точка из сокращения «руб.» не должна попасть в число.
        .trimEnd('.', ',')
    // Разделители в начале отбрасываем только если это не дробная часть:
    // «руб. 600» после чистки начинается с точки от валюты, а «,50» — нет.
    if (!leadingSeparator) cleaned = cleaned.trimStart('.', ',')
    if (cleaned.isEmpty()) return null
    cleaned = when {
        !leadingSeparator -> cleaned
        cleaned.startsWith("-") -> "-0" + cleaned.substring(1).replace(',', '.')
        else -> "0" + cleaned.replace(',', '.')
    }
    cleaned = when {
        cleaned.contains(',') && cleaned.contains('.') -> {
            if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                // 1.234,56 → 1234,56
                cleaned.replace(".", "").replace(',', '.')
            } else {
                // 1,234.56 → 1234.56
                cleaned.replace(",", "")
            }
        }
        cleaned.matches(Regex("""-?\d{1,3}(\.\d{3})+""")) -> {
            // 1.234 или 1.234.567 без копеек — точки разделяют тысячи.
            cleaned.replace(".", "")
        }
        else -> cleaned.replace(',', '.')
    }
    return cleaned.toDoubleOrNull()
}

/**
 * Сумма из поля ввода: буквы и научная запись отвергаются, одиночная точка
 * — десятичный разделитель («1.005» → 1.005, а не 1005). Разбор кабинета
 * по-прежнему читает «1.234» как тысячи.
 */
internal fun parseUserMoney(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
        .replace('\u00a0', ' ')
        .replace('−', '-')
    val withoutCurrency = trimmed
        .replace(Regex("""(?i)руб(?:лей|ля|ль)?\.?"""), "")
        .replace(Regex("""(?i)р\.?"""), "")
        .replace("₽", "")
        .trim()
    if (withoutCurrency.any { it.isLetter() }) return null
    if (withoutCurrency.contains('e', ignoreCase = true)) return null
    var compact = withoutCurrency.replace(Regex("""\s+"""), "")
    if (compact.isEmpty() || compact == "-" || compact == "." || compact == ",") return null
    if (compact.startsWith('.') || compact.startsWith(',')) compact = "0$compact"
    if (compact.startsWith("-.") || compact.startsWith("-,")) compact = "-0" + compact.substring(1)
    val normalized = when {
        compact.contains(',') && compact.contains('.') -> {
            if (compact.lastIndexOf(',') > compact.lastIndexOf('.')) {
                compact.replace(".", "").replace(',', '.')
            } else {
                compact.replace(",", "")
            }
        }
        compact.contains(',') -> compact.replace(',', '.')
        else -> compact
    }
    if (!normalized.matches(Regex("""-?\d+(\.\d+)?"""))) return null
    return normalized.toDoubleOrNull()
}

/**
 * Сумма для POST в кабинет: без пробелов и валюты, с точкой как разделителем
 * копеек. Поле суммы на сайте принимает только цифры и точку
 * (MaskRe.NUMERIC = /^[0-9\.]$/), поэтому «1 234,56» отправить нельзя.
 */
internal fun cabinetAmount(raw: String?): String? {
    val value = parseUserMoney(raw) ?: return null
    // Отрицательная или нулевая сумма — заведомо неверный платёж.
    if (value <= 0.0 || !value.isFinite()) return null
    // BigDecimal, а не Math.round(value * 100): в double 1.005 * 100 =
    // 100.49999999999999, и пользователь отправил бы 1.00 вместо 1.01.
    val rounded = java.math.BigDecimal.valueOf(value)
        .setScale(2, java.math.RoundingMode.HALF_UP)
    // Значения вроде 0,004 проходят проверку выше, но после округления
    // становятся нулём: отправлять в кабинет «0» нельзя.
    if (rounded.signum() <= 0) return null
    // Целые суммы отправляем без «,00» (как и раньше), дробные — ровно
    // с двумя знаками после точки: поле кабинета принимает только их.
    return if (rounded.stripTrailingZeros().scale() <= 0) {
        rounded.toBigInteger().toString()
    } else {
        rounded.toPlainString()
    }
}

internal fun pluralRubles(value: Double): String {
    val n = Math.abs(value.toLong())
    val last = n % 10
    val lastTwo = n % 100
    return when {
        last == 1L && lastTwo != 11L -> "рубль"
        last in 2L..4L && lastTwo !in 12L..14L -> "рубля"
        else -> "рублей"
    }
}

/**
 * Сумма с копейками (если есть) и правильным склонением: «600 рублей», «12,50 рубля».
 * У дробной суммы существительное всегда стоит в родительном падеже единственного числа
 * («двенадцать целых пятьдесят сотых рубля»), поэтому правило «12,50 рублей» неверно.
 */
internal fun formatRubles(value: Double): String {
    // BigDecimal, а не double: 1.005 * 100 = 100.49999..., и копейка терялась.
    val rounded = java.math.BigDecimal.valueOf(value)
        .setScale(2, java.math.RoundingMode.HALF_UP)
    val isWhole = rounded.stripTrailingZeros().scale() <= 0
    val number = if (isWhole) {
        rounded.toBigInteger().toString()
    } else {
        rounded.toPlainString().replace('.', ',')
    }
    return "$number ${if (isWhole) pluralRubles(rounded.toDouble()) else "рубля"}"
}
