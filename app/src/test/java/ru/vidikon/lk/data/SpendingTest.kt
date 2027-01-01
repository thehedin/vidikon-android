package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendingTest {
    @Test
    fun parsesCurrentMonthPaymentAndSpendLines() {
        val totals = parseInvoiceMonthTotals(TestFixtures.read("invoice_info.html"))
        assertEquals("0,00 руб.", totals.paymentsAmount)
        assertEquals("299,00 руб.", totals.spendAmount)
        assertEquals(
            "Поступившие платежи в текущем месяце: 0,00 руб.",
            invoiceMonthLine(INVOICE_PAYMENTS_LABEL, totals.paymentsAmount),
        )
        assertEquals(
            "Расход в текущем месяце: 299,00 руб.",
            invoiceMonthLine(INVOICE_SPEND_LABEL, totals.spendAmount),
        )
    }

    @Test
    fun emptyAndMissingMonthLinesStayEmpty() {
        val empty = parseInvoiceMonthTotals(TestFixtures.read("invoice_info_empty.html"))
        assertNull(empty.paymentsAmount)
        assertNull(empty.spendAmount)
        assertEquals(INVOICE_PAYMENTS_LABEL, invoiceMonthLine(INVOICE_PAYMENTS_LABEL, empty.paymentsAmount))
        assertEquals(INVOICE_SPEND_LABEL, invoiceMonthLine(INVOICE_SPEND_LABEL, "  "))

        val missing = parseInvoiceMonthTotals("<html><body>нет строк</body></html>")
        assertNull(missing.paymentsAmount)
        assertNull(missing.spendAmount)
    }

    @Test
    fun parsesContractAndMatchingAccount() {
        val form = parseInvoiceChargesForm(TestFixtures.read("invoice_charges.html"))
        assertEquals("175743", form.contract)
        assertEquals("37972", form.agrmid)
        assertEquals("v_172.31.247.150:1", form.account)
        assertEquals("62187", form.vgid)
        assertEquals(SpendingMonth(2027, 1), form.period)
        assertEquals("Январь 2027", spendingPeriodLabel(form.period!!))
    }

    @Test
    fun missingContractAndAccountStayEmpty() {
        val form = parseInvoiceChargesForm("<html><body><form></form></body></html>")
        assertNull(form.contract)
        assertNull(form.account)
        assertNull(form.period)
    }

    @Test
    fun monthStepMovesBackAndForwardAcrossYear() {
        val january = SpendingMonth(2027, 1)
        assertEquals(SpendingMonth(2026, 12), spendingMonthPrev(january))
        assertEquals(SpendingMonth(2027, 2), spendingMonthNext(january))
        val december = SpendingMonth(2026, 12)
        assertEquals(SpendingMonth(2027, 1), spendingMonthNext(december))
        assertEquals(SpendingMonth(2026, 11), spendingMonthPrev(december))
        assertEquals("2026-12-01", spendingPeriodValue(december))
        assertEquals("Декабрь 2026", spendingPeriodLabel(december))
    }

    @Test
    fun applyDecemberShowsTariffAndChargeFromCabinet() {
        val page = parseInvoiceChargesPage(TestFixtures.read("invoice_charges_dec.html"))
        assertEquals("175743", page.form.contract)
        assertEquals("v_172.31.247.150:1", page.form.account)
        assertEquals(SpendingMonth(2026, 12), page.form.period)
        assertEquals(1, page.rows.size)
        assertEquals("Интернет-100 + ТВ", page.rows[0].tariff)
        assertEquals("720,00 руб.", page.rows[0].subscriptionFee)
        val path = spendingChargesPath(page.form.agrmid, page.form.vgid, page.form.period!!)
        assertTrue(path.contains("r=invoice/charges"))
        assertTrue(path.contains("params[1][period]=2026-12-01"))
        assertTrue(path.contains("params[1][agrmid]=37972"))
        assertTrue(path.contains("params[1][vgid]=62187"))
    }

    @Test
    fun currentMonthApplyKeepsTariffAndSubscriptionFee() {
        val page = parseInvoiceChargesPage(TestFixtures.read("invoice_charges.html"))
        assertEquals("Интернет-100 + ТВ", page.rows.single().tariff)
        assertEquals("299,00 руб.", page.rows.single().subscriptionFee)
        assertEquals("0,00 руб.", page.rows.single().excess)
    }

    @Test
    fun liveCabinetColspanOneStillYieldsTariffAndFee() {
        val html = """
            <table class="panel panel-grid"><tbody>
            <tr class="grid-group-header-row"><td class="grid-group-header" colspan="3"><h4>Расход средств</h4></td></tr>
            <tr class="grid-head"><th class="first_col">Тариф</th><th>Абонентская плата</th><th>Превышение</th></tr>
            <tr class="panel-grid-row-odd ">
            <td data-label="Тариф" colspan="1" class="first_col">Интернет-100 + ТВ</td>
            <td data-label="Абонентская плата">299,00 руб.</td>
            <td data-label="Превышение">0,00 руб.</td>
            </tr>
            </tbody></table>
        """.trimIndent()
        val rows = parseInvoiceChargeRows(html)
        assertEquals(1, rows.size)
        assertEquals("Интернет-100 + ТВ", rows.single().tariff)
        assertEquals("299,00 руб.", rows.single().subscriptionFee)
    }
}
