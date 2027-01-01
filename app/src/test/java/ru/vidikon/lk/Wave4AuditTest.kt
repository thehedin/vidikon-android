package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileCodec
import ru.vidikon.lk.data.ProfileState
import ru.vidikon.lk.data.SecuritySettings
import ru.vidikon.lk.data.parseVgroups

class Wave4AuditTest {
    @Test
    fun notificationNavigationWaitsWhilePaymentIsOpen() {
        assertTrue(shouldDeferNotificationNavigation(paymentBusy = true, paymentGatewayOpen = false))
        assertTrue(shouldDeferNotificationNavigation(paymentBusy = false, paymentGatewayOpen = true))
        assertTrue(
            shouldDeferNotificationNavigation(
                paymentBusy = false,
                paymentGatewayOpen = false,
                paymentResultOpen = true,
            ),
        )
        assertTrue(
            shouldDeferNotificationNavigation(
                paymentBusy = false,
                paymentGatewayOpen = false,
                paymentResultOpen = true,
            ),
        )
        assertFalse(shouldDeferNotificationNavigation(paymentBusy = false, paymentGatewayOpen = false))
    }

    @Test
    fun paymentCloseKeepsPendingDeepLinkTab() {
        // Пока deep-link ждёт, закрытие окна оплаты не должно вернуть «Баланс».
        assertFalse(shouldResetRequestedTabOnPaymentClose(notificationOpenPending = true))
        assertTrue(shouldResetRequestedTabOnPaymentClose(notificationOpenPending = false))
        assertFalse(
            shouldResetRequestedTabOnPaymentClose(
                notificationOpenPending = false,
                deepLinkTabApplied = true,
            ),
        )
    }

    @Test
    fun tariffAndBlockButtonsStayOffAfterSuccess() {
        assertFalse(tariffSubmitEnabled(dateAllowed = true, busy = false, alreadySucceeded = true))
        assertTrue(tariffSubmitEnabled(dateAllowed = true, busy = false, alreadySucceeded = false))
        assertFalse(voluntarySubmitEnabled(busy = false, startDateAllowed = true, completed = true))
        assertTrue(voluntarySubmitEnabled(busy = false, startDateAllowed = true, completed = false))
    }

    @Test
    fun nonCancellableResultIsDroppedAfterLogout() {
        assertFalse(shouldApplyNonCancellableResult(epochCurrent = false, wipeActive = false))
        assertFalse(shouldApplyNonCancellableResult(epochCurrent = true, wipeActive = true))
        assertTrue(shouldApplyNonCancellableResult(epochCurrent = true, wipeActive = false))
        assertFalse(shouldClearPendingAfterCredit(epochCurrent = false, shown = true))
        assertTrue(shouldClearPendingAfterCredit(epochCurrent = true, shown = true))
        assertFalse(shouldPublishPaymentGateway(epochCurrent = false, wipeActive = false))
        assertFalse(shouldPublishPaymentGateway(epochCurrent = true, wipeActive = true))
        assertTrue(shouldPublishPaymentGateway(epochCurrent = true, wipeActive = false))
        assertFalse(shouldRememberPendingPayment(wipeActive = true))
        assertTrue(shouldRememberPendingPayment(wipeActive = false))
    }

    @Test
    fun greetingIsHiddenUnderPinAndShownAfterUnlock() {
        assertTrue(greetingVisible(greetingActive = true, lockVisible = false))
        assertFalse(greetingVisible(greetingActive = true, lockVisible = true))
        assertFalse(greetingVisible(greetingActive = false, lockVisible = false))
        assertFalse(greetingVisible(greetingActive = false, lockVisible = true))
    }

    @Test
    fun welcomeExitOpensHomeWithoutContractLoginScreen() {
        // Пока круг раскрывается, ручной вход ещё держит логин под приветствием.
        assertEquals(
            GreetingUnderlay.LOGIN,
            greetingUnderlay(greetingFromAutoLogin = false, greetingCovered = false),
        )
        assertEquals(
            GreetingUnderlay.SPLASH,
            greetingUnderlay(greetingFromAutoLogin = true, greetingCovered = false),
        )
        assertFalse(homeVisibleAfterWelcome(greetingOnScreen = true, greetingCovered = false))

        // Как только круг закрыл экран, фон — кабинет: уход приветствия
        // больше не показывает логин с номером договора.
        assertEquals(
            GreetingUnderlay.HOME,
            greetingUnderlay(greetingFromAutoLogin = false, greetingCovered = true),
        )
        assertEquals(
            GreetingUnderlay.HOME,
            greetingUnderlay(greetingFromAutoLogin = true, greetingCovered = true),
        )
        assertTrue(homeVisibleAfterWelcome(greetingOnScreen = true, greetingCovered = true))
        assertTrue(homeVisibleAfterWelcome(greetingOnScreen = false, greetingCovered = false))
        assertTrue(homeVisibleAfterWelcome(greetingOnScreen = false, greetingCovered = true))
    }

