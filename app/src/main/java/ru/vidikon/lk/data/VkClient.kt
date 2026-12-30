package ru.vidikon.lk.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.io.StringReader
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Сколько постов стены страница отдаёт за один запрос и разбирает приложение.
 * Одно значение для фоновой сводки и ленты, чтобы их содержимое совпадало.
 */
internal const val VK_WALL_POSTS = 10

/** Диапазон текста поста, который является ссылкой. */
data class VkLink(
    val start: Int,
    val end: Int,
    val url: String,
)

data class VkPost(
    val id: Int?,
    val date: String,
    /** Уже очищенный текст: без служебной разметки ВК и HTML-сущностей. */
    val text: String,
    val links: List<VkLink> = emptyList(),
    val images: List<String> = emptyList(),
)

/**
 * Последние посты сообщества https://vk.ru/vidikontv.
 * vk.com отдаёт их без авторизации в предзагруженном блоке apiPrefetchCache
 * страницы стены /wall-39755887?own=1 — отдельный токен не нужен.
 */
class VkClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            ru.vidikon.lk.demo.DemoMode.intercept(chain.request())
                ?: chain.proceed(chain.request())
        }
        .build()

    private val linkClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            ru.vidikon.lk.demo.DemoMode.intercept(chain.request())
                ?: chain.proceed(chain.request())
        }
        // Редиректы ведём вручную (resolveVkLink): автоматически OkHttp шёл бы
        // по любому адресу, и приложение само делало бы запрос на чужой хост.
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun latestPosts(limit: Int = VK_WALL_POSTS): List<VkPost> = withContext(Dispatchers.IO) {
        val primary = runCatching { loadWallPosts(PAGE_URL, limit) }
        val posts = primary.getOrNull()
        if (posts != null) return@withContext resolveLinks(posts)
        val primaryError = primary.exceptionOrNull()
        if (primaryError is CancellationException) throw primaryError
        val fallback = runCatching { loadWallPosts(FALLBACK_PAGE_URL, limit) }
        val fallbackPosts = fallback.getOrNull()
        if (fallbackPosts != null) return@withContext resolveLinks(fallbackPosts)
        val fallbackError = fallback.exceptionOrNull()
        if (fallbackError is CancellationException) throw fallbackError
        throw primaryError ?: IllegalStateException("ВКонтакте не отдал ленту сообщества.")
    }

    private fun loadWallPosts(url: String, limit: Int): List<VkPost> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "ru,en;q=0.8")
            .get()
            .build()

        val html = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("ВКонтакте вернул ошибку HTTP ${response.code}")
            }
            response.body?.readTextLimited(MAX_VK_BYTES).orEmpty()
        }
        // Разбираем кэш один раз: 200 без стены и капча не должны выглядеть
        // как «новостей нет», а на одной странице маркеры встречаются неоднократно.
        val wall = extractWallResponse(html)
        if (vkPageLooksLikeChallenge(html, wall)) {
            throw IOException("ВКонтакте запросил проверку. Откройте страницу сообщества позже.")
        }
        if (wall == null) {
            throw IOException("ВКонтакте не отдал ленту сообщества.")
        }
        return parseWallPosts(wall, limit)
    }

    internal fun vkWallCachePresent(html: String): Boolean = extractWallResponse(html) != null

    /** Капча или антибот ВК на ответе 200 без apiPrefetchCache. */
    internal fun vkPageLooksLikeChallenge(html: String): Boolean =
        vkPageLooksLikeChallenge(html, extractWallResponse(html))

    private fun vkPageLooksLikeChallenge(html: String, wall: JsonObject?): Boolean {
        if (wall != null || hasCacheMarker(html)) return false
        val lower = html.lowercase()
        return lower.contains("captcha") ||
            lower.contains("challenge") ||
            (lower.contains("login.vk.") && lower.contains("act=login"))
    }

    internal fun parseWallPosts(html: String, limit: Int): List<VkPost> {
        val wall = extractWallResponse(html)
        if (wall == null) {
            // Битый/неполный кэш не должен выглядеть как «новостей нет»,
            // но случайное упоминание apiPrefetchCache в JS-коде — не кэш.
            if (hasCacheMarker(html)) {
                throw IOException("ВКонтакте не отдал ленту сообщества.")
            }
            return emptyList()
        }
        return parseWallPosts(wall, limit)
    }

    private fun parseWallPosts(wall: JsonObject, limit: Int): List<VkPost> {
        val items = wall.get("items") as? JsonArray
            ?: throw IOException("ВКонтакте не отдал ленту сообщества.")
        val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale("ru")).apply {
            timeZone = TimeZone.getTimeZone("Europe/Moscow")
        }

        return items.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            // Один пост с битым типом id/date/width не должен ронять
            // весь список: пропускаем только его.
            runCatching { parsePost(element.asJsonObject, dateFormat) }.getOrNull()
        }
            // Сначала выкидываем битые без текста, потом ограничиваем выдачу:
            // один битый пост в начале съедал бы пост из списка.
            .take(limit)
    }

    private fun extractWallResponse(html: String): JsonObject? {
        var from = 0
        while (from < html.length) {
            val markerIndex = html.indexOf("apiPrefetchCache", from)
            if (markerIndex < 0) return null
            val arrayStart = indexOfArrayStart(html, markerIndex + "apiPrefetchCache".length)
            if (arrayStart >= 0) {
                val cache = parseJsonArrayAt(html, arrayStart)
                val wall = cache?.firstNotNullOfOrNull { element ->
                    val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@firstNotNullOfOrNull null
                    val method = obj.get("method")?.takeIf { it.isJsonPrimitive }?.asString
                    if (method == "wall.get") obj.get("response") as? JsonObject else null
                }
                if (wall?.get("items") is JsonArray) return wall
            }
            from = markerIndex + "apiPrefetchCache".length
        }
        return null
    }

    /** Ключ или присваивание кэша ("apiPrefetchCache":… / apiPrefetchCache = …), а не упоминание в JS. */
    private fun hasCacheMarker(html: String): Boolean {
        var from = 0
        val marker = "apiPrefetchCache"
        while (from < html.length) {
            val markerIndex = html.indexOf(marker, from)
            if (markerIndex < 0) return false
            var i = markerIndex + marker.length
            while (i < html.length && html[i].isWhitespace()) i++
            if (i < html.length && html[i] == '"') {
                i++
                while (i < html.length && html[i].isWhitespace()) i++
            }
            if (i < html.length && (html[i] == ':' || html[i] == '=')) return true
            from = markerIndex + marker.length
        }
        return false
    }

    private fun indexOfArrayStart(html: String, afterMarker: Int): Int {
        var i = afterMarker
        while (i < html.length && html[i].isWhitespace()) i++
        if (i >= html.length) return -1
        val separator = html[i]
        // Object form: "apiPrefetchCache":[...] or assignment form: apiPrefetchCache = [...]
        if (separator == '"') {
            i++
            while (i < html.length && html[i].isWhitespace()) i++
            if (i >= html.length) return -1
        }
        val sep = html[i]
        if (sep != ':' && sep != '=') return -1
        i++
        while (i < html.length && html[i].isWhitespace()) i++
        if (i >= html.length || html[i] != '[') return -1
        return i
    }

    private fun parseJsonArrayAt(html: String, start: Int): JsonArray? = runCatching {
        val reader = JsonReader(StringReader(html.substring(start))).apply { isLenient = true }
        JsonParser.parseReader(reader).asJsonArray
    }.getOrNull()

    private fun parsePost(post: JsonObject, dateFormat: SimpleDateFormat): VkPost? {
        val raw = post.get("text")
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.trim()
            .orEmpty()
        if (raw.isEmpty()) return null

        val decoded = Parser.unescapeEntities(raw, false).trim()
        val (text, links) = buildText(tokenize(decoded))
        // После вырезания служебной разметки текст может оказаться пустым —
        // такие посты не показываем, как и изначально пустые.
        if (text.isBlank()) return null

        val seconds = post.get("date")
            ?.takeIf { it.isJsonPrimitive }
            ?.asLong
            ?: 0L
        return VkPost(
            id = post.get("id")
                ?.takeIf { it.isJsonPrimitive }
                ?.asInt,
            date = if (seconds > 0) dateFormat.format(Date(seconds * 1000)) else "",
            text = text,
            links = links,
            images = extractImages(post),
        )
    }

    /**
     * Короткие ссылки vk.cc и промежуточные away-адреса заменяем на конечный
     * адрес: и в тексте, и в самом переходе. Обычные https-адреса трогать
     * не нужно.
     */
    suspend fun resolveLinks(posts: List<VkPost>): List<VkPost> = withContext(Dispatchers.IO) {
        val targets = posts.flatMap { post -> post.links.map { it.url } }
            .distinct()
            .filter(::needsResolution)
            .take(20)
        if (targets.isEmpty()) return@withContext posts

        val resolved = targets.map { url ->
            async {
                url to try {
                    resolveVkLink(url)
                } catch (exception: CancellationException) {
                    // Отмена ленты не должна ждать все ссылки.
                    throw exception
                } catch (exception: Exception) {
                    url
                }
            }
        }.awaitAll()
            // Неудачно раскрытые ссылки (осталась исходная короткая) не переписываем:
            // подпись автора поста должна сохраниться, переход и так ведёт на vk.cc.
            .filter { (original, target) -> target != original }
            .toMap()

        applyResolvedLinks(posts, resolved)
    }

    /**
     * Переписывает только раскрытые ссылки. Подпись обычной ссылки или упоминания
     * («Видикон», «Подписаться») сохраняется: заменять её голым адресом нужно
     * лишь у коротких ссылок ВК, где иначе непонятно, куда ведёт переход.
     */
    internal fun applyResolvedLinks(
        posts: List<VkPost>,
        resolved: Map<String, String>,
    ): List<VkPost> = posts.map { post ->
        val builder = StringBuilder()
        val links = mutableListOf<VkLink>()
        var cursor = 0
        post.links.sortedBy { it.start }.forEach { link ->
            if (link.start < cursor) return@forEach
            if (link.start > cursor) builder.append(post.text, cursor, link.start)
            val finalUrl = resolved[link.url]
            val label = if (finalUrl != null) {
                displayUrl(finalUrl)
            } else {
                post.text.substring(link.start, link.end)
            }
            val start = builder.length
            builder.append(label)
            links += VkLink(start, builder.length, finalUrl ?: link.url)
            cursor = link.end
        }
        if (cursor < post.text.length) builder.append(post.text, cursor, post.text.length)
        post.copy(text = builder.toString(), links = links)
    }

    /**
     * Раскрывает короткую/промежуточную ссылку ВК до конечного адреса.
     * Ссылки вида «away.php?to=…» уже несут финальный адрес в параметре —
     * они разворачиваются без запросов. Для остальных редиректы ведём
     * вручную и только по хостам ВК: как только переход уводит на другой
     * хост, этот адрес и есть конечная ссылка — возвращаем её, не
     * запрашивая чужую страницу. Финальный адрес подставляется и в текст,
     * и в переход, поэтому ссылка открывается сразу.
     */
    private fun resolveVkLink(url: String): String {
        val deadline = System.currentTimeMillis() + LINK_TIMEOUT_MS
        var current = url
        repeat(MAX_REDIRECT_HOPS) {
            current.toHttpUrlOrNull()?.let { parsed ->
                awayTargetFromUrl(parsed)?.let { return it }
            }
            if (System.currentTimeMillis() >= deadline) return current
            linkClient.newCall(Request.Builder().url(current).get().build()).execute().use { response ->
                val target = redirectTarget(response)
                if (target == null) {
                    return fallbackResolvedTarget(response, original = url)
                }
                // Первый переход на чужой хост — конечная ссылка.
                if (!isVkHost(target.toHttpUrlOrNull()?.host.orEmpty())) {
                    return target
                }
                current = target
            }
        }
        return current
    }

    /** Куда ведёт редирект; null — ответ не редирект (или адрес нераспознан). */
    internal fun redirectTarget(response: Response): String? {
        if (response.code !in 300..399) return null
        val location = response.header("Location")?.trim().orEmpty()
        if (location.isEmpty()) return null
        // resolve() поддерживает и относительные адреса, и «//host/path»,
        // и возвращает null для схем вне http/https.
        return response.request.url.resolve(location)?.toString()
    }

    /**
     * Конечный адрес из параметра «to» самого away-адреса. Лента ВК кладёт
     * финальную ссылку прямо в away-URL: её можно показать без запроса.
     * Ограничение путём /away.php не даёт вытаскивать «to» из обычных
     * страниц ВК, где этот параметр ничего не значит.
     */
    internal fun awayTargetFromUrl(url: HttpUrl): String? {
        if (!url.encodedPath.contains("/away.php")) return null
        val to = url.queryParameter("to") ?: return null
        return to.takeIf { isHttpUrl(it) }
    }

    /**
     * Выбирает конечный адрес после HTTP-запроса. Если редирект не распознан,
     * а итоговый URL всё ещё промежуточный (away.vk.* / away.php), возвращаем
     * исходный короткий адрес: браузер откроет его корректно, а показывать
     * пользователю away.vk.ru нельзя.
     */
    internal fun fallbackResolvedTarget(response: Response, original: String): String =
        extractRedirectTarget(response)?.takeUnless(::needsResolution)
            ?: response.request.url.toString().takeUnless(::needsResolution)
            ?: original

    /**
     * vk.cc уходит на away.vk.ru, а тот делает редирект уже JavaScript-ом:
     * HTTP-адрес остаётся внутренним, поэтому читаем целевой адрес из страницы.
     * Разбираем фрагмент как HTML: jsoup сам декодирует сущности в атрибутах,
     * поэтому «&amp;» в конечном адресе не останется.
     */
    internal fun extractRedirectTarget(response: Response): String? {
        // Для away-страницы нужен только небольшой фрагмент с адресом:
        // не вычитываем в память весь ответ.
        val body = runCatching { response.peekBody(16_000).string() }
            .getOrDefault("")
            .take(16_000)
        val document = runCatching { Jsoup.parse(body) }.getOrNull()
        if (document != null) {
            // Скрытое поле «redir» — основной способ VK передать конечный адрес.
            val input = document.select("input[id]").firstOrNull {
                it.attr("id").equals("redir", ignoreCase = true)
            }?.attr("value")?.trim()
            if (!input.isNullOrEmpty() && isHttpUrl(input)) return input

            // Meta refresh: «5; url=https://…» или «0; URL='https://…'».
            document.select("meta[http-equiv]").firstOrNull {
                it.attr("http-equiv").equals("refresh", ignoreCase = true)
            }?.attr("content")?.let { content ->
                val candidate = Regex("""(?i)url\s*=\s*(.+)$""").find(content)
                    ?.groupValues?.get(1)
                    ?.trim()
                    ?.trimEnd(';')
                    ?.trim()
                    ?.trim('\'', '"')
                    ?.trim()
                if (!candidate.isNullOrEmpty() && isHttpUrl(candidate)) return candidate
            }
        }

        // На случай, если away всё же отдал обычный 301/302 — берём параметр to.
        // Редиректы выполняются вручную, поэтому цепочка priorResponse всегда
        // одношаговая: достаточно текущего запроса.
        val to = response.request.url.queryParameter("to")
        if (!to.isNullOrBlank() && isHttpUrl(to)) return to
        return null
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", true) || value.startsWith("https://", true)

    /**
     * Разрешать редирект нужно только для коротких и промежуточных ссылок ВК.
     * Обычные страницы vk.com никуда не ведут, и запрашивать их незачем:
     * лента обновляется часто, а каждый такой запрос — лишняя нагрузка.
     */
    internal fun needsResolution(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        val host = parsed.host.lowercase(Locale.ROOT)
        // Раскрываем только ссылки ВК. Иначе текст новости с чужим
        // «/away.php» заставлял бы приложение ходить на произвольный хост.
        if (!isVkHost(host)) return false
        return host == "vk.cc" ||
            host == AWAY_VK_COM || host == AWAY_VK_RU ||
            parsed.encodedPath.contains("/away.php")
    }

    private data class Token(val text: String, val url: String?)

    private fun tokenize(raw: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var cursor = 0
        MARKUP.findAll(raw).forEach { match ->
            if (match.range.first > cursor) {
                tokens += Token(raw.substring(cursor, match.range.first), null)
            }
            val token = when {
                match.groupValues[1].isNotEmpty() ->
                    Token(match.groupValues[2], normalizeUrl(match.groupValues[1]))
                match.groupValues[3].isNotEmpty() ->
                    Token(match.groupValues[4], normalizeUrl(match.groupValues[3]))
                match.groupValues[5].isNotEmpty() ->
                    Token(match.groupValues[5], null)
                match.groupValues[7].isNotEmpty() ->
                    Token(match.groupValues[8], "https://vk.com/${match.groupValues[7]}")
                else ->
                    Token(match.groupValues[6], normalizeUrl(match.groupValues[6]))
            }
            tokens += token
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) tokens += Token(raw.substring(cursor), null)
        return tokens
    }

    private fun buildText(tokens: List<Token>): Pair<String, List<VkLink>> {
        val text = StringBuilder()
        val links = mutableListOf<VkLink>()
        tokens.forEach { token ->
            val start = text.length
            text.append(token.text)
            if (!token.url.isNullOrBlank() && token.text.isNotBlank()) {
                links += VkLink(start, text.length, token.url)
            }
        }
        return text.toString() to links
    }

    private fun normalizeUrl(value: String): String {
        val raw = value.trim()
        return when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) ->
                raw.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
            raw.contains('.') -> "https://$raw"
            else -> "https://vk.com/$raw"
        }
    }

    /** Показываем адрес без query/fragment — так он выглядит как обычная ссылка. */
    private fun displayUrl(url: String): String = runCatching {
        val parsed = URL(url)
        val base = "${parsed.host}${parsed.path}".trimEnd('/')
        base.takeIf { it.isNotBlank() } ?: url
    }.getOrDefault(url)

    private fun extractImages(post: JsonObject): List<String> {
        val attachments = post.get("attachments") as? JsonArray ?: return emptyList()
        return attachments.mapNotNull { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            if (item.get("type")?.takeIf { it.isJsonPrimitive }?.asString != "photo") {
                return@mapNotNull null
            }
            val photo = item.get("photo") as? JsonObject ?: return@mapNotNull null
            val sizes = photo.get("sizes") as? JsonArray ?: return@mapNotNull null
            val candidates = sizes.mapNotNull { sizeElement ->
                val size = sizeElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val url = size.get("url")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val width = size.get("width")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                val height = size.get("height")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                url to width * height
            }
            candidates.filter { it.second in 1..1_600_000 }
                .maxByOrNull { it.second }?.first
                ?: candidates.minByOrNull { it.second }?.first
        }
    }

    private fun ResponseBody.readTextLimited(maxBytes: Long): String =
        readTextLimited(maxBytes, "Ответ ВКонтакте слишком большой")

    private companion object {
        const val MAX_VK_BYTES = 8L * 1024 * 1024
        const val PAGE_URL = "https://vk.com/wall-39755887?own=1"
        const val FALLBACK_PAGE_URL = "https://vk.ru/wall-39755887?own=1"
        const val AWAY_VK_COM = "away.vk.com"
        const val AWAY_VK_RU = "away.vk.ru"

        /** Границы ручной цепочки редиректов одной ссылки. */
        const val MAX_REDIRECT_HOPS = 10
        const val LINK_TIMEOUT_MS = 15_000L

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/125.0 Safari/537.36"

        /**
         * Точные хосты ВК: «away.vk.example.com» больше не проходит фильтр
         * только из-за общего префикса. vkontakte.ru — прежний домен ВК,
         * сегодня от него приходят away-ссылки в ленте.
         */
        fun isVkHost(host: String): Boolean {
            val clean = host.lowercase(Locale.ROOT)
            return clean == "vk.cc" || clean == "vk.com" || clean == "vk.ru" ||
                clean == "vkontakte.ru" ||
                clean.endsWith(".vk.com") || clean.endsWith(".vk.ru") ||
                clean.endsWith(".vkontakte.ru")
        }

        val MARKUP = Regex(
            listOf(
                """\[#alias\|([^\]|]+)\|([^\]]+)\]""",
                """\[(https?://[^\]|]+)\|([^\]]+)\]""",
                """\[#[a-z]+\d+\|([^\]]+)\]""",
                """(https?://[^\s\[\]|]+)""",
                """\[((?:id|club|public|user)\d+)\|([^\]]+)\]""",
            ).joinToString("|"),
            RegexOption.IGNORE_CASE,
        )
    }
}
