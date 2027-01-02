package ru.vidikon.lk

import ru.vidikon.lk.data.ServiceAccount
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Строка статуса кабинета о блокировке из‑за баланса.
 * Живой кабинет пишет «Заблокирована из-за баланса»; сумму в этой строке нет.
 */
internal fun isBalanceBlockedStatus(status: String?): Boolean {
    val text = normalizeBlockText(status) ?: return false
    val blocked = text.contains("заблок") || text.contains("блокир")
    return blocked && text.contains("баланс")
}

internal fun accountsBalanceBlocked(accounts: List<ServiceAccount>): Boolean =
    accounts.any { isBalanceBlockedStatus(it.status) }

/**
 * Если строка кабинета уже называет недостающую сумму, берём её.
 * Иначе null: сумму нельзя выдумывать из одной только фразы статуса.
 */
internal fun parseBalanceBlockAmountFromLine(line: String?): Double? {
    val text = normalizeBlockText(line) ?: return null
    if (!isBalanceBlockedStatus(text) &&
        !(text.contains("пополн") && text.contains("руб"))
    ) {
        return null
    }
    val match = Regex(
        """(\d[\d\s]*([.,]\d{1,2})?)\s*(?:руб(?:л(?:ей|я|ь))?\.?)""",
    ).find(text) ?: return null
    return parseMoney(match.groupValues[1])
}

/**
 * Сколько ещё не хватает, чтобы возобновить услуги.
 * Сначала сумма из строки кабинета; если её нет — абонплата минус баланс.
 * Полная цена тарифа и текущий баланс сами по себе не подставляются.
 */
internal fun balanceBlockResumeAmount(
    balance: String?,
    accounts: List<ServiceAccount>,
    blockLine: String? = accounts.firstOrNull { isBalanceBlockedStatus(it.status) }?.status,
): Double? {
    parseBalanceBlockAmountFromLine(blockLine)?.let { stated ->
        if (stated > 0.0) return stated
    }
    val current = parseMoney(balance) ?: return null
    val blockedRents = accounts
        .filter { isBalanceBlockedStatus(it.status) }
        .mapNotNull { parseMoney(it.rent) }
        .filter { it > 0.0 }
    val rent = if (blockedRents.isNotEmpty()) {
        blockedRents.sum()
    } else {
        accounts.mapNotNull { parseMoney(it.rent) }.filter { it > 0.0 }.sum()
    }
    if (rent <= 0.0) return null
    val missing = rent - current
    return missing.takeIf { it > 0.005 }
}

internal fun formatBalanceBlockAmount(amount: Double): String {
    val rounded = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
    return if (rounded.stripTrailingZeros().scale() <= 0) {
        rounded.toBigInteger().toString()
    } else {
        rounded.toPlainString().replace('.', ',')
    }
}

internal fun balanceBlockHomeText(amount: Double): String =
    "Блокировка по балансу, необходимо пополнить счет на ${formatBalanceBlockAmount(amount)} рублей для возобновления услуг"

/** Прогноз следующего списания на заблокированном или отключённом счёте вводит в заблуждение. */
internal fun homeChargeForecastVisible(
    balanceBlocked: Boolean,
    showForecast: Boolean,
    adminBlocked: Boolean = false,
): Boolean = showForecast && !balanceBlocked && !adminBlocked

/**
 * Административное отключение: кабинет пишет статус «Отключена» / «Отключено»
 * и причину не показывает. Старые формулировки с «административ» тоже считаем
 * этим состоянием. Блокировка из‑за баланса сюда не входит.
 */
internal fun isAdministrativeBlockedStatus(status: String?): Boolean {
    val text = normalizeBlockText(status) ?: return false
    if (isBalanceBlockedStatus(text) || isVoluntaryBlockedStatus(text)) return false
    if (text.contains("административ") || text.contains("админ")) return true
    return text.contains("отключен")
}

internal fun accountsAdministrativeBlocked(accounts: List<ServiceAccount>): Boolean =
    !accountsBalanceBlocked(accounts) &&
        accounts.any { isAdministrativeBlockedStatus(it.status) }