    @Test
    fun brokenVgroupsPayloadFailsWithShortCabinetMessage() {
        for (payload in listOf("", "not json", """{"error":"SECRET_HTML_BODY"}""")) {
            val error = try {
                parseVgroups(payload)
                null
            } catch (exception: IllegalStateException) {
                exception
            }
            assertEquals("Не удалось загрузить список услуг кабинета", error?.message)
            assertFalse(error!!.message!!.contains("SECRET_HTML_BODY"))
        }
        assertTrue(parseVgroups("""{"body":[]}""").isEmpty())
    }

    @Test
    fun greetingFioIsPrefetchedOnlyOnFirstColdNonDemoLogin() {
        assertTrue(
            shouldPrefetchGreetingFio(
                hadNoSession = true,
                savedFio = null,
                demo = false,
            )
        )
        assertTrue(
            shouldPrefetchGreetingFio(
                hadNoSession = true,
                savedFio = "   ",
                demo = false,
            )
        )
        assertFalse(
            shouldPrefetchGreetingFio(
                hadNoSession = true,
                savedFio = "Иванов Иван",
                demo = false,
            )
        )
        assertFalse(
            shouldPrefetchGreetingFio(
                hadNoSession = false,
                savedFio = null,
                demo = false,
            )
        )
        assertFalse(
            shouldPrefetchGreetingFio(
                hadNoSession = true,
                savedFio = null,
                demo = true,
            )
        )
    }

    @Test
    fun profileWriteAfterLoginRequiresSameEpochAndNoWipe() {
        assertTrue(shouldWriteProfileAfterLogin(expectedEpoch = 4, currentEpoch = 4, wipeActive = false))
        assertFalse(shouldWriteProfileAfterLogin(expectedEpoch = 4, currentEpoch = 5, wipeActive = false))
        assertFalse(shouldWriteProfileAfterLogin(expectedEpoch = 4, currentEpoch = 4, wipeActive = true))
    }

    @Test
    fun sessionAdoptionAfterLoginRequiresSameEpochAndNoWipe() {
        assertTrue(shouldAdoptFreshSession(expectedEpoch = 4, currentEpoch = 4, wipeActive = false))
        assertFalse(shouldAdoptFreshSession(expectedEpoch = 4, currentEpoch = 5, wipeActive = false))
        assertFalse(shouldAdoptFreshSession(expectedEpoch = 4, currentEpoch = 3, wipeActive = false))
        assertFalse(shouldAdoptFreshSession(expectedEpoch = 4, currentEpoch = 4, wipeActive = true))
    }

    @Test
    fun commitDuringWipeKeepsSignOutLoadingAndBusy() {
        assertFalse(shouldResetCommitUiAfterWipe(wipePending = true, wipeActive = true))
        assertFalse(shouldResetCommitUiAfterWipe(wipePending = true, wipeActive = false))
        assertFalse(shouldResetCommitUiAfterWipe(wipePending = false, wipeActive = true))
        assertTrue(shouldResetCommitUiAfterWipe(wipePending = false, wipeActive = false))
        assertFalse(shouldClearProfileBusyAfterCommit(wipePending = true))
        assertTrue(shouldClearProfileBusyAfterCommit(wipePending = false))
    }

