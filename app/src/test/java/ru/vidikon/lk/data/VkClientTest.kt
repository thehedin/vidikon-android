package ru.vidikon.lk.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class VkClientTest {
    @Test
    fun parsesLastFivePosts() {
        val html = TestFixtures.read("section_vk_wall.html")
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 5) { "Ожидалось 5 постов, получено ${posts.size}" }
        check(posts.all { it.text.isNotBlank() }) { "Пустой текст поста" }
        check(posts.all { it.date.matches(Regex("\\d{2}\\.\\d{2}\\.\\d{4}")) }) {
            "Не распарсены даты постов"
        }
        check(posts.all { !it.text.contains("[#alias") }) {
            "В тексте осталась служебная разметка ВК"
        }
        check(posts.all { !it.text.contains("&#") }) {
            "В тексте остались HTML-сущности"
        }
        check(posts.any { it.links.isNotEmpty() }) { "Ссылки не распознаны" }
        check(posts.any { it.images.isNotEmpty() }) { "Картинки не распознаны" }
    }

    @Test
    fun extractsFinalUrlFromAwayPage() {
        val html = """<input id="redir" type="hidden" value="https://t.me/vidikontv_bot" />"""
        val response = fakeResponse("https://away.vk.ru/away.php?rh=test", html)
        val target = VkClient().extractRedirectTarget(response)
        check(target == "https://t.me/vidikontv_bot") {
            "Не распознан конечный адрес: $target"
        }
    }

    @Test
    fun decodesHtmlEntitiesInRedirectTarget() {
        val html = """<input id="redir" type="hidden" value="https://t.me/bot?a=1&amp;b=2" />"""
        val response = fakeResponse("https://away.vk.ru/away.php?rh=test", html)
        val target = VkClient().extractRedirectTarget(response)
        check(target == "https://t.me/bot?a=1&b=2") {
            "HTML-сущности должны декодироваться: $target"
        }
    }

    @Test
    fun extractsFinalUrlFromRedirectQuery() {
        val response = fakeResponse(
            "https://vk.ru/away.php?cc_key=csmXHY&to=https%3A%2F%2Fmax.ru%2Fid6231037545_bot",
            "",
        )
        val target = VkClient().extractRedirectTarget(response)
        check(target == "https://max.ru/id6231037545_bot") {
            "Не распознан адрес из параметра to: $target"
        }
    }

    @Test
    fun extractsFinalUrlFromMetaRefresh() {
        val html = """<meta http-equiv="refresh" content="0; url='https://t.me/bot?a=1&amp;b=2'">"""
        val response = fakeResponse("https://away.vk.ru/away.php?rh=test", html)
        val target = VkClient().extractRedirectTarget(response)
        check(target == "https://t.me/bot?a=1&b=2") {
            "Meta refresh должен распознаваться: $target"
        }
    }

    @Test
    fun manualRedirectsStopAtFirstForeignHost() {
        val client = VkClient()
        // Промежуточный хоп внутри ВК: редирект продолжается.
        val hop = fakeRedirect("https://vk.cc/csmXHY", "https://away.vk.ru/away.php?rh=1")
        check(client.redirectTarget(hop) == "https://away.vk.ru/away.php?rh=1") {
            "Хоп внутри ВК должен продолжать цепочку"
        }
        // Переход на чужой хост — это и есть конечная ссылка.
        val foreign = fakeRedirect("https://away.vk.ru/away.php", "https://t.me/vidikontv_bot")
        check(client.redirectTarget(foreign) == "https://t.me/vidikontv_bot") {
            "Чужой хост должен быть конечной ссылкой"
        }
        // Относительный адрес разворачивается от текущего.
        val relative = fakeRedirect("https://vk.cc/abc", "/away.php?rh=2")
        check(client.redirectTarget(relative) == "https://vk.cc/away.php?rh=2") {
            "Относительный Location должен разворачиваться"
        }
        // Обычный 200-ответ — не редирект.
        check(client.redirectTarget(fakeResponse("https://vk.com/feed", "")) == null)
    }

    @Test
    fun resolvesOnlyRedirectLinks() {
        val client = VkClient()
        // Короткие и промежуточные ссылки нужно раскрывать до конечного адреса.
        check(client.needsResolution("https://vk.cc/abc123"))
        check(client.needsResolution("https://away.vk.ru/away.php?rh=test"))
        check(client.needsResolution("https://vk.com/away.php?to=https%3A%2F%2Ft.me"))
        check(client.needsResolution("https://m.vk.com/away.php?to=x"))
        // vkontakte.ru — прежний домен ВК: от него приходят away-ссылки ленты.
        check(client.needsResolution("https://vkontakte.ru/away.php?cc_key=x&to=https%3A%2F%2Ft.me"))
        // Обычные страницы и внешние адреса запрашивать незачем.
        check(!client.needsResolution("https://vk.com/vidikontv"))
        check(!client.needsResolution("https://vk.com/wall-123_456"))
        check(!client.needsResolution("https://vkontakte.ru/vidikontv"))
        check(!client.needsResolution("https://t.me/vidikontv_bot"))
        // Похожий по префиксу, но чужой хост: раскрывать его нельзя.
        check(!client.needsResolution("https://away.vk.example.com/away.php?rh=test"))
        check(!client.needsResolution("https://notvk.com/away.php?to=x"))
    }

    @Test
    fun awayLinkTargetComesFromItsOwnParameter() {
        val client = VkClient()
        val url = "https://vkontakte.ru/away.php?cc_key=csmXHY&to=https%3A%2F%2Ft.me%2Fvidikontv_bot"
            .toHttpUrlOrNull()!!
        check(client.awayTargetFromUrl(url) == "https://t.me/vidikontv_bot") {
            "Финальный адрес должен браться из параметра to"
        }
        // Параметр «to» вне away-адреса ничего не значит.
        val plain = "https://vkontakte.ru/feed?to=https%3A%2F%2Ft.me".toHttpUrlOrNull()!!
        check(client.awayTargetFromUrl(plain) == null)
        // Некорректный «to» не становится ссылкой.
        val broken = "https://vkontakte.ru/away.php?to=javascript%3Aalert(1)".toHttpUrlOrNull()!!
        check(client.awayTargetFromUrl(broken) == null)
    }

    @Test
    fun stripsMentionMarkupAndLinksIt() {
        val html = """
            {"apiPrefetchCache":[{"method":"wall.get","response":{"items":[
              {"id":1,"date":1764000000,"text":"Привет, [club123|Видикон] и [id42|Иван]!"}
            ]}}]}
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 1) { "Ожидался 1 пост, получено ${posts.size}" }
        val post = posts.first()
        check(post.text == "Привет, Видикон и Иван!") {
            "В тексте осталась разметка упоминаний: ${post.text}"
        }
        check(post.links.any { it.url == "https://vk.com/club123" }) {
            "Упоминание сообщества не стало ссылкой: ${post.links}"
        }
        check(post.links.any { it.url == "https://vk.com/id42" }) {
            "Упоминание пользователя не стало ссылкой: ${post.links}"
        }
    }

    @Test
    fun keepsCaptionsOfRegularLinksAndMentions() {
        val client = VkClient()
        val post = VkPost(
            id = 7,
            date = "01.01.2026",
            text = "Сайт и Видикон и короткая",
            links = listOf(
                VkLink(0, 4, "https://example.com/page"),
                VkLink(7, 14, "https://vk.com/club123"),
                VkLink(17, 25, "https://vk.cc/abc123"),
            ),
        )
        val result = client.applyResolvedLinks(
            posts = listOf(post),
            resolved = mapOf("https://vk.cc/abc123" to "https://t.me/vidikontv_bot?x=1"),
        ).single()

        check(result.text == "Сайт и Видикон и t.me/vidikontv_bot") {
            "Подписи обычных ссылок и упоминаний должны сохраняться: ${result.text}"
        }
        check(result.links[0].url == "https://example.com/page")
        check(result.links[1].url == "https://vk.com/club123")
        check(result.links[2].url == "https://t.me/vidikontv_bot?x=1") {
            "Короткая ссылка должна вести на конечный адрес: ${result.links[2].url}"
        }
        check(result.text.substring(result.links[2].start, result.links[2].end) == "t.me/vidikontv_bot")
    }

    @Test
    fun fallsBackToOriginalWhenAwayTargetIsUnknown() {
        val client = VkClient()
        // away.vk.ru не отдал распознаваемого редиректа — промежуточный адрес
        // показывать нельзя, остаётся исходная короткая ссылка.
        val response = fakeResponse("https://away.vk.ru/away.php?rh=unknown", "")
        check(
            client.fallbackResolvedTarget(response, "https://vk.cc/abc123") ==
                "https://vk.cc/abc123",
        ) {
            "Промежуточный away.vk.ru не должен попадать в ссылку"
        }
    }

    @Test
    fun keepsFinalUrlWhenRedirectAlreadyResolved() {
        val client = VkClient()
        val response = fakeResponse("https://t.me/vidikontv_bot", "")
        check(
            client.fallbackResolvedTarget(response, "https://vk.cc/abc123") ==
                "https://t.me/vidikontv_bot",
        ) {
            "Конечный адрес должен сохраняться"
        }
    }

    @Test
    fun preferRedirectTargetOverOriginal() {
        val client = VkClient()
        val html = """<input id="redir" type="hidden" value="https://max.ru/id6231037545_bot" />"""
        val response = fakeResponse("https://away.vk.ru/away.php?rh=test", html)
        check(
            client.fallbackResolvedTarget(response, "https://vk.cc/abc123") ==
                "https://max.ru/id6231037545_bot",
        ) {
            "Распознанный конечный адрес должен иметь приоритет"
        }
    }

    @Test
    fun ignoresIntermediateRedirectFromAwayPage() {
        val client = VkClient()
        // Страница away иногда сама указывает на промежуточный away-адрес.
        val html = """<input id="redir" type="hidden" value="https://away.vk.ru/away.php?x=1" />"""
        val response = fakeResponse("https://away.vk.ru/away.php?rh=test", html)
        check(
            client.fallbackResolvedTarget(response, "https://vk.cc/abc123") ==
                "https://vk.cc/abc123",
        ) {
            "Промежуточный away-адрес не должен становиться конечной ссылкой"
        }
    }

    @Test
    fun skipsTextlessPostsBeforeApplyingLimit() {
        val html = """
            {"apiPrefetchCache":[{"method":"wall.get","response":{"items":[
              {"id":3,"date":1764000300,"text":"Свежий пост"},
              {"id":2,"date":1764000200,"text":""},
              {"id":1,"date":1764000100,"text":"Старый пост"}
            ]}}]}
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 2)
        check(posts.map { it.id } == listOf(3, 1)) {
            "Пустой пост не должен занимать место в выдаче: ${posts.map { it.id }}"
        }
    }

    @Test
    fun survivesNullAttachmentsAndSizes() {
        val html = """
            {"apiPrefetchCache":[{"method":"wall.get","response":{"items":[
              {"id":1,"date":1764000000,"text":"Пост с вложением","attachments":null},
              {"id":2,"date":1764000100,"text":"Фото","attachments":[
                {"type":"photo","photo":{"sizes":null}},
                {"type":"photo","photo":null}
              ]}
            ]}}]}
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 2) { "Вложения не должны ронять разбор: ${posts.size}" }
        check(posts.all { it.images.isEmpty() })
    }

    @Test
    fun parsesWallPageFromVkRuAssignmentFormat() {
        val html = """
            <script>
            window.cur.apiPrefetchCache = [
              {"method":"groups.getWallTabs","response":{"tabs":[]}},
              {"method":"wall.get","response":{"items":[
                {"id":18888,"date":1798445460,"text":"Новые адреса","attachments":[]}
              ]}}
            ];
            </script>
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 1 && posts.first().id == 18888) {
            "Ожидался один пост из vk.ru формата: ${'$'}{posts.map { it.id }}"
        }
        check(VkClient().vkWallCachePresent(html)) { "vk.ru кэш должен считаться валидным" }
    }

    @Test
    fun ignoresJsIndexOfNoiseBeforeRealCache() {
        val html = """
            <script>if(n.textContent.indexOf("apiPrefetchCache"))return!0;</script>
            <script>window.cur.apiPrefetchCache = [{"method":"wall.get","response":{"items":[
              {"id":1,"date":1798445460,"text":"Пост","attachments":[]}
            ]}}];</script>
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 1 && posts.first().id == 1) { "Не должен цепляться за строковый шум до реального кэша" }
    }

    @Test
    fun jsIndexOfNoiseWithoutCacheIsNotAWallCache() {
        val noise = """<script>if(n.textContent.indexOf("apiPrefetchCache"))return!0;</script>"""
        check(VkClient().parseWallPosts(noise, 5).isEmpty()) { "Шум в JS не должен считаться кэшем" }
        check(VkClient().vkPageLooksLikeChallenge("$noise captcha required")) {
            "Капча с JS-шумом должна распознаваться как проверка"
        }
    }

    @Test
    fun parsesWallPageWithOtherCacheEntriesBeforeWallGet() {
        val html = """
            {"apiPrefetchCache":[
              {"method":"groups.getWallTabs","response":{"tabs":[]}},
              {"method":"wall.get","response":{"items":[
                {"id":18888,"date":1798445460,"text":"Новые адреса","attachments":[]}
              ]}}
            ]}
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.size == 1 && posts.first().id == 18888) {
            "Ожидался один пост из wall.get: ${posts.map { it.id }}"
        }
        check(posts.first().text == "Новые адреса") { "Текст поста потерялся" }
    }

    @Test
    fun survivesMalformedJson() {
        val posts = VkClient().parseWallPosts("{not valid json", 5)
        check(posts.isEmpty()) { "Битый JSON не должен ронять разбор: ${posts.size}" }
    }

    @Test
    fun brokenWallCacheThrowsFeedError() {
        for (html in listOf(
            """{"apiPrefetchCache":[{"method":"wall.get","response":{"items":[""",
            """{"apiPrefetchCache":{"broken":true},"wall.get":1}""",
            """{"apiPrefetchCache":[{"method":"wall.get"}]}""",
            """window.cur.apiPrefetchCache=[{"method":"wall.get","response":{"items":[""",
        )) {
            var thrown = false
            try {
                VkClient().parseWallPosts(html, 5)
            } catch (error: java.io.IOException) {
                thrown = true
                check(error.message == "ВКонтакте не отдал ленту сообщества.")
            }
            check(thrown) { "Битый кэш стены должен давать ошибку ленты: $html" }
        }
    }

    @Test
    fun skipsOnlyBrokenPost() {
        // Один пост с неверным типом id не должен скрывать остальные.
        val html = """
            {"apiPrefetchCache":[{"method":"wall.get","response":{"items":[
              {"id":1,"date":"not-a-number","text":"Битый"},
              {"id":2,"date":1764000200,"text":"Нормальный"}
            ]}}]}
        """.trimIndent()
        val posts = VkClient().parseWallPosts(html, 5)
        check(posts.map { it.id } == listOf(2)) {
            "Битый пост должен пропускаться, а не обнулять список: ${posts.map { it.id }}"
        }
    }

    private fun fakeResponse(url: String, body: String): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body.toResponseBody("text/html".toMediaType()))
        .build()

    private fun fakeRedirect(url: String, location: String): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(302)
        .message("Found")
        .header("Location", location)
        .body("".toResponseBody("text/html".toMediaType()))
        .build()
}
