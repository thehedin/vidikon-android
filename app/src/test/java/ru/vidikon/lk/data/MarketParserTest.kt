package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверка разбора каталога VK-маркета (подборки, товары, токен страницы). */
class MarketParserTest {
    private val client = MarketClient()

    @Test
    fun extractsAnonymousTokenFromPageHtml() {
        val html = TestFixtures.read("market_page.html")
        assertEquals(
            "anonym.FakeAnonymToken-ABC_123.payload.FakeSig",
            client.parseAnonymousToken(html),
        )
    }

    @Test
    fun pageWithoutConfigGivesNoToken() {
        assertNull(client.parseAnonymousToken(TestFixtures.read("market_page_no_token.html")))
        assertNull(client.parseAnonymousToken(""))
    }

    @Test
    fun parsesAlbums() {
        val albums = client.parseAlbums(TestFixtures.read("market_albums.json"))
        assertEquals(2, albums.size)
        assertEquals("3", albums[0].id)
        assertEquals("Интернет + ТВ", albums[0].title)
        assertEquals(2, albums[0].productCount)
        // Обложкой становится самый крупный из размеров.
        assertEquals("https://img.test/x.jpg", albums[0].coverUrl)
        assertEquals("1", albums[1].id)
        assertEquals("Интернет", albums[1].title)
        assertEquals("https://img.test/s1.jpg", albums[1].coverUrl)
    }

    @Test
    fun parsesProducts() {
        val products = client.parseProducts(TestFixtures.read("market_products.json"))
        assertEquals(2, products.size)
        assertEquals("9042912", products[0].id)
        assertEquals("Интернет-800 + ТВ", products[0].title)
        assertEquals("1,100 ₽", products[0].price)
        // Переносы строк описания сохраняются как есть.
        assertTrue(products[0].description!!.contains("Бесплатные бонусы:\n- ночное ускорение"))
        assertEquals("https://img.test/t150.jpg", products[0].imageUrl)
        // Товар без фото не должен ломать разбор.
        assertEquals("2176688", products[1].id)
        assertEquals("169 ₽", products[1].price)
        assertNull(products[1].imageUrl)
    }

    @Test
    fun errorResponseGivesEmptyLists() {
        assertTrue(client.parseAlbums("""{"error":{"error_code":5,"error_msg":"Auth"}}""").isEmpty())
        assertTrue(client.parseProducts("""{"error":{"error_code":5,"error_msg":"Auth"}}""").isEmpty())
        assertTrue(client.parseAlbums("не json").isEmpty())
        assertTrue(client.parseProducts("не json").isEmpty())
    }

    @Test
    fun itemsWithoutIdAreSkipped() {
        assertTrue(client.parseProducts("""{"response":{"items":[{}]}}""").isEmpty())
        // bestImageUrl на пустом входе тоже не должен падать.
        assertNull(client.bestImageUrl(null))
    }

    @Test
    fun marketRequestsStayOnHttpsVkHosts() {
        assertTrue(marketRequestAllowed("https", "vk.ru"))
        assertTrue(marketRequestAllowed("https", "web.api.vk.ru"))
        assertFalse(marketRequestAllowed("http", "vk.ru"))
        assertFalse(marketRequestAllowed("https", "vk.com"))
        assertFalse(marketRequestAllowed("https", "evil.example"))
    }
}
