package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.ServiceAccount

class BalanceNoticeTest {
    private val blockedAccount = ServiceAccount(
        status = "Заблокирована из-за баланса",
        rent = "720,00 руб.",
    )

    @Test
    fun firstOfMonthChecksBalanceBlock() {
        assertTrue(isBalanceBlockNoticeDay(1))
        assertTrue(
            shouldRunBalanceBlockNoticeCheck(
                dayOfMonth = 1,
                monthKey = "2027-01",
                checkedCycle = null,
                sentCycle = null,
                balanceNotificationsEnabled = true,
            ),
        )
        val plan = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        assertTrue(plan.notify)
        assertEquals(335.0, plan.amount!!, 0.001)
        assertTrue(plan.markChecked)
    }

    @Test
    fun otherDaysDoNotCheckOrNotify() {
        for (day in listOf(2, 15, 20, 31)) {
            assertFalse(isBalanceBlockNoticeDay(day))
            assertFalse(
                shouldRunBalanceBlockNoticeCheck(
                    dayOfMonth = day,
                    monthKey = "2027-01",
                    checkedCycle = null,
                    sentCycle = null,
                    balanceNotificationsEnabled = true,
                ),
            )
            val plan = planBalanceBlockNotice(
                dayOfMonth = day,
                monthKey = "2027-01",
                sentCycle = null,
                balance = "385,00 руб.",
                accounts = listOf(blockedAccount),
            )
            assertFalse(plan.notify)
            assertFalse(plan.markChecked)
        }
    }

    @Test
    fun notifiesOnlyForBalanceBlock() {
        val balance = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        assertTrue(balance.notify)

        val administrative = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(
                ServiceAccount(status = "Административная блокировка", rent = "720,00 руб."),
            ),
        )
        assertFalse(isBalanceBlockedStatus("Административная блокировка"))
        assertTrue(isAdministrativeBlockedStatus("Административная блокировка"))
        assertFalse(administrative.notify)
        assertTrue(administrative.markChecked)

        val voluntary = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(
                ServiceAccount(status = "Добровольная блокировка", rent = "720,00 руб."),
            ),
        )
        assertFalse(isBalanceBlockedStatus("Добровольная блокировка"))
        assertTrue(isVoluntaryBlockedStatus("Добровольная блокировка"))
        assertFalse(voluntary.notify)
        assertTrue(voluntary.markChecked)
    }

    @Test
    fun noBalanceBlockSendsNothing() {
        val plan = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "800,00 руб.",
            accounts = listOf(ServiceAccount(status = "Активна", rent = "720,00 руб.")),
        )
        assertFalse(plan.notify)
        assertNull(plan.amount)
        assertTrue(plan.markChecked)
    }

    @Test
    fun sendsExactlyOneNotificationPerMonth() {
        val first = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        assertTrue(first.notify)
        val again = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = "2027-01",
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        assertFalse(again.notify)
        assertFalse(
            shouldRunBalanceBlockNoticeCheck(
                dayOfMonth = 1,
                monthKey = "2027-01",
                checkedCycle = "2027-01",
                sentCycle = "2027-01",
                balanceNotificationsEnabled = true,
            ),
        )
        val nextMonth = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-02",
            sentCycle = "2027-01",
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        assertTrue(nextMonth.notify)
    }

    @Test
    fun amountIsThisAccountMissingTopUpNotHardcoded() {
        val first = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "385,00 руб.",
            accounts = listOf(blockedAccount),
        )
        val second = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = "2027-01",
            sentCycle = null,
            balance = "100,00 руб.",
            accounts = listOf(
                ServiceAccount(status = "Заблокирована из-за баланса", rent = "450,00 руб."),
            ),
        )
        assertEquals(335.0, first.amount!!, 0.001)
        assertEquals(350.0, second.amount!!, 0.001)
        assertEquals(
            balanceBlockResumeAmount("385,00 руб.", listOf(blockedAccount)),
            first.amount,
        )
        assertEquals(
            "Услуги заблокированы необходимо пополнить счёт на 335 рублей",
            balanceBlockNoticeText(first.amount!!),
        )
        assertEquals(
            "Услуги заблокированы необходимо пополнить счёт на 350 рублей",
            balanceBlockNoticeText(second.amount!!),
        )
        assertFalse(balanceBlockNoticeText(first.amount!!).contains("720"))
    }

    @Test
    fun tapOpensHomeTopUpFormWithRequiredAmount() {
        val tap = balanceNoticeTapAction(335.0)
        assertEquals(HomeTab.Balance, tap.tab)
        assertTrue(tap.openTopUpForm)
        assertEquals("335", tap.filledAmount)
        assertEquals(amountInput(335.0), tap.filledAmount)
        assertEquals("12.50", balanceNoticeTapAction(12.5).filledAmount)

        val notifications = source("AppNotifications.kt")
        val show = functionBody(notifications, "fun showBalanceBlockNotice(")
        assertTrue(show.contains("balanceBlockNoticeText(amount)"))
        assertTrue(show.contains("openTopUp = true"))
        assertTrue(show.contains("balanceBlockTopUpInput(amount)"))
        assertTrue(notifications.contains("EXTRA_OPEN_TOP_UP"))
        assertTrue(notifications.contains("EXTRA_TOP_UP_AMOUNT"))

        val activity = source("MainActivity.kt")
        assertTrue(activity.contains("EXTRA_OPEN_TOP_UP"))
        assertTrue(activity.contains("EXTRA_TOP_UP_AMOUNT"))
        assertTrue(activity.contains("vm.openPaymentForm(amount)"))
        assertTrue(activity.contains("subScreen = HomeSubScreen.PAY"))
        assertTrue(activity.contains("HomeTab.Balance"))
    }

    @Test
    fun workerStoresMonthlyCheckAndSingleSend() {
        val worker = source("VidikonSyncWorker.kt")
        assertTrue(worker.contains("shouldRunBalanceBlockNoticeCheck"))
        assertTrue(worker.contains("checkBalanceBlockNotice"))
        assertTrue(worker.contains("balanceBlockNoticeSentCycle"))
        assertTrue(worker.contains("balanceBlockNoticeCheckedCycle"))
        assertTrue(worker.contains("showBalanceBlockNotice"))
        val store = source("data/NotificationStateStore.kt")
        assertTrue(store.contains("balance_block_notice_checked"))
        assertTrue(store.contains("balance_block_notice_sent"))
    }

    private fun source(name: String): String {
        val candidates = listOf(
            java.io.File("src/main/java/ru/vidikon/lk/$name"),
            java.io.File("app/src/main/java/ru/vidikon/lk/$name"),
        )
        return candidates.first { it.isFile }.readText()
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        require(start >= 0) { signature }
        val brace = source.indexOf('{', start)
        var depth = 0
        for (index in brace until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(brace, index + 1)
                }
            }
        }
        error(signature)
    }
}