    @Test
    fun passwordSkipAbandonsDeepLinkUnlessBusyOrMissingCredentials() {
        assertFalse(
            shouldAbandonNotificationOpenOnPasswordSkip(
                loading = true,
                hasSessionBackup = true,
                login = "user",
                password = "secret",
            ),
        )
        assertFalse(
            shouldAbandonNotificationOpenOnPasswordSkip(
                loading = false,
                hasSessionBackup = false,
                login = "",
                password = "secret",
            ),
        )
        assertTrue(
            shouldAbandonNotificationOpenOnPasswordSkip(
                loading = false,
                hasSessionBackup = true,
                login = "",
                password = "",
            ),
        )
        assertTrue(
            shouldAbandonNotificationOpenOnPasswordSkip(
                loading = false,
                hasSessionBackup = false,
                login = "user",
                password = "secret",
            ),
        )
        assertFalse(shouldClearNotificationOpenAfterSessionRestore(backupPresent = false, profilesRead = true))
        assertFalse(shouldClearNotificationOpenAfterSessionRestore(backupPresent = true, profilesRead = false))
        assertTrue(shouldClearNotificationOpenAfterSessionRestore(backupPresent = true, profilesRead = true))
    }

    @Test
    fun unparsedRentDoesNotClaimInsufficientFunds() {
        assertFalse(shouldNotifyInsufficientFunds(unparsedRent = true))
        assertTrue(shouldNotifyInsufficientFunds(unparsedRent = false))
    }

    @Test
    fun balanceCheckDependsOnlyOnRemainder() {
        assertFalse(balanceCoversRents(balanceValue = 100.0, totalRent = 500.0))
        assertTrue(balanceCoversRents(balanceValue = 500.0, totalRent = 500.0))
        assertTrue(balanceCoversRents(balanceValue = 499.995, totalRent = 500.0))
    }

    @Test
    fun expiredHoldDoesNotKeepPaymentOutOfSeen() {
        val startedAt = 1_000L
        assertTrue(holdPendingPaymentActive(startedAt, startedAt + 1_000L))
        assertEquals(72L * 60 * 60 * 1000, PAYMENT_PENDING_TTL_MS)
        assertFalse(holdPendingPaymentActive(startedAt, startedAt + PAYMENT_PENDING_TTL_MS))
        assertFalse(holdPendingPaymentActive(0L, startedAt))
    }

    @Test
    fun showingCreditMarksOnlyThatPaymentSeen() {
        val credited = Payment(date = "01.12.2026", amount = "100", status = "Зачислен", paymentId = "7")
        val other = Payment(date = "01.12.2026", amount = "50", status = "Зачислен", paymentId = "8")
        val seen = seenKeysAfterShownPayment(emptySet(), credited)
        assertEquals(setOf(paymentKey(credited)), seen)
        assertFalse(paymentKey(other) in seen)
    }

    @Test
    fun gatewayStartPageIsNotPaymentProgress() {
        val start = "https://pay.example/form"
        assertFalse(paymentGatewayProgressed(start, start, mainFrame = true))
        assertFalse(paymentGatewayProgressed(start, "$start#card", mainFrame = true))
        assertTrue(paymentGatewayProgressed(start, "https://pay.example/3ds", mainFrame = true))
        assertFalse(paymentGatewayProgressed(start, "https://pay.example/3ds", mainFrame = false))
    }

    @Test
    fun consumedLaunchDeepLinkIsNotReapplied() {
        assertTrue(shouldReapplyLaunchDeepLink(hasTabExtra = true, alreadyConsumed = false))
        assertFalse(shouldReapplyLaunchDeepLink(hasTabExtra = true, alreadyConsumed = true))
        assertFalse(shouldReapplyLaunchDeepLink(hasTabExtra = false, alreadyConsumed = false))
    }

    @Test
    fun backIsBlockedWhileCabinetIsLoading() {
        assertFalse(closeSubScreenAllowed(busy = false, loading = true))
        assertTrue(closeSubScreenAllowed(busy = false, loading = false))
    }

    @Test
    fun damagedRollbackCandidateIsRejected() {
        val healthy = ProfileCodec.encode(ProfileState())
        assertTrue(rollbackCandidateHealthy(healthy))
        assertFalse(rollbackCandidateHealthy("{not json"))
        assertFalse(rollbackCandidateHealthy(""))
    }

    @Test
    fun missingPinAfterItWasEnabledIsCorruption() {
        val lost = resolveSecuritySettings(
            enabledFlag = false,
            hasPin = false,
            biometricEnabled = false,
            pinWasEnabled = true,
        )
        assertTrue(lost.corrupted)
        val fresh = resolveSecuritySettings(
            enabledFlag = false,
            hasPin = false,
            biometricEnabled = false,
            pinWasEnabled = false,
        )
        assertEquals(SecuritySettings(), fresh)
    }

