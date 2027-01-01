package ru.vidikon.lk.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.Calendar
import java.util.TimeZone

/** Подписи строк состояния счёта, как на странице кабинета. */
internal const val INVOICE_PAYMENTS_LABEL = "Поступившие платежи в текущем месяце:"
internal const val INVOICE_SPEND_LABEL = "Расход в текущем месяце:"

internal val SPENDING_MONTH_NAMES = listOf(
    "Январь",
    "Февраль",
    "Март",
    "Апрель",
    "Май",
    "Июнь",
    "Июль",
    "Август",
    "Сентябрь",
    "Октябрь",
    "Ноябрь",
    "Декабрь",
)

data class InvoiceMonthTotals(
    val paymentsAmount: String? = null,
    val spendAmount: String? = null,
)

data class SpendingMonth(
    val year: Int,
    val month: Int,
)

data class InvoiceChargesForm(
    val contract: String? = null,
    val agrmid: String? = null,
    val account: String? = null,
    val vgid: String? = null,
    val period: SpendingMonth? = null,
)

data class InvoiceChargeRow(
    val tariff: String? = null,
    val subscriptionFee: String? = null,
    val excess: String? = null,
)

data class InvoiceChargesPage(
    val form: InvoiceChargesForm = InvoiceChargesForm(),
    val rows: List<InvoiceChargeRow> = emptyList(),
)

