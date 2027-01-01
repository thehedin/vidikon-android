package ru.vidikon.lk

import org.jsoup.Jsoup
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.cabinetVisibleText

internal const val AVAILABLE_INTERNET_PAGE_PATH = "/api.php?r=internet/availableInternet"
internal const val AVAILABLE_INTERNET_CONNECT_PATH = "/api.php?r=internet/addSocialService"
internal const val AVAILABLE_INTERNET_FOLLOW_UP_PATH = "/api.php?r=account/index"
internal const val AVAILABLE_INTERNET_ENTRY_LABEL = "Доступный интернет"
internal const val AVAILABLE_INTERNET_CANCEL_LABEL = "Отмена"
internal const val AVAILABLE_INTERNET_CONNECT_LABEL = "Подключить услугу"
internal const val AVAILABLE_INTERNET_GOSUSLUGI_URL = "https://freeinternet.gosuslugi.ru/"

internal const val AVAILABLE_INTERNET_DESCRIPTION_1 =
    "Услуга «Доступный интернет» позволяет посещать социально значимые ресурсы, даже если учётная запись заблокирована. При этом не будет списываться оплата и расходоваться трафик. Список доступных ресурсов размещён на сайте «Госуслуги»."

internal const val AVAILABLE_INTERNET_DESCRIPTION_2 =
    "Во время действия услуги «Доступный интернет» посетить другие ресурсы будет нельзя. Услуга действует 1 день, после чего автоматически отключается."

/** Кнопка на балансе только при блокировке из‑за баланса. */
internal fun availableInternetButtonVisible(accounts: List<ServiceAccount>): Boolean {
    if (accounts.any { isAdministrativeBlockedStatus(it.status) }) return false
    if (accounts.any { isVoluntaryBlockedStatus(it.status) }) return false
    return accountsBalanceBlocked(accounts)
}

data class AvailableInternetRequest(
    val method: String,
    val path: String,
    val ajax: Boolean = true,
)

data class AvailableInternetPage(
    val paragraphs: List<String>,
    val cancelLabel: String,
    val connectLabel: String,
    val gosuslugiUrl: String?,
    val connectRequest: AvailableInternetRequest,
)

/**
 * Запрос кнопки «Подключить услугу»: GET ajax, как на странице кабинета.
 * Функция только собирает запрос и ничего не отправляет.
 */
internal fun availableInternetConnectRequest(html: String? = null): AvailableInternetRequest {
    val source = html.orEmpty()
    val url = Regex(
        """url:\s*["']([^"']*addSocialService[^"']*)["']""",
        RegexOption.IGNORE_CASE,
    ).find(source)?.groupValues?.get(1)
    val method = Regex(
        """(?<![A-Za-z])type:\s*["'](\w+)["']""",
        RegexOption.IGNORE_CASE,
    ).find(source)?.groupValues?.get(1)?.uppercase() ?: "GET"
    return AvailableInternetRequest(
        method = method.ifBlank { "GET" },
        path = normalizeAvailableInternetPath(url) ?: AVAILABLE_INTERNET_CONNECT_PATH,
        ajax = true,
    )
}

internal data class AvailableInternetCancelAction(
    val tab: HomeTab,
    val request: AvailableInternetRequest? = null,
)

internal data class AvailableInternetConnectPlan(
    val request: AvailableInternetRequest,
    val followUpPath: String,
)

/** Отмена возвращает на вкладку «Баланс» и не собирает кабинетный запрос. */
internal fun availableInternetCancelAction(): AvailableInternetCancelAction =
    AvailableInternetCancelAction(tab = HomeTab.Balance, request = null)

/** Отмена закрывает экран и не собирает кабинетный запрос. */
internal fun availableInternetCancelRequest(): AvailableInternetRequest? =
    availableInternetCancelAction().request

/**
 * После ответа addSocialService сайт открывает account/index.
 * Функция только читает путь из HTML и ничего не отправляет.
 */
internal fun availableInternetConnectFollowUpPath(html: String? = null): String {
    val source = html.orEmpty()
    val match = Regex(
        """complete:\s*function\s*\([^)]*\)\s*\{[^}]*location\.href\s*=\s*["']([^"']+)["']""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    ).find(source)?.groupValues?.get(1)?.trim()
    return normalizeAccountIndexPath(match) ?: AVAILABLE_INTERNET_FOLLOW_UP_PATH
}

/** План подключения: GET addSocialService, затем тот же переход, что у сайта. Ничего не отправляет. */
internal fun availableInternetConnectPlan(html: String? = null): AvailableInternetConnectPlan =
    AvailableInternetConnectPlan(
        request = availableInternetConnectRequest(html),
        followUpPath = availableInternetConnectFollowUpPath(html),
    )

internal fun parseAvailableInternetPage(html: String): AvailableInternetPage? {
    val doc = Jsoup.parse(html)
    val box = doc.selectFirst("#popbox-auto-1") ?: doc
    val paragraphs = box.select("div")
        .mapNotNull { element ->
            if (element.children().any { child -> child.tagName() == "div" || child.tagName() == "button" }) {
                return@mapNotNull null
            }
            val text = cabinetVisibleText(element.text()) ?: return@mapNotNull null
            text.takeIf { candidate ->
                candidate.contains("Доступный интернет") ||
                    candidate.contains("учётная запись") ||
                    candidate.contains("учетная запись") ||
                    candidate.contains("автоматически отключается")
            }
        }
        .distinct()
        .filter { paragraph ->
            paragraph.length > 40
        }
    if (paragraphs.isEmpty()) return null
    val buttons = box.select("button").mapNotNull { cabinetVisibleText(it.text()) }
    val cancel = buttons.firstOrNull { it.equals(AVAILABLE_INTERNET_CANCEL_LABEL, ignoreCase = true) }
        ?: AVAILABLE_INTERNET_CANCEL_LABEL
    val connect = buttons.firstOrNull { it.contains("Подключить", ignoreCase = true) }
        ?: AVAILABLE_INTERNET_CONNECT_LABEL
    val gosuslugi = box.select("a[href]")
        .map { it.attr("href").trim() }
        .firstOrNull { it.contains("gosuslugi", ignoreCase = true) }
        ?: AVAILABLE_INTERNET_GOSUSLUGI_URL
    return AvailableInternetPage(
        paragraphs = paragraphs,
        cancelLabel = cancel,
        connectLabel = connect,
        gosuslugiUrl = gosuslugi,
        connectRequest = availableInternetConnectRequest(html),
    )
}

private fun normalizeAccountIndexPath(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val path = when {
        value.startsWith("http://") || value.startsWith("https://") -> {
            val cut = value.substringAfter("://").substringAfter("/", missingDelimiterValue = value)
            "/$cut"
        }
        value.startsWith("/") -> value
        else -> "/$value"
    }
    return path.takeIf { it.contains("account/index") }
}

private fun normalizeAvailableInternetPath(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val path = when {
        value.startsWith("http://") || value.startsWith("https://") -> {
            val cut = value.substringAfter("://").substringAfter("/", missingDelimiterValue = value)
            "/$cut"
        }
        value.startsWith("/") -> value
        else -> "/$value"
    }
    return path.takeIf { it.contains("addSocialService") }
}
