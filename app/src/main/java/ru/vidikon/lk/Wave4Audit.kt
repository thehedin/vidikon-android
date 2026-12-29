package ru.vidikon.lk

import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileCodec
import ru.vidikon.lk.data.SecuritySettings

/** Пока идёт оплата, открыт шлюз или итог, deep-link не должен закрывать окно. */
internal fun shouldDeferNotificationNavigation(
    paymentBusy: Boolean,
    paymentGatewayOpen: Boolean,
    paymentResultOpen: Boolean = false,
): Boolean = paymentBusy || paymentGatewayOpen || paymentResultOpen

/**
 * Закрытие окна оплаты обычно возвращает на «Баланс».
 * Если deep-link ещё ждёт, запрошенную вкладку не затираем.
 */
internal fun shouldResetRequestedTabOnPaymentClose(
    notificationOpenPending: Boolean,
    deepLinkTabApplied: Boolean = false,
): Boolean = !notificationOpenPending && !deepLinkTabApplied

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

/** Шлюз оплаты открываем только в той же эпохе и без wipe. */
internal fun shouldPublishPaymentGateway(
    epochCurrent: Boolean,
    wipeActive: Boolean,
): Boolean = epochCurrent && !wipeActive

/** Заявку на зачисление не пишем, если полный выход уже начался. */
internal fun shouldRememberPendingPayment(wipeActive: Boolean): Boolean = !wipeActive

/**
 * При первом холодном входе снимок профиля ещё без ФИО: подгружаем его до
 * показа приветствия, чтобы имя появилось сразу, а не со второго входа.
 */
internal fun shouldPrefetchGreetingFio(
    hadNoSession: Boolean,
    savedFio: String?,
    demo: Boolean,
): Boolean = hadNoSession && !demo && savedFio.isNullOrBlank()

/** Запись профиля после входа допустима только в той же эпохе и без wipe. */
internal fun shouldWriteProfileAfterLogin(
    expectedEpoch: Int,
    currentEpoch: Int,
    wipeActive: Boolean,
): Boolean = expectedEpoch == currentEpoch && !wipeActive

/**
 * После сохранения профиля и до активации сессии могло стартовать другое
 * переключение или wipe: устаревший вход не принимаем и не снимаем чужой busy.
 */
internal fun shouldAdoptFreshSession(
    expectedEpoch: Int,
    currentEpoch: Int,
    wipeActive: Boolean,
): Boolean = expectedEpoch == currentEpoch && !wipeActive

/** Пока wipePending, finishSignOut держит loading = true. */
internal fun shouldResetCommitUiAfterWipe(
    wipePending: Boolean,
    wipeActive: Boolean,
): Boolean = !wipePending && !wipeActive

/** profileBusy после неудачного commit снимаем только вне незавершённого выхода. */
internal fun shouldClearProfileBusyAfterCommit(wipePending: Boolean): Boolean = !wipePending

/**
 * Отказ от смены пароля гасит deep-link. Busy и отсутствие данных для входа
 * отказом не считаются: флаг остаётся, пока пользователь реально не отказался.
 */
internal fun shouldAbandonNotificationOpenOnPasswordSkip(
    loading: Boolean,
    hasSessionBackup: Boolean,
    login: String,
    password: String,
): Boolean {
    if (loading) return false
    if (hasSessionBackup) return true
    return login.isNotBlank() && password.isNotBlank()
}

/** restorePreviousSession гасит pending только после успешного чтения backup. */
internal fun shouldClearNotificationOpenAfterSessionRestore(
    backupPresent: Boolean,
    profilesRead: Boolean,
): Boolean = backupPresent && profilesRead

/** Срок жизни заявки на зачисление: одна константа на 72 часа. */
internal const val PAYMENT_PENDING_TTL_MS = 72L * 60 * 60 * 1000

/** Сколько ключей платежей помним в seen и в окне истории. */
internal const val MAX_SEEN_PAYMENT_KEYS = 500

/** Заявку гасим только когда зачисление уже можно показать в текущей сессии. */
internal fun shouldClearPendingAfterCredit(
    epochCurrent: Boolean,
    shown: Boolean,
): Boolean = epochCurrent && shown

/** Неполная абонплата не доказывает нехватку денег. */
internal fun shouldNotifyInsufficientFunds(unparsedRent: Boolean): Boolean = !unparsedRent

/**
 * После 20-го числа проверяем только остаток перед следующим списанием:
 * строки истории за 1-е число к следующему месяцу отношения не имеют.
 */
internal fun balanceCoversRents(balanceValue: Double, totalRent: Double): Boolean =
    balanceValue + 0.005 >= totalRent

internal fun holdPendingPaymentActive(
    startedAt: Long,
    now: Long,
    ttlMs: Long = PAYMENT_PENDING_TTL_MS,
): Boolean = startedAt != 0L && !pendingPaymentExpired(startedAt, now, ttlMs)

