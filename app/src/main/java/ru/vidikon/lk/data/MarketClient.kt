package ru.vidikon.lk.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** Ошибка каталога VK: message уже по-русски и показывается в UI напрямую. */
class MarketException(message: String) : Exception(message)

/** Подборка (категория) каталога: «Интернет + ТВ», «Интернет», «Кабельное ТВ». */
data class MarketAlbum(
    val id: String,
    val title: String,
    val productCount: Int,
    val coverUrl: String?,
)

/** Тариф из каталога: фото, название, цена, полное описание. */
data class MarketProduct(
    val id: String,
    val title: String,
    val price: String?,
    val description: String?,
    val imageUrl: String?,
)

/**
 * Каталог товаров сообщества «Видикон» в VK (market-39755887).
 *
 * Работает без входа в VK: GET маркет-страницы отдаёт HTML с анонимным
 * API-токеном (anonym.<JWT>), им подписываются вызовы web.api.vk.ru
 * market.getAlbums / market.get. Данные всегда берутся из VK заново:
 * что выложено в маркете, то и видит приложение.
 */
class MarketClient(
    // Общий предел операции: без него зависший VK держит экран каталога вечно.
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        // Редирект не выполняем сами: каталог ходит только на известные https-хосты VK.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            ru.vidikon.lk.demo.DemoMode.intercept(chain.request())
                ?: chain.proceed(chain.request())
        }
        .addInterceptor { chain ->
            val url = chain.request().url
            if (!marketRequestAllowed(url.scheme, url.host)) {
                throw MarketException("Каталог услуг открыт по небезопасному адресу")
            }
            chain.proceed(chain.request())
        }
        .build(),
) {
    companion object {
        const val OWNER_ID = "-39755887"
        private const val MARKET_URL = "https://vk.ru/market-39755887"
        private const val API_URL = "https://web.api.vk.ru/method/"
        private const val API_VERSION = "5.291"
        private const val CLIENT_ID = "6287487"

        /** Размер страницы VK API и предел страниц: каталог не грузится вечно. */
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 10

        /** VK отдаёт токен и каталог только «браузерному» клиенту. */
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"
        private const val MAX_MARKET_BYTES = 5L * 1024 * 1024
    }

    /** Токен ищем строго в конфиге страницы, а не где попало в HTML. */
    private val tokenRegex = Regex("\"access_token\":\\s*\"(anonym\\.[A-Za-z0-9_\\-.]+)\"")

    @Volatile
    private var cachedToken: String? = null

    // --- Тестируемые парсеры (без сети) ---

    /** Токен из HTML маркет-страницы; null — страница не отдала конфиг. */
    internal fun parseAnonymousToken(html: String): String? =
        tokenRegex.find(html)?.groupValues?.getOrNull(1)

    /** Разбор ответа market.getAlbums: id, название, число товаров, обложка. */
    internal fun parseAlbums(body: String): List<MarketAlbum> {
        val items = responseItems(body) ?: return emptyList()
        return items.mapNotNull { item ->
            val obj = item.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: return@mapNotNull null
            MarketAlbum(
                id = id,
                title = obj.string("title").orEmpty(),
                productCount = obj.int("count") ?: 0,
                coverUrl = bestImageUrl(obj.obj("photo")?.array("sizes")),
            )
        }
    }

    /** Разбор ответа market.get: фото, название, цена, описание товара. */
    internal fun parseProducts(body: String): List<MarketProduct> {
        val items = responseItems(body) ?: return emptyList()
        return items.mapNotNull { item ->
            val obj = item.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = obj.string("id") ?: return@mapNotNull null
            MarketProduct(
                id = id,
                title = obj.string("title").orEmpty(),
                price = obj.obj("price")?.string("text"),
                description = obj.string("description"),
                imageUrl = productImageUrl(obj),
            )
        }
    }

    /** URL самого крупного подходящего изображения из списка размеров VK. */
    internal fun bestImageUrl(sizes: JsonArray?): String? {
        if (sizes == null) return null
        var bestWidth = -1
        var bestUrl: String? = null
        for (element in sizes) {
            val obj = element.asJsonObjectOrNull() ?: continue
            val url = obj.string("url") ?: continue
            val width = obj.int("width") ?: 0
            if (width > bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
    }

    /** У товара картинка лежит в thumb (плоский список размеров) или thumbs. */
    internal fun productImageUrl(item: JsonObject): String? {
        bestImageUrl(item.array("thumb"))?.let { return it }
        val nested = item.array("thumbs") ?: return null
        for (element in nested) {
            (element as? JsonArray)?.let { bestImageUrl(it) }?.let { return it }
        }
        return null
    }

    /** 200-страница HTML вместо JSON каталога. */
    internal fun looksLikeHtml(body: String): Boolean {
        val trimmed = body.trimStart()
        return trimmed.startsWith("<") || trimmed.contains("<html", ignoreCase = true)
    }

    /** items из ответа VK; JSON с error или мусор даёт null. */
    private fun responseItems(body: String): JsonArray? = runCatching {
        val root = JsonParser.parseString(body)
        if (!root.isJsonObject) return null
        val response = root.asJsonObject.getAsJsonObject("response") ?: return null
        response.getAsJsonArray("items")
    }.getOrNull()

    // --- Сеть ---

    /**
     * Подборки каталога. VK отдаёт их страницами: раньше с count=20 всё
     * сверх двадцати подборок молча обрезалось.
     */
    suspend fun albums(): List<MarketAlbum> {
        val result = mutableListOf<MarketAlbum>()
        var offset = 0
        repeat(MAX_PAGES) {
            val body = callMethod(
                "market.getAlbums",
                mapOf(
                    "owner_id" to OWNER_ID,
                    "count" to PAGE_SIZE.toString(),
                    "offset" to offset.toString(),
                ),
            )
            if (responseItems(body) == null) {
                throw MarketException("Каталог услуг временно недоступен")
            }
            val page = parseAlbums(body)
            result += page
            val rawCount = responseItems(body)?.size() ?: 0
            if (rawCount < PAGE_SIZE) return result.distinctBy { it.id }
            offset += PAGE_SIZE
        }
        return result.distinctBy { it.id }
    }

    /** Товары одной подборки (тоже постранично). */
    suspend fun products(albumId: String): List<MarketProduct> {
        val result = mutableListOf<MarketProduct>()
        var offset = 0
        repeat(MAX_PAGES) {
            val body = callMethod(
                "market.get",
                mapOf(
                    "owner_id" to OWNER_ID,
                    "album_id" to albumId,
                    "count" to PAGE_SIZE.toString(),
                    "offset" to offset.toString(),
                    "fields" to "thumbs",
                ),
            )
            if (responseItems(body) == null) {
                throw MarketException("Каталог услуг временно недоступен")
            }
            val page = parseProducts(body)
            result += page
            val rawCount = responseItems(body)?.size() ?: 0
            if (rawCount < PAGE_SIZE) return result.distinctBy { it.id }
            offset += PAGE_SIZE
        }
        return result.distinctBy { it.id }
    }

    private suspend fun callMethod(method: String, params: Map<String, String>): String {
        val first = apiCall(method, params, anonymousToken())
        if (!isVkError(first)) return first
        // Токен мог устареть: обновляем и пробуем ещё раз.
        cachedToken = null
        val second = apiCall(method, params, anonymousToken())
        if (isVkError(second)) throw MarketException("Каталог услуг временно недоступен")
        return second
    }

    private suspend fun anonymousToken(): String {
        cachedToken?.let { return it }
        val html = fetchMarketPage()
        val token = parseAnonymousToken(html)
            ?: throw MarketException("Каталог услуг недоступен")
        cachedToken = token
        return token
    }

    private suspend fun fetchMarketPage(): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(MARKET_URL)
            .header("User-Agent", BROWSER_UA)
            .header("Accept-Language", "ru,en;q=0.8")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw MarketException("Каталог услуг недоступен")
            response.body?.readTextLimited(MAX_MARKET_BYTES, "Ответ каталога слишком большой").orEmpty()
        }
    }

    private suspend fun apiCall(
        method: String,
        params: Map<String, String>,
        token: String,
    ): String = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply {
            params.forEach { (name, value) -> add(name, value) }
            add("access_token", token)
            add("v", API_VERSION)
            add("client_id", CLIENT_ID)
            add("vk_platform", "web2")
        }.build()
        val request = Request.Builder()
            .url(API_URL + method)
            .header("User-Agent", BROWSER_UA)
            .header("Origin", "https://vk.ru")
            .header("Referer", MARKET_URL)
            .post(form)
            .build()
        http.newCall(request).execute().use { response ->
            // Ошибку сервера нельзя выдавать за пустой каталог: иначе экран
            // покажет «ничего нет» вместо причины.
            if (!response.isSuccessful) throw MarketException("Каталог услуг временно недоступен")
            val body = response.body?.readTextLimited(MAX_MARKET_BYTES, "Ответ каталога слишком большой").orEmpty()
            // 200 с HTML вместо JSON — не пустой каталог, а сбой или заглушка VK.
            if (looksLikeHtml(body)) throw MarketException("Каталог услуг временно недоступен")
            body
        }
    }

    private fun isVkError(body: String): Boolean = runCatching {
        val root = JsonParser.parseString(body)
        root.isJsonObject && root.asJsonObject.has("error")
    }.getOrDefault(false)
}

/** Каталог ходит только на https vk.ru и web.api.vk.ru. */
internal fun marketRequestAllowed(scheme: String, host: String): Boolean =
    scheme.equals("https", ignoreCase = true) &&
        (host.equals("vk.ru", ignoreCase = true) || host.equals("web.api.vk.ru", ignoreCase = true))

// --- Хелперы разбора JSON (небросающие, как в остальном проекте) ---

private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
    if (isJsonObject) asJsonObject else null

private fun JsonObject.obj(name: String): JsonObject? =
    get(name).asJsonObjectOrNull()

private fun JsonObject.array(name: String): JsonArray? =
    (get(name) as? JsonArray)

private fun JsonObject.string(name: String): String? =
    (get(name) as? JsonPrimitive)?.asString

private fun JsonObject.int(name: String): Int? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isNumber }?.asInt
