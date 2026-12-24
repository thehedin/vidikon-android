package ru.vidikon.lk

import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileCodec
import ru.vidikon.lk.data.SecuritySettings

/** Пока идёт оплата или открыт шлюз, deep-link не должен закрывать окно. */
internal fun shouldDeferNotificationNavigation(
    paymentBusy: Boolean,
    paymentGatewayOpen: Boolean,
): Boolean = paymentBusy || paymentGatewayOpen

internal fun tariffSubmitEnabled(
    dateAllowed: Boolean,
    busy: Boolean,
    alreadySucceeded: Boolean,
): Boolean = dateAllowed && !busy && !alreadySucceeded

internal fun voluntarySubmitEnabled(
    busy: Boolean,
    startDateAllowed: Boolean,
    completed: Boolean,
): Boolean = !busy && startDateAllowed && !completed

/** Неидемпотентный POST мог завершиться уже после выхода или смены сессии. */
internal fun shouldApplyNonCancellableResult(
    epochCurrent: Boolean,
    wipeActive: Boolean,
): Boolean = epochCurrent && !wipeActive

/** Заявку гасим только когда зачисление уже можно показать в текущей сессии. */
internal fun shouldClearPendingAfterCredit(
    epochCurrent: Boolean,
    shown: Boolean,
): Boolean = epochCurrent && shown

/** Неполная абонплата не доказывает нехватку денег. */
internal fun shouldNotifyInsufficientFunds(unparsedRent: Boolean): Boolean = !unparsedRent

internal fun holdPendingPaymentActive(
    startedAt: Long,
    now: Long,
    ttlMs: Long = 72L * 60 * 60 * 1000,
): Boolean = startedAt != 0L && !pendingPaymentExpired(startedAt, now, ttlMs)

/** В seen пишем только показанный платёж, а не всю текущую историю. */
internal fun seenKeysAfterShownPayment(
    existing: Set<String>,
    shown: Payment?,
    limit: Int = 500,
): Set<String> {
    val key = paymentKey(shown) ?: return existing
    val rest = existing.filter { it != key }.sorted()
    return (listOf(key) + rest).take(limit).toSet()
}

/**
 * Стартовая страница шлюза и её якорь ещё не значат, что оплату начали.
 * Прогресс — только уход на другой адрес основного кадра.
 */
internal fun paymentGatewayProgressed(
    initialUrl: String,
    navigatedUrl: String?,
    mainFrame: Boolean,
): Boolean {
    if (!mainFrame || navigatedUrl.isNullOrBlank()) return false
    val initial = initialUrl.substringBefore('#')
    val next = navigatedUrl.substringBefore('#')
    return next.isNotBlank() && next != "about:blank" && next != initial
}

internal fun shouldReapplyLaunchDeepLink(
    hasTabExtra: Boolean,
    alreadyConsumed: Boolean,
): Boolean = hasTabExtra && !alreadyConsumed

internal fun closeSubScreenAllowed(busy: Boolean, loading: Boolean): Boolean = !busy && !loading

internal fun rollbackCandidateHealthy(raw: String?): Boolean =
    !raw.isNullOrBlank() && !ProfileCodec.decodeDetailed(raw).damaged

/**
 * Если PIN когда-то включали, пропавший флаг или хеш — повреждение,
 * а не «защита не задана».
 */
internal fun resolveSecuritySettings(
    enabledFlag: Boolean,
    hasPin: Boolean,
    biometricEnabled: Boolean,
    pinWasEnabled: Boolean,
): SecuritySettings = when {
    pinWasEnabled && (!enabledFlag || !hasPin) -> SecuritySettings(corrupted = true)
    !enabledFlag -> SecuritySettings(
        enabled = false,
        hasPin = hasPin,
        biometricEnabled = biometricEnabled && hasPin,
    )
    hasPin -> SecuritySettings(
        enabled = true,
        hasPin = true,
        biometricEnabled = biometricEnabled,
    )
    else -> SecuritySettings(corrupted = true)
}

internal fun paymentCheckRetryHorizonMs(delaysMinutes: IntArray): Long =
    delaysMinutes.sumOf { it.toLong() } * 60_000L

/** Пока замок на экране, нижний слой недоступен TalkBack и фокусу. */
internal data class LockModalPolicy(
    val hideUnderlyingFromAccessibility: Boolean,
    val blockUnderlyingFocus: Boolean,
    val consumeHardwareKeys: Boolean,
)

internal fun lockModalPolicy(locked: Boolean): LockModalPolicy = LockModalPolicy(
    hideUnderlyingFromAccessibility = locked,
    blockUnderlyingFocus = locked,
    // Клавиши замка не глотаем: Enter, Space и DPAD нужны кнопкам PIN.
    consumeHardwareKeys = false,
)

internal fun pinLockoutTickerActive(lockoutMs: Long): Boolean = lockoutMs > 0

internal fun pinLockoutSecondsRemaining(lockoutMs: Long): Long =
    if (lockoutMs <= 0L) 0L else (lockoutMs + 999) / 1000

internal fun shouldCancelBiometricPrompt(screenClosing: Boolean): Boolean = screenClosing

internal fun needsNavigationBarsPadding(
    cabinetSubScreen: Boolean,
    paymentGateway: Boolean,
    paymentResult: Boolean,
): Boolean = cabinetSubScreen || paymentGateway || paymentResult

internal const val LOGOUT_CONFIRM_BODY =
    "Будут удалены все сохранённые абоненты, пароли, " +
        "настройки уведомлений и вход по PIN-коду."

internal fun logoutConfirmWarnsFullWipe(text: String): Boolean =
    text.contains("абонент") &&
        text.contains("парол") &&
        text.contains("уведомлен") &&
        text.contains("PIN")

internal fun paymentResultCloseSwitchesToBalance(): Boolean = true

internal fun overlayDialogsAllowed(appLocked: Boolean): Boolean = !appLocked

internal fun notificationSettingsScrollEnabled(): Boolean = true

internal fun shouldHandleWebViewMainFrameError(isMainFrame: Boolean): Boolean = isMainFrame

/** Cookie снимаем только у адреса страницы, без глобальной очистки WebView. */
internal fun scopedWebViewCookieExpiry(
    pageUrl: String?,
    cookieHeader: String?,
): List<Pair<String, String>> {
    if (pageUrl.isNullOrBlank() || cookieHeader.isNullOrBlank()) return emptyList()
    return cookieHeader.split(';').mapNotNull { part ->
        val name = part.substringBefore('=').trim()
        if (name.isEmpty()) null else pageUrl to "$name=; Max-Age=0"
    }
}