    @Test
    fun paymentRetriesCoverPendingTtl() {
        val delays = intArrayOf(5, 15, 30, 60, 120, 240, 480, 1440, 4320)
        assertTrue(paymentCheckRetryHorizonMs(delays) >= 72L * 60 * 60 * 1000)
    }

    @Test
    fun lockHidesTalkBackFocusAndHardwareKeys() {
        val locked = lockModalPolicy(locked = true)
        assertTrue(locked.hideUnderlyingFromAccessibility)
        assertTrue(locked.blockUnderlyingFocus)
        // Корень замка не перехватывает клавиши кнопок.
        assertFalse(locked.consumeHardwareKeys)
        val unlocked = lockModalPolicy(locked = false)
        assertFalse(unlocked.hideUnderlyingFromAccessibility)
        assertFalse(unlocked.blockUnderlyingFocus)
        assertFalse(unlocked.consumeHardwareKeys)
    }

    @Test
    fun pinPauseTickerRestartsAfterErrorAndShowsSeconds() {
        assertFalse(pinLockoutTickerActive(0L))
        assertTrue(pinLockoutTickerActive(1_500L))
        assertEquals(2L, pinLockoutSecondsRemaining(1_500L))
        assertEquals(30L, pinLockoutSecondsRemaining(30_000L))
        assertTrue(shouldCancelBiometricPrompt(screenClosing = true))
        assertFalse(shouldCancelBiometricPrompt(screenClosing = false))
    }

    @Test
    fun cabinetAndPaymentScreensPadNavigationBars() {
        assertTrue(needsNavigationBarsPadding(cabinetSubScreen = true, paymentGateway = false, paymentResult = false))
        assertTrue(needsNavigationBarsPadding(cabinetSubScreen = false, paymentGateway = true, paymentResult = false))
        assertTrue(needsNavigationBarsPadding(cabinetSubScreen = false, paymentGateway = false, paymentResult = true))
        assertTrue(
            needsNavigationBarsPadding(
                cabinetSubScreen = false,
                paymentGateway = false,
                paymentResult = false,
                mainTabs = true,
            ),
        )
        assertFalse(needsNavigationBarsPadding(cabinetSubScreen = false, paymentGateway = false, paymentResult = false))
    }

    @Test
    fun logoutConfirmWarnsThatPinAndProfilesAreWiped() {
        assertTrue(logoutConfirmWarnsFullWipe(LOGOUT_CONFIRM_BODY))
        assertFalse(logoutConfirmWarnsFullWipe("Выйти из всех профилей?"))
    }

    @Test
    fun paymentResultCloseReturnsToBalanceTab() {
        assertTrue(paymentResultCloseSwitchesToBalance())
    }

    @Test
    fun demoAndWipeSkipBackgroundCabinetWork() {
        assertFalse(shouldRunBackgroundCabinetWork(demoEnabled = true, wipePending = false))
        assertFalse(shouldRunBackgroundCabinetWork(demoEnabled = false, wipePending = true))
        assertTrue(shouldRunBackgroundCabinetWork(demoEnabled = false, wipePending = false))
    }

    @Test
    fun webViewCookieCleanupStaysOnThePageUrl() {
        val expired = scopedWebViewCookieExpiry(
            pageUrl = "https://pay.example/form",
            cookieHeader = "sid=abc; token=xyz",
        )
        assertTrue(expired.isNotEmpty())
        assertTrue(expired.all { it.first == "https://pay.example/form" })
        assertTrue(expired.any { it.second.startsWith("sid=; Max-Age=0") })
        assertTrue(expired.any { it.second.startsWith("token=; Max-Age=0") })
        assertTrue(scopedWebViewCookieExpiry(null, "sid=abc").isEmpty())
    }

    @Test
    fun webViewCookieExpiryIncludesPathAndDomain() {
        val expired = scopedWebViewCookieExpiry(
            pageUrl = "https://pay.example.com/checkout/form",
            cookieHeader = "sid=abc",
        ).map { it.second }
        // Host-only cookie без Domain и cookie с Domain хоста/родителя.
        assertTrue(expired.any { it == "sid=; Max-Age=0; Path=/; Secure" })
        assertTrue(expired.any { it == "sid=; Max-Age=0; Path=/checkout; Secure" })
        assertTrue(expired.any { it == "sid=; Max-Age=0; Path=/checkout/form; Secure" })
        assertTrue(expired.any { it.contains("Path=/;") && it.contains("Domain=pay.example.com") })
        assertTrue(expired.any { it.contains("Domain=.example.com") })
        assertTrue(expired.all { it.startsWith("sid=; Max-Age=0; Path=") })
        assertEquals("/checkout", defaultCookiePath("/checkout/form"))
        assertEquals("/checkout/form", defaultCookiePath("/checkout/form/card"))
        assertEquals("/", defaultCookiePath("/form"))
    }