/** Нормализует пробелы кабинета, включая неразрывный. */
internal fun cabinetVisibleText(raw: String?): String? =
    raw?.replace('\u00a0', ' ')
        ?.replace(Regex("""\s+"""), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

internal fun invoiceMonthLine(label: String, amount: String?): String {
    val value = cabinetVisibleText(amount)
    return if (value == null) label else "$label $value"
}

/**
 * Две строки страницы «Состояние счёта». Нет подписи или суммы — поле пустое,
 * без подстановки нуля.
 */
internal fun parseInvoiceMonthTotals(html: String): InvoiceMonthTotals {
    val doc = Jsoup.parse(html)
    var payments: String? = null
    var spend: String? = null
    for (row in doc.select(".panel-form-table")) {
        val label = cabinetVisibleText(row.selectFirst(".panel-form-item-label")?.text()).orEmpty()
        val amount = cabinetVisibleText(
            row.selectFirst(".panel-form-item-value strong")?.text()
                ?: row.selectFirst(".panel-form-item-value")?.text(),
        )
        when {
            label.contains("Поступившие платежи в текущем месяце") -> payments = amount
            label.contains("Расход в текущем месяце") -> spend = amount
        }
    }
    return InvoiceMonthTotals(paymentsAmount = payments, spendAmount = spend)
}

internal fun parseSpendingMonth(raw: String?): SpendingMonth? {
    val match = Regex("""^(\d{4})-(\d{2})(?:-\d{2})?$""").find(raw?.trim().orEmpty()) ?: return null
    val year = match.groupValues[1].toInt()
    val month = match.groupValues[2].toInt()
    if (month !in 1..12) return null
    return SpendingMonth(year, month)
}

internal fun spendingPeriodValue(period: SpendingMonth): String =
    "%04d-%02d-01".format(period.year, period.month)

internal fun spendingPeriodLabel(period: SpendingMonth): String {
    val name = SPENDING_MONTH_NAMES.getOrNull(period.month - 1) ?: return "${period.month} ${period.year}"
    return "$name ${period.year}"
}

/** Как MonthField.prev(): январь уходит в декабрь прошлого года. */
internal fun spendingMonthPrev(period: SpendingMonth): SpendingMonth =
    if (period.month <= 1) SpendingMonth(period.year - 1, 12)
    else SpendingMonth(period.year, period.month - 1)

/** Как MonthField.next(): декабрь уходит в январь следующего года. */
internal fun spendingMonthNext(period: SpendingMonth): SpendingMonth =
    if (period.month >= 12) SpendingMonth(period.year + 1, 1)
    else SpendingMonth(period.year, period.month + 1)

internal fun spendingCurrentMonth(calendar: Calendar = Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow"))): SpendingMonth =
    SpendingMonth(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1)

internal fun spendingChargesPath(
    agrmid: String?,
    vgid: String?,
    period: SpendingMonth,
): String {
    val agreement = agrmid?.takeIf { it.isNotBlank() } ?: "0"
    val account = vgid?.takeIf { it.isNotBlank() } ?: "0"
    return "/api.php?r=invoice/charges" +
        "&step=1" +
        "&params[1][agrmid]=$agreement" +
        "&params[1][vgid]=$account" +
        "&params[1][period]=${spendingPeriodValue(period)}" +
        "&yt0=${java.net.URLEncoder.encode("Применить", Charsets.UTF_8.name())}"
}

internal fun parseInvoiceChargesPage(html: String): InvoiceChargesPage =
    InvoiceChargesPage(
        form = parseInvoiceChargesForm(html),
        rows = parseInvoiceChargeRows(html),
    )

internal fun parseInvoiceChargesForm(html: String): InvoiceChargesForm {
    val doc = Jsoup.parse(html)
    val agreementSelect = doc.selectFirst("#params_1_agrmid")
    val selectedAgreement = agreementSelect?.selectFirst("option[selected]")
        ?: agreementSelect?.select("option")?.firstOrNull { option ->
            option.attr("value").trim().let { it.isNotEmpty() && it != "0" } &&
                agreementSelect.select("option").count { it.attr("value").trim() != "0" && it.attr("value").isNotBlank() } == 1
        }
    val agrmid = selectedAgreement?.attr("value")?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
        ?: agreementSelect?.select("option")
            ?.map { it.attr("value").trim() }
            ?.filter { it.isNotEmpty() && it != "0" }
            ?.singleOrNull()
    val contract = cabinetVisibleText(
        selectedAgreement?.text()
            ?: agreementSelect?.select("option")?.firstOrNull { it.attr("value").trim() == agrmid }?.text(),
    )
    val parentAccounts = parseChargesParentAccounts(html, agrmid)
    val accountSelect = doc.selectFirst("#params_1_vgid")
    val selectedAccount = accountSelect?.selectFirst("option[selected]")
    val selectedVgid = selectedAccount?.attr("value")?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
    val matching = parentAccounts.filter { it.first != "0" }
    val vgid = selectedVgid ?: matching.singleOrNull()?.first
    val account = cabinetVisibleText(
        selectedAccount?.takeIf { it.attr("value").trim() != "0" }?.text()
            ?: matching.firstOrNull { it.first == vgid }?.second
            ?: matching.singleOrNull()?.second,
    )
    val periodRaw = Regex(
        """new MonthField\(\{"id":"params_1_period","name":"params\[1\]\[period\]","value":"([^"]+)"""",
    ).find(html)?.groupValues?.get(1)
    return InvoiceChargesForm(
        contract = contract,
        agrmid = agrmid,
        account = account,
        vgid = vgid,
        period = parseSpendingMonth(periodRaw),
    )
}

internal fun parseInvoiceChargeRows(html: String): List<InvoiceChargeRow> {
    val table = Jsoup.parse(html).select("table.panel.panel-grid").firstOrNull { candidate ->
        candidate.select("th").any { it.text().contains("Тариф") } &&
            candidate.select("th").any { it.text().contains("Абонентская плата") }
    } ?: return emptyList()
    val headers = table.select("tr.grid-head th").map { cabinetVisibleText(it.text()).orEmpty() }
    val tariffIndex = headers.indexOfFirst { it == "Тариф" }.takeIf { it >= 0 } ?: 0
    val feeIndex = headers.indexOfFirst { it == "Абонентская плата" }.takeIf { it >= 0 } ?: 1
    val excessIndex = headers.indexOfFirst { it == "Превышение" }
    val rows = mutableListOf<InvoiceChargeRow>()
    for (tr in table.select("tr")) {
        if (tr.hasClass("grid-head") || tr.hasClass("grid-group-header-row")) continue
        val cells = tr.children().filter { it.tagName() == "td" }
        // Кабинет ставит colspan="1" на ячейку тарифа. Пропускаем только
        // настоящую объединённую строку заголовка группы, не обычные данные.
        if (cells.isEmpty() || cells.any { cell ->
                (cell.attr("colspan").toIntOrNull() ?: 1) > 1
            }
        ) continue
        rows.add(
            InvoiceChargeRow(
                tariff = cellText(cells, tariffIndex),
                subscriptionFee = cellText(cells, feeIndex),
                excess = if (excessIndex >= 0) cellText(cells, excessIndex) else null,
            ),
        )
    }
    return rows
}

private fun cellText(cells: List<Element>, index: Int): String? =
    cabinetVisibleText(cells.getOrNull(index)?.text())

/**
 * ParentOf кладёт учётки договора объектом {vgid: name}. Для «Все договоры»
 * там массив с одной подписью — его пропускаем.
 */
internal fun parseChargesParentAccounts(html: String, agrmid: String?): List<Pair<String, String>> {
    if (agrmid.isNullOrBlank()) return emptyList()
    val json = Regex("""new ParentOf\((\{.*?\})\);""").find(html)?.groupValues?.get(1) ?: return emptyList()
    val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
    val options = root.getAsJsonObject("options") ?: return emptyList()
    val node = options.get(agrmid) ?: return emptyList()
    return when {
        node is JsonObject -> node.entrySet().mapNotNull { (id, value) ->
            val name = cabinetVisibleText(value.takeIf { it.isJsonPrimitive }?.asString) ?: return@mapNotNull null
            id to name
        }
        node is JsonArray -> emptyList()
        else -> emptyList()
    }
}
