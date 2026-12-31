package ru.vidikon.lk.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** Ошибка форм подключения: message уже по-русски и показывается в UI напрямую. */
class ConnectException(message: String) : Exception(message)

/** Результат отправки формы сайта: success и message из ответа Elementor. */
data class FormSubmitResult(val success: Boolean, val message: String?)

/**
 * База адресов сайта «Проверки возможности подключения»: улица → дома.
 * Отдаётся inline-скриптом `const AddressDB = {...}` со страницы тарифов.
 */
class AddressDb(val entries: Map<String, List<String>>) {

    /**
     * Дома выбранной улицы. В списке улиц значения идут с префиксом типа
     * («ул Гагарина»), а в базе ключи без «ул »: остальные типы — б-р, пер,
     * пр-кт, ш — остаются в ключе как на сайте.
     */
    fun houses(streetValue: String): List<String> =
        entries[streetValue.trim().removePrefix(STREET_PREFIX)].orEmpty()

    companion object {
        const val STREET_PREFIX = "ул "
    }
}

/**
 * Формы подключения на сайте провайдера (vidikon.tv, Elementor Pro):
 * «Оставить заявку» (попап кнопки «Подключить») и «Проверка возможности
 * подключения». Отправка — POST на admin-ajax.php с токеном reCAPTCHA v3
 * в поле g-recaptcha-response; антибот хостинга Beget на первый запрос
 * отвечает скриптом установки cookie — повторяем запрос с cookie вручную.
 */