/** В seen пишем только показанный платёж, а не всю текущую историю. */
internal fun seenKeysAfterShownPayment(
    existing: Set<String>,
    shown: Payment?,
    limit: Int = MAX_SEEN_PAYMENT_KEYS,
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
    mainTabs: Boolean = false,
): Boolean = cabinetSubScreen || paymentGateway || paymentResult || mainTabs

internal const val LOGOUT_CONFIRM_BODY =
    "Будут удалены все сохранённые абоненты, пароли, " +
        "настройки уведомлений и вход по PIN-коду."

internal fun logoutConfirmWarnsFullWipe(text: String): Boolean =
    text.contains("абонент") &&
        text.contains("парол") &&
        text.contains("уведомлен") &&
        text.contains("PIN")

internal fun paymentResultCloseSwitchesToBalance(): Boolean = true

/** Demo не ставит и не выполняет фоновые проверки кабинета. */
internal fun shouldRunBackgroundCabinetWork(
    demoEnabled: Boolean,
    wipePending: Boolean,
): Boolean = !demoEnabled && !wipePending

internal fun overlayDialogsAllowed(appLocked: Boolean): Boolean = !appLocked

internal fun notificationSettingsScrollEnabled(): Boolean = true

internal fun shouldHandleWebViewMainFrameError(isMainFrame: Boolean): Boolean = isMainFrame

/** Cookie снимаем только у адреса страницы, без глобальной очистки WebView. */
internal fun scopedWebViewCookieExpiry(
    pageUrl: String?,
    cookieHeader: String?,
): List<Pair<String, String>> {
    if (pageUrl.isNullOrBlank() || cookieHeader.isNullOrBlank()) return emptyList()
    // getCookie не отдаёт Path и Domain: без них setCookie не снимет
    // cookie с явным путём или доменом, только создаст новую host-only запись.
    val scope = webViewCookieExpiryScope(pageUrl) ?: return emptyList()
    return cookieHeader.split(';').flatMap { part ->
        val name = part.substringBefore('=').trim()
        if (name.isEmpty()) {
            emptyList()
        } else {
            scope.expiredCookies(name).map { expired -> pageUrl to expired }
        }
    }
}

/** Path и Domain, с которыми страница могла сохранить cookie. */
internal data class WebViewCookieExpiryScope(
    val paths: List<String>,
    val domains: List<String>,
    val secure: Boolean,
) {
    fun expiredCookies(name: String): List<String> {
        val secureAttr = if (secure) "; Secure" else ""
        val expired = mutableListOf<String>()
        for (path in paths) {
            // Host-only cookie: атрибут Domain не указываем.
            expired += "$name=; Max-Age=0; Path=$path$secureAttr"
            for (domain in domains) {
                expired += "$name=; Max-Age=0; Path=$path; Domain=$domain$secureAttr"
            }
        }
        return expired
    }
}

internal fun webViewCookieExpiryScope(pageUrl: String): WebViewCookieExpiryScope? {
    val parsed = parseHttpPageUrl(pageUrl) ?: return null
    return WebViewCookieExpiryScope(
        paths = cookieExpiryPaths(parsed.path),
        domains = cookieExpiryDomains(parsed.host),
        secure = parsed.https,
    )
}

/** RFC 6265: путь по умолчанию — каталог адреса страницы. */
internal fun defaultCookiePath(path: String): String {
    if (path.isEmpty() || path[0] != '/') return "/"
    val slash = path.lastIndexOf('/')
    return if (slash <= 0) "/" else path.substring(0, slash)
}

private data class ParsedHttpPageUrl(
    val https: Boolean,
    val host: String,
    val path: String,
)

private fun parseHttpPageUrl(pageUrl: String): ParsedHttpPageUrl? {
    val trimmed = pageUrl.trim()
    val https = trimmed.startsWith("https://", ignoreCase = true)
    val http = trimmed.startsWith("http://", ignoreCase = true)
    if (!https && !http) return null
    val rest = trimmed.substringAfter("://")
    val hostPort = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    val host = hostPort.substringBefore(':').lowercase().trim()
    if (host.isEmpty()) return null
    val pathPart = rest.substringAfter(hostPort, missingDelimiterValue = "")
        .substringBefore('?')
        .substringBefore('#')
    val path = pathPart.ifBlank { "/" }.let { if (it.startsWith("/")) it else "/$it" }
    return ParsedHttpPageUrl(https = https, host = host, path = path)
}

private fun cookieExpiryPaths(path: String): List<String> {
    val paths = linkedSetOf("/", defaultCookiePath(path))
    if (path.length > 1) {
        paths += if (path.endsWith("/")) path.dropLast(1).ifBlank { "/" } else path
    }
    return paths.toList()
}

private fun cookieExpiryDomains(host: String): List<String> {
    // IP и односоставный хост не поднимаем к родительскому домену.
    val labels = host.split('.')
    val isIp = host.all { it.isDigit() || it == '.' } || host.contains(':')
    val bases = if (isIp || labels.size < 2) {
        listOf(host)
    } else {
        (0 until labels.size - 1).map { index -> labels.drop(index).joinToString(".") }
    }
    return bases.flatMap { domain -> listOf(domain, ".$domain") }.distinct()
}
