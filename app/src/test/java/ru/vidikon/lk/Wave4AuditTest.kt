package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileCodec
import ru.vidikon.lk.data.ProfileState
import ru.vidikon.lk.data.SecuritySettings

class Wave4AuditTest {
    @Test
    fun notificationNavigationWaitsWhilePaymentIsOpen() {
        assertTrue(shouldDeferNotificationNavigation(paymentBusy = true, paymentGatewayOpen = false))
        assertTrue(shouldDeferNotificationNavigation(paymentBusy = false, paymentGatewayOpen = true))
        assertFalse(shouldDeferNotificationNavigation(paymentBusy = false, paymentGatewayOpen = false))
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
    }

    @Test
    fun unparsedRentDoesNotClaimInsufficientFunds() {
        assertFalse(shouldNotifyInsufficientFunds(unparsedRent = true))
        assertTrue(shouldNotifyInsufficientFunds(unparsedRent = false))
    }

    @Test
    fun expiredHoldDoesNotKeepPaymentOutOfSeen() {
        val startedAt = 1_000L
        assertTrue(holdPendingPaymentActive(startedAt, startedAt + 1_000L))
        assertFalse(holdPendingPaymentActive(startedAt, startedAt + 72L * 60 * 60 * 1000))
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
}