class ConnectClient(
    // Общий предел операции: без него зависший сайт держит отправку вечно.
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
        // Формы неидемпотентны: повтор после обрыва мог бы отправить заявку дважды.
        .retryOnConnectionFailure(false)
        // Редирект не выполняем сами: чужой хост или http не должны получить тело формы.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            ru.vidikon.lk.demo.DemoMode.intercept(chain.request())
                ?: chain.proceed(chain.request())
        }
        .addInterceptor { chain ->
            val url = chain.request().url
            if (!connectRequestAllowed(url.scheme, url.host)) {
                throw ConnectException("Сайт провайдера открыт по небезопасному адресу")
            }
            chain.proceed(chain.request())
        }
        .build(),
) {
    companion object {
        private const val AJAX_URL = "https://vidikon.tv/wp-admin/admin-ajax.php"
        private const val PAGE_URL = "https://vidikon.tv/internet/"

        /**
         * Антибот-челлендж хостинга Beget пропускает повторный запрос с этой
         * cookie. Это не секрет: значение публично и нужно только для повтора
         * после челленджа (первый запрос идёт без него).
         */
        private const val BEGET_CHALLENGE_COOKIE = "beget=begetok"
        private const val MAX_CONNECT_BYTES = 5L * 1024 * 1024
        private const val FORM_ACTION = "elementor_pro_forms_send_form"

        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        /** Заголовок страницы /internet/ — hidden-поле referer_title. */
        private const val PAGE_TITLE =
            "Интернет провайдер Видикон г. Рязань. Подключить интернет и телевидение."

        // Форма «Проверка возможности подключения» на странице /internet/.
        private const val CHECK_PAGE_ID = "1745"
        private const val CHECK_FORM_ID = "9eeafa3"
        private const val CHECK_ACCEPT_FIELD = "form_fields[field_d238af7]"

        // Попап «Оставить заявку» (id 1579), открывается кнопкой «Подключить».
        // Hidden post_id формы — документ попапа, queried_id — текущая страница /internet/.
        private const val LEAD_POST_ID = "1579"
        private const val LEAD_FORM_ID = "a33b494"
        private const val LEAD_ACCEPT_FIELD = "form_fields[field_3500ad6]"

        /** Телефонная маска сайта: +7 999 999 99 99. */
        fun formatPhone(input: String): String {
            var digits = input.filter { it.isDigit() }
            // 8-ка или 7 в начале считаются кодом страны.
            if (digits.startsWith("8")) digits = "7" + digits.drop(1)
            if (digits.isNotEmpty() && !digits.startsWith("7")) digits = "7" + digits
            digits = digits.take(11)
            val result = StringBuilder("+7")
            if (digits.length > 1) result.append(' ').append(digits.drop(1).take(3))
            if (digits.length > 4) result.append(' ').append(digits.drop(4).take(3))
            if (digits.length > 7) result.append(' ').append(digits.drop(7).take(2))
            if (digits.length > 9) result.append(' ').append(digits.drop(9).take(2))
            return result.toString()
        }

        /** Полный телефон: 1 знак «+7» плюс 10 цифр. */
        fun isPhoneComplete(phone: String): Boolean =
            phone.filter { it.isDigit() }.length == 11
    }

    // --- Тестируемые парсеры (без сети) ---

    /** Список улиц из ответа action=city: [{"id":"ул …","text":"ул …"}]. */
    internal fun parseStreets(body: String): List<String> = runCatching {
        val root = JsonParser.parseString(body)
        if (!root.isJsonArray) return emptyList()
        root.asJsonArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val text = (obj.get("text") as? JsonPrimitive)?.asString ?: return@mapNotNull null
            text.takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    /** Битый ответ улиц — ошибка, а не пустой список «улиц нет». */
    internal fun streetsBodyIsList(body: String): Boolean = runCatching {
        JsonParser.parseString(body).isJsonArray
    }.getOrDefault(false)

    /** База адресов из HTML страницы: inline-скрипт `const AddressDB = {...}`. */
    internal fun parseAddressDb(html: String): AddressDb? {
        val json = extractAddressDbJson(html) ?: return null
        return parseAddressDbJson(json)
    }

    /** База адресов прямо из JSON (для проверки и для чтения из WebView). */
    internal fun parseAddressDbJson(json: String): AddressDb? = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        val entries = obj.entrySet().mapNotNull { (street, houses) ->
            val list = (houses as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.asString }
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            street to list
        }.toMap()
        if (entries.isEmpty()) null else AddressDb(entries)
    }.getOrNull()

    /**
     * Достаёт JSON объекта AddressDB по балансу скобок. Нежадный regex
     * `\{.*?\}` обрывался на первой `}` внутри вложенного объекта или строки.
     */
    internal fun extractAddressDbJson(html: String): String? {
        val marker = Regex("""const\s+AddressDB\s*=\s*""").find(html) ?: return null
        val start = html.indexOf('{', marker.range.last)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escape = false
        for (index in start until html.length) {
            val ch = html[index]
            if (inString) {
                when {
                    escape -> escape = false
                    ch == '\\' -> escape = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return html.substring(start, index + 1)
                }
            }
        }
        return null
    }

    /** Страница-антибот Beget вместо ответа: cookie ставит скрипт. */
    internal fun isBegetChallenge(body: String): Boolean =
        body.contains("beget", ignoreCase = true) && body.contains("set_cookie", ignoreCase = true)

    /** Поля multipart-запроса «Проверки возможности подключения». */
    internal fun checkFields(
        street: String,
        building: String,
        flat: String,
        name: String,
        phone: String,
        captchaToken: String,
    ): List<Pair<String, String>> = listOf(
        "action" to FORM_ACTION,
        "post_id" to CHECK_PAGE_ID,
        "form_id" to CHECK_FORM_ID,
        "queried_id" to CHECK_PAGE_ID,
        "referer_title" to PAGE_TITLE,
        "form_fields[adress]" to street,
        "form_fields[build]" to building,
        "form_fields[flat]" to flat,
        "form_fields[name]" to name,
        "form_fields[phone_connect]" to phone,
        CHECK_ACCEPT_FIELD to "on",
        "g-recaptcha-response" to captchaToken,
        "referrer" to PAGE_URL,
    )

    /** Поля multipart-запроса попапа «Оставить заявку». */
    internal fun leadFields(
        name: String,
        phone: String,
        captchaToken: String,
    ): List<Pair<String, String>> = listOf(
        "action" to FORM_ACTION,
        "post_id" to LEAD_POST_ID,
        "form_id" to LEAD_FORM_ID,
        "queried_id" to CHECK_PAGE_ID,
        "referer_title" to PAGE_TITLE,
        "form_fields[name]" to name,
        "form_fields[phone]" to phone,
        LEAD_ACCEPT_FIELD to "on",
        "g-recaptcha-response" to captchaToken,
        "referrer" to PAGE_URL,
    )

    /** Разбор ответа Elementor: {"success":bool,"data":{"message":"…"}}. */
    internal fun parseFormResponse(body: String): FormSubmitResult = runCatching {
        val root = JsonParser.parseString(body)
        if (!root.isJsonObject) return FormSubmitResult(false, null)
        val obj = root.asJsonObject
        val success = obj.get("success")?.let { value ->
            runCatching { value.asBoolean }.getOrDefault(false)
        } ?: false
        val message = obj.getAsJsonObject("data")?.get("message")
            ?.let { it as? JsonPrimitive }?.asString
        FormSubmitResult(success, message)
    }.getOrDefault(FormSubmitResult(false, null))

    // --- Сеть ---

    /** Улицы для «Проверки возможности подключения» (список сайта). */
    suspend fun streets(): List<String> {
        val first = postForm(listOf("action" to "city", "data" to ""), urlEncoded = true)
        val body = if (!isBegetChallenge(first)) {
            first
        } else {
            postForm(listOf("action" to "city", "data" to ""), urlEncoded = true, begetCookie = true)
        }
        if (!streetsBodyIsList(body)) {
            throw ConnectException("Не удалось загрузить список улиц")
        }
        return parseStreets(body)
    }

    /** База адресов (улица → дома) со страницы /internet/. */
    suspend fun addressDb(): AddressDb {
        val html = fetchPage()
        if (isBegetChallenge(html)) {
            return parseAddressDb(fetchPage(begetCookie = true))
                ?: throw ConnectException("Адреса временно недоступны")
        }
        return parseAddressDb(html) ?: throw ConnectException("Адреса временно недоступны")
    }

    /** Заявка «Оставить заявку» (кнопка «Подключить» на сайте). */
    suspend fun submitLead(name: String, phone: String, captchaToken: String): FormSubmitResult =
        submitForm(leadFields(name.trim(), phone.trim(), captchaToken))

    /** Заявка «Проверка возможности подключения». */
    suspend fun submitConnectionCheck(
        street: String,
        building: String,
        flat: String,
        name: String,
        phone: String,
        captchaToken: String,
    ): FormSubmitResult = submitForm(
        checkFields(
            street = street.trim(),
            building = building.trim(),
            flat = flat.trim(),
            name = name.trim(),
            phone = phone.trim(),
            captchaToken = captchaToken,
        ),
    )

    private suspend fun submitForm(fields: List<Pair<String, String>>): FormSubmitResult {
        val first = postForm(fields, urlEncoded = false)
        val body = if (isBegetChallenge(first)) {
            postForm(fields, urlEncoded = false, begetCookie = true)
        } else first
        val result = parseFormResponse(body)
        if (!result.success && result.message.isNullOrBlank()) {
            // Ответ не распознался (HTML, сеть): сообщаем об этом честно.
            return FormSubmitResult(false, "Не удалось отправить заявку. Попробуйте позже.")
        }
        return result
    }

    private suspend fun fetchPage(begetCookie: Boolean = false): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(PAGE_URL)
            .header("User-Agent", BROWSER_UA)
            .header("Accept-Language", "ru,en;q=0.8")
            .apply { if (begetCookie) header("Cookie", BEGET_CHALLENGE_COOKIE) }
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.readTextLimited(MAX_CONNECT_BYTES, "Ответ сайта слишком большой").orEmpty()
            // Челендж Beget приходит и с ошибочным кодом: его тело нужно
            // разобрать, чтобы повтор с cookie состоялся.
            if (!response.isSuccessful && !isBegetChallenge(body)) {
                throw ConnectException("Сайт провайдера недоступен (HTTP ${response.code})")
            }
            body
        }
    }

    private suspend fun postForm(
        fields: List<Pair<String, String>>,
        urlEncoded: Boolean,
        begetCookie: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val body = if (urlEncoded) {
            FormBody.Builder().apply {
                fields.forEach { (name, value) -> add(name, value) }
            }.build()
        } else {
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .apply {
                    fields.forEach { (name, value) -> addFormDataPart(name, value) }
                }
                .build()
        }
        val request = Request.Builder()
            .url(AJAX_URL)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", PAGE_URL)
            .apply { if (begetCookie) header("Cookie", BEGET_CHALLENGE_COOKIE) }
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.readTextLimited(MAX_CONNECT_BYTES, "Ответ сайта слишком большой").orEmpty()
            // Челендж Beget приходит и с ошибочным кодом: его тело нужно
            // разобрать, а не превращать в «не удалось отправить».
            if (!response.isSuccessful && !isBegetChallenge(body)) {
                throw ConnectException("Сайт провайдера недоступен (HTTP ${response.code})")
            }
            body
        }
    }
}

/** Запрос форм подключения только на https://vidikon.tv. */
internal fun connectRequestAllowed(scheme: String, host: String): Boolean =
    scheme.equals("https", ignoreCase = true) && host.equals("vidikon.tv", ignoreCase = true)