/** Тот же красный, что фон карточки баланса при блокировке из‑за баланса. */
internal const val ADMIN_BLOCK_BALANCE_RED = 0xFFD32F2F

internal const val ADMIN_BLOCK_HOME_LINE =
    "Учётная запись заблокирована администратором"

internal const val ADMIN_BLOCK_CALL_LINE = "Для возобновления услуг звоните"

internal const val ADMIN_BLOCK_PHONE = "+74912709709"

/** Короткая подпись кнопки: полный номер на узком экране в кнопку не помещается. */
internal const val ADMIN_BLOCK_PHONE_LABEL = "709709"

internal fun adminBlockDialUri(phone: String = ADMIN_BLOCK_PHONE): String = "tel:$phone"

internal fun isVoluntaryBlockedStatus(status: String?): Boolean {
    val text = normalizeBlockText(status) ?: return false
    return text.contains("добровольн")
}

/** 1-е число месяца кабинета: только тогда проверяем блокировку по балансу. */
internal fun isBalanceBlockNoticeDay(dayOfMonth: Int): Boolean = dayOfMonth == 1

internal fun shouldRunBalanceBlockNoticeCheck(
    dayOfMonth: Int,
    monthKey: String,
    checkedCycle: String?,
    sentCycle: String?,
    balanceNotificationsEnabled: Boolean,
): Boolean {
    if (!balanceNotificationsEnabled) return false
    if (!isBalanceBlockNoticeDay(dayOfMonth)) return false
    if (checkedCycle == monthKey) return false
    if (sentCycle == monthKey) return false
    return true
}

internal fun balanceBlockNoticeText(amount: Double): String =
    "Услуги заблокированы необходимо пополнить счёт на ${formatBalanceBlockAmount(amount)} рублей"

/** Значение поля суммы: то же, что кнопка «Пополнить» на главной. */
internal fun balanceBlockTopUpInput(amount: Double): String {
    val rounded = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
    return if (rounded.stripTrailingZeros().scale() <= 0) {
        rounded.toBigInteger().toString()
    } else {
        rounded.toPlainString()
    }
}

internal data class BalanceBlockNoticePlan(
    val notify: Boolean,
    val amount: Double?,
    val markChecked: Boolean,
)

/**
 * Решение по уведомлению о блокировке по балансу.
 * Административная и добровольная блокировки не считаются блокировкой по балансу.
 * N — та же недостача, что на главной; без суммы уведомление не отправляем.
 */
internal fun planBalanceBlockNotice(
    dayOfMonth: Int,
    monthKey: String,
    sentCycle: String?,
    balance: String?,
    accounts: List<ServiceAccount>,
): BalanceBlockNoticePlan {
    if (!isBalanceBlockNoticeDay(dayOfMonth)) {
        return BalanceBlockNoticePlan(notify = false, amount = null, markChecked = false)
    }
    if (sentCycle == monthKey) {
        return BalanceBlockNoticePlan(notify = false, amount = null, markChecked = true)
    }
    if (accounts.isEmpty()) {
        return BalanceBlockNoticePlan(notify = false, amount = null, markChecked = false)
    }
    if (!accountsBalanceBlocked(accounts)) {
        return BalanceBlockNoticePlan(notify = false, amount = null, markChecked = true)
    }
    val amount = balanceBlockResumeAmount(balance, accounts)
        ?: return BalanceBlockNoticePlan(notify = false, amount = null, markChecked = false)
    return BalanceBlockNoticePlan(notify = true, amount = amount, markChecked = true)
}

internal data class BalanceNoticeTapAction(
    val tab: HomeTab,
    val openTopUpForm: Boolean,
    val filledAmount: String,
)

/** Тап по уведомлению: форма пополнения с главной и уже подставленная недостача. */
internal fun balanceNoticeTapAction(amount: Double): BalanceNoticeTapAction =
    BalanceNoticeTapAction(
        tab = HomeTab.Balance,
        openTopUpForm = true,
        filledAmount = balanceBlockTopUpInput(amount),
    )

private fun normalizeBlockText(raw: String?): String? =
    raw?.replace('\u00a0', ' ')
        ?.replace(Regex("""\s+"""), " ")
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() }
