package ru.vidikon.lk.demo

import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.MarketClient
import ru.vidikon.lk.data.VkClient
import ru.vidikon.lk.data.parsePayments

/** Фикстуры demo должны разбираться теми же парсерами, что и живые ответы. */
class DemoFixturesTest {
    @After
    fun resetDemoLatch() {
        DemoMode.resetForTest()
    }

    @Test
    fun demoLatchSurvivesIntentWithoutExtra() {
        DemoMode.resetForTest()
        DemoMode.latch(true)
        assertTrue(DemoMode.isEnabled)
        DemoMode.latch(false)
        assertTrue(DemoMode.isEnabled)
        DemoMode.resetForTest()
        assertFalse(DemoMode.isEnabled)
    }

    @Test
    fun cabinetDashboardAndProfileParse() {
        val index = DemoFixtures.payload(
            Request.Builder().url("https://cabinet.vidikon.tv/api.php?r=account/index").build(),
        )
        assertNotNull(index)
        assertTrue(index!!.body.contains("1 500,00"))
        assertTrue(index.body.contains("agr-000000"))

        val profile = DemoFixtures.payload(
            Request.Builder().url("https://cabinet.vidikon.tv/api.php?r=profile/index").build(),
        )
        assertNotNull(profile)
        assertTrue(profile!!.body.contains("Иванов Иван Иванович"))
        assertTrue(profile.body.contains("+7 900 000-00-00"))
    }

    @Test
    fun paymentsAndNewsParse() {
        val history = DemoFixtures.payload(
            Request.Builder().url("https://cabinet.vidikon.tv/api.php?r=payment/history").build(),
        )
        val promised = DemoFixtures.payload(
            Request.Builder().url("https://cabinet.vidikon.tv/api.php?r=payment/promisedhistory").build(),
        )
        assertEquals(3, parsePayments(history!!.body).size)
        assertEquals(2, parsePayments(promised!!.body).size)

        val wall = DemoFixtures.payload(
            Request.Builder().url("https://vk.com/wall-39755887?own=1").build(),
        )
        val posts = VkClient().parseWallPosts(wall!!.body, 10)
        assertEquals(3, posts.size)
    }

    @Test
    fun marketCatalogParses() {
        val client = MarketClient()
        val page = DemoFixtures.payload(
            Request.Builder().url("https://vk.ru/market-39755887").build(),
        )
        assertEquals("anonym.DemoToken.payload.sig", client.parseAnonymousToken(page!!.body))
        val albums = DemoFixtures.payload(
            Request.Builder().url("https://web.api.vk.ru/method/market.getAlbums").build(),
        )
        val products = DemoFixtures.payload(
            Request.Builder().url("https://web.api.vk.ru/method/market.get").build(),
        )
        assertEquals(1, client.parseAlbums(albums!!.body).size)
        assertEquals("Интернет-700 700 Мбит/с", client.parseProducts(products!!.body).single().title)
        val vgroups = DemoFixtures.payload(
            Request.Builder().url("https://cabinet.vidikon.tv/api.php?r=account/vgroups").build(),
        )
        assertTrue(vgroups!!.body.contains("Интернет-700 700 Мбит/с"))
    }
}