    @Test
    fun notificationSettingsStayScrollable() {
        assertTrue(notificationSettingsScrollEnabled())
    }

    @Test
    fun overlayDialogsStayClosedWhileLocked() {
        assertFalse(overlayDialogsAllowed(appLocked = true))
        assertTrue(overlayDialogsAllowed(appLocked = false))
    }

    @Test
    fun webViewHandlesOnlyMainFrameErrors() {
        assertTrue(shouldHandleWebViewMainFrameError(isMainFrame = true))
        assertFalse(shouldHandleWebViewMainFrameError(isMainFrame = false))
    }

    @Test
    fun passwordMutationsSetBusyBeforeLaunch() {
        // Иначе второй тап проходит проверку busy до первого кадра корутины
        // и повторно отправляет необратимую смену пароля.
        val source = viewModelSource()
        assertBusySetBeforeLaunch(source, "fun changePassword(", "loading = true")
        assertBusySetBeforeLaunch(source, "fun skipPasswordChange(", "loading = true")
        // Ветка «продолжить со старым паролем» — второй launch: busy первой
        // ветки не должен маскировать отсутствие синхронной установки здесь.
        val skip = functionBody(source, "fun skipPasswordChange(")
        val continueAt = skip.indexOf("continueWithCurrentPassword")
        val continueLaunch = skip.lastIndexOf("sessionScope.launch", continueAt)
        val continueWindow = skip.substring(
            skip.indexOf("notificationOpenPending = false"),
            continueLaunch,
        )
        assertTrue(
            "skipPasswordChange должен ставить loading = true до продолжения со старым паролем",
            continueWindow.contains("loading = true"),
        )
        assertBusySetBeforeLaunch(source, "fun openPasswordChange()", "passwordChangeBusy = true")
        assertBusySetBeforeLaunch(source, "fun changePasswordInSession(", "passwordChangeBusy = true")
    }

    @Test
    fun newsNotificationDoesNotRepeatTitleInBody() {
        val single = newsNotificationParts("Короткий заголовок")
        assertEquals("Короткий заголовок", single.first)
        assertEquals("", single.second)

        val multi = newsNotificationParts("Заголовок\nТекст новости")
        assertEquals("Заголовок", multi.first)
        assertEquals("Текст новости", multi.second)
        assertFalse(multi.second.contains(multi.first))
    }
}

private fun viewModelSource(): String {
    val candidates = listOf(
        java.io.File("src/main/java/ru/vidikon/lk/VidikonViewModel.kt"),
        java.io.File("app/src/main/java/ru/vidikon/lk/VidikonViewModel.kt"),
    )
    val file = candidates.firstOrNull { it.isFile }
        ?: error("Не найден VidikonViewModel.kt, cwd=${java.io.File(".").canonicalPath}")
    return file.readText()
}

private fun functionBody(source: String, signature: String): String {
    val start = source.indexOf(signature)
    check(start >= 0) { "Нет $signature" }
    val nextFun = listOf(
        source.indexOf("\n    fun ", start + signature.length),
        source.indexOf("\n    private fun ", start + signature.length),
    ).filter { it >= 0 }.minOrNull() ?: source.length
    return source.substring(start, nextFun)
}

private fun assertBusySetBeforeLaunch(source: String, signature: String, busyMarker: String) {
    val body = functionBody(source, signature)
    var from = 0
    var launches = 0
    while (true) {
        val launch = body.indexOf("sessionScope.launch", from)
        if (launch < 0) break
        launches++
        val window = body.substring(from, launch)
        assertTrue(
            "$signature должен ставить $busyMarker до sessionScope.launch",
            window.contains(busyMarker),
        )
        from = launch + "sessionScope.launch".length
    }
    assertTrue("$signature должен запускать sessionScope.launch", launches > 0)
}
