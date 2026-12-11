package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCodecTest {

    private fun profile(
        id: String,
        login: String,
        password: String = "secret",
        contract: String? = null,
        address: String? = null,
        phone: String? = null,
        fio: String? = null,
        balance: String? = null,
        currency: String? = null,
        updatedAt: Long = 0L,
    ) = Profile(
        id = id,
        login = login,
        password = password,
        contract = contract,
        address = address,
        phone = phone,
        fio = fio,
        balance = balance,
        currency = currency,
        updatedAt = updatedAt,
    )

    @Test
    fun `round trip keeps all fields`() {
        val source = profile(
            id = "id-1",
            login = " user ",
            contract = "Договор 42",
            address = "ул. Ленина, д. 1, кв. 2",
            fio = "Иванов Иван",
            balance = "123.45",
            currency = "₽",
            updatedAt = 1_700_000_000_000L,
        )
        val state = ProfileState(listOf(source), source.id)

        val restored = ProfileCodec.decode(ProfileCodec.encode(state))

        assertEquals(listOf(source.copy(login = "user")), restored.profiles)
        assertEquals(source.id, restored.activeId)
    }

    @Test
    fun `blank or missing data gives empty state`() {
        assertEquals(ProfileState(), ProfileCodec.decode(null))
        assertEquals(ProfileState(), ProfileCodec.decode(""))
        assertEquals(ProfileState(), ProfileCodec.decode("   "))
    }

    @Test
    fun `corrupted json does not throw`() {
        assertEquals(ProfileState(), ProfileCodec.decode("{not json"))
        assertEquals(ProfileState(), ProfileCodec.decode("null"))
        assertEquals(ProfileState(), ProfileCodec.decode("[]"))
    }

    @Test
    fun `strict decode distinguishes missing data from corruption`() {
        // Пустое хранилище — валидное пустое состояние, писать можно.
        assertEquals(ProfileState(), ProfileCodec.decodeOrNull(null))
        assertEquals(ProfileState(), ProfileCodec.decodeOrNull(""))
        assertEquals(ProfileState(), ProfileCodec.decodeOrNull(ProfileCodec.encode(ProfileState())))
        // Повреждённые данные — null: хранилище не должно затирать их записью.
        assertNull(ProfileCodec.decodeOrNull("{not json"))
        assertNull(ProfileCodec.decodeOrNull("null"))
        assertNull(ProfileCodec.decodeOrNull("[]"))
    }

    @Test
    fun `newer format version is rejected`() {
        // Запись более новой версии приложения нельзя прочитать и перезаписать:
        // неизвестные поля потерялись бы.
        assertNull(ProfileCodec.decodeOrNull("""{"version":2,"profiles":[]}"""))
        assertNull(
            ProfileCodec.decodeOrNull(
                """{"version":2,"profiles":[{"id":"1","login":"a","password":"p"}]}""",
            ),
        )
    }

    @Test
    fun `entries exist but none recognized is corruption`() {
        assertNull(ProfileCodec.decodeOrNull("""{"version":1,"profiles":[{"bad":1}]}"""))
        assertNull(ProfileCodec.decodeOrNull("""{"version":1,"profiles":[{"id":"1"}]}"""))
    }

    @Test
    fun `profile toString does not expose password`() {
        val text = profile(id = "1", login = "user", password = "super-secret").toString()

        assertTrue(text.contains("user"))
        assertTrue(!text.contains("super-secret"))
    }

    @Test
    fun `entries without required fields are dropped`() {
        val raw = """
            {"version":1,"activeId":"ok","profiles":[
              {"id":"no-login","password":"p"},
              {"id":"no-password","login":"login"},
              {"login":"no-id","password":"p"},
              {"id":"ok","login":"good","password":"p"}
            ]}
        """.trimIndent()

        val state = ProfileCodec.decode(raw)

        assertEquals(listOf("ok"), state.profiles.map { it.id })
        assertEquals("ok", state.activeId)
        assertEquals(0L, state.profiles.single().updatedAt)
    }

    @Test
    fun `one broken entry does not drop the rest`() {
        val raw = """
            {"version":1,"activeId":"ok","profiles":[
              "not-a-profile",
              {"id":"ok","login":"good","password":"p"}
            ]}
        """.trimIndent()

        val state = ProfileCodec.decode(raw)

        assertEquals(listOf("ok"), state.profiles.map { it.id })
        assertEquals("ok", state.activeId)
    }

    @Test
    fun `duplicate logins are kept once ignoring case and spaces`() {
        val raw = """
            {"version":1,"profiles":[
              {"id":"1","login":" User ","password":"p"},
              {"id":"2","login":"user","password":"p"},
              {"id":"3","login":"user2","password":"p"}
            ]}
        """.trimIndent()

        val state = ProfileCodec.decode(raw)

        assertEquals(listOf("1", "3"), state.profiles.map { it.id })
        assertEquals("1", state.activeId)
    }

    @Test
    fun `duplicate ids are kept once`() {
        val raw = """
            {"version":1,"profiles":[
              {"id":"1","login":"a","password":"p"},
              {"id":"1","login":"b","password":"p"}
            ]}
        """.trimIndent()

        val state = ProfileCodec.decode(raw)

        assertEquals(1, state.profiles.size)
        assertEquals("a", state.profiles.single().login)
    }

    @Test
    fun `profile list is limited`() {
        val many = (1..12).map { profile(id = "id-$it", login = "login-$it") }

        val state = ProfileRules.sanitize(many, activeId = "id-12")

        assertEquals(ProfileRules.MAX_PROFILES, state.profiles.size)
        assertEquals("id-1", state.profiles.first().id)
        assertEquals("id-10", state.profiles.last().id)
        // Активный профиль не попал в лимит — активным становится первый.
        assertEquals("id-1", state.activeId)
    }

    @Test
    fun `invalid active id falls back to first profile`() {
        val state = ProfileRules.sanitize(
            listOf(profile("1", "a"), profile("2", "b")),
            activeId = "missing",
        )

        assertEquals("1", state.activeId)
    }

    @Test
    fun `missing active id falls back to first profile`() {
        val state = ProfileRules.sanitize(
            listOf(profile("1", "a"), profile("2", "b")),
            activeId = null,
        )

        assertEquals("1", state.activeId)
    }

    @Test
    fun `sanitize trims login and id`() {
        val state = ProfileRules.sanitize(
            listOf(profile(" 1 ", " user ")),
            activeId = null,
        )

        assertEquals("1", state.profiles.single().id)
        assertEquals("user", state.profiles.single().login)
    }

    @Test
    fun `empty state has no active profile`() {
        val state = ProfileCodec.decode(ProfileCodec.encode(ProfileState()))

        assertTrue(state.profiles.isEmpty())
        assertNull(state.activeId)
        assertNull(state.active)
    }
}
