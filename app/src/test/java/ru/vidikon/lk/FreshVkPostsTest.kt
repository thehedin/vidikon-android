package ru.vidikon.lk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.vidikon.lk.data.VkPost

class FreshVkPostsTest {
    @Test
    fun keepsEveryPostNewerThanLastSeen() {
        // ВК отдаёт закреплённый пост первым, даже если он старше остальных.
        val posts = listOf(
            VkPost(id = 100, date = "01.01.2020", text = "Закреплённый пост"),
            VkPost(id = 105, date = "01.02.2026", text = "Свежий пост"),
            VkPost(id = 103, date = "01.01.2026", text = "Предыдущий пост"),
        )
        assertEquals(listOf(105, 103), freshVkPosts(posts, lastId = 101).map { it.id })
    }

    @Test
    fun returnsNothingWhenNoNewPosts() {
        val posts = listOf(
            VkPost(id = 100, date = "01.01.2026", text = "Старый пост"),
            VkPost(id = 99, date = "31.12.2025", text = "Ещё старее"),
        )
        assertTrue(freshVkPosts(posts, lastId = 100).isEmpty())
    }

    @Test
    fun digestMentionsEveryPost() {
        val posts = listOf(
            VkPost(id = 105, date = "01.02.2026", text = "Первая строка свежего поста\nпродолжение"),
            VkPost(id = 103, date = "01.01.2026", text = "Заголовок предыдущего поста"),
        )
        val text = newsDigestText(posts)
        assertEquals(
            "2 новые записи в сообществе «Видикон»\n" +
                "• Первая строка свежего поста\n" +
                "• Заголовок предыдущего поста",
            text,
        )
    }

    @Test
    fun digestUsesCorrectPlural() {
        val posts = (1..5).map { id ->
            VkPost(id = 100 + id, date = "01.02.2026", text = "Пост $id")
        }
        assertTrue(newsDigestText(posts).startsWith("5 новых записей в сообществе"))
    }

    @Test
    fun singlePostKeepsPlainText() {
        val post = VkPost(id = 105, date = "01.02.2026", text = "Обычная новость\nс подробностями")
        assertEquals("Обычная новость\nс подробностями", newsDigestText(listOf(post)))
    }
}
