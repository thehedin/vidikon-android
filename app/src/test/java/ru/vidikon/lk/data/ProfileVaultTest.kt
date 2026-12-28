package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileVaultTest {

    private class MemoryBlobs : ProfileBlobStore {
        val values = linkedMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun commit(updates: Map<String, String?>): Boolean {
            for ((key, value) in updates) {
                if (value == null) values.remove(key) else values[key] = value
            }
            return true
        }

        override fun clear(): Boolean {
            values.clear()
            return true
        }
    }

    private fun profile(id: String, login: String, password: String = "secret") =
        Profile(id = id, login = login, password = password)

    @Test
    fun `round trip through vault keeps profiles`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val state = ProfileState(listOf(profile("1", "user")), "1")

        assertTrue(vault.write(state))
        val loaded = vault.inspect()

        assertFalse(loaded.damaged)
        assertEquals(listOf("user"), loaded.state.profiles.map { it.login })
        assertEquals("1", loaded.state.activeId)
        assertEquals(ProfileCodec.VERSION, ProfileCodec.decodeDetailed(blobs.values[ProfileVault.KEY_STATE]).version)
    }

    @Test
    fun `partial damage keeps survivors and blocks writes`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val damaged = """
            {"version":1,"activeId":"ok","profiles":[
              {"id":"ok","login":"good","password":"p"},
              {"id":"broken","login":"lost"}
            ]}
        """.trimIndent()
        blobs.values[ProfileVault.KEY_STATE] = damaged

        val loaded = vault.inspect()

        assertTrue(loaded.damaged)
        assertEquals(listOf("ok"), loaded.state.profiles.map { it.id })
        assertNull(vault.loadHealthy())
        assertFalse(vault.write(ProfileState(listOf(profile("2", "other")), "2")))
        assertEquals(damaged, blobs.values[ProfileVault.KEY_STATE])
    }

    @Test
    fun `unknown newer version is rejected and not overwritten`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val raw = """{"version":3,"profiles":[{"id":"1","login":"a","password":"p"}]}"""
        blobs.values[ProfileVault.KEY_STATE] = raw

        val loaded = vault.inspect()

        assertTrue(loaded.damaged)
        assertTrue(loaded.state.profiles.isEmpty())
        assertFalse(vault.write(ProfileState()))
        assertEquals(raw, blobs.values[ProfileVault.KEY_STATE])
    }

    @Test
    fun `write keeps previous state as backup and rollback restores it`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val first = ProfileState(listOf(profile("1", "one")), "1")
        val second = ProfileState(listOf(profile("1", "one"), profile("2", "two")), "2")

        assertTrue(vault.write(first))
        val firstRaw = blobs.values[ProfileVault.KEY_STATE]
        assertTrue(vault.write(second))

        assertEquals(firstRaw, blobs.values[ProfileVault.KEY_BACKUP])

        blobs.values[ProfileVault.KEY_STATE] = "{not json"
        val damaged = vault.inspect()
        assertTrue(damaged.damaged)
        assertTrue(damaged.canRollback)

        val restored = vault.rollback()
        assertNotNull(restored)
        assertFalse(restored!!.damaged)
        assertEquals(listOf("one"), restored.state.profiles.map { it.login })
        assertEquals("1", restored.state.activeId)
    }

    @Test
    fun `legacy version 1 migrates once to current format`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val legacy = """{"version":1,"activeId":"1","profiles":[{"id":"1","login":"user","password":"p"}]}"""
        blobs.values[ProfileVault.KEY_STATE] = legacy

        val first = vault.inspect()
        val migrated = blobs.values[ProfileVault.KEY_STATE]
        val second = vault.inspect()

        assertFalse(first.damaged)
        assertEquals("user", first.state.profiles.single().login)
        assertEquals(legacy, blobs.values[ProfileVault.KEY_BACKUP])
        assertEquals(ProfileCodec.VERSION, ProfileCodec.decodeDetailed(migrated).version)
        assertEquals(migrated, blobs.values[ProfileVault.KEY_STATE])
        assertFalse(second.damaged)
        assertEquals(first.state, second.state)
    }

    @Test
    fun `format without version migrates without losing profiles`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val legacy = """{"profiles":[{"id":"1","login":"user","password":"p"}]}"""
        blobs.values[ProfileVault.KEY_STATE] = legacy

        val loaded = vault.inspect()

        assertFalse(loaded.damaged)
        assertEquals("user", loaded.state.profiles.single().login)
        assertEquals(legacy, blobs.values[ProfileVault.KEY_BACKUP])
        assertEquals(
            ProfileCodec.VERSION,
            ProfileCodec.decodeDetailed(blobs.values[ProfileVault.KEY_STATE]).version,
        )
    }

    @Test
    fun `continue without damaged writes survivors only after explicit action`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val damaged = """
            {"version":2,"activeId":"ok","profiles":[
              {"id":"ok","login":"good","password":"p"},
              "not-a-profile"
            ]}
        """.trimIndent()
        blobs.values[ProfileVault.KEY_STATE] = damaged

        assertFalse(vault.write(ProfileState()))
        assertTrue(vault.saveCopy())
        assertEquals(damaged, blobs.values[ProfileVault.KEY_RESCUE])
        assertEquals(damaged, blobs.values[ProfileVault.KEY_STATE])

        val continued = vault.continueWithoutDamaged()
        assertNotNull(continued)
        assertEquals(listOf("ok"), continued!!.profiles.map { it.id })
        assertFalse(vault.inspect().damaged)
        assertEquals(damaged, blobs.values[ProfileVault.KEY_RESCUE])
    }

    @Test
    fun `continue without damaged refuses an empty survivor list`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val damaged = """
            {"version":2,"activeId":"gone","profiles":[
              "not-a-profile",
              {"id":"","login":"","password":""}
            ]}
        """.trimIndent()
        blobs.values[ProfileVault.KEY_STATE] = damaged

        assertNull(vault.continueWithoutDamaged())
        assertEquals(damaged, blobs.values[ProfileVault.KEY_STATE])
        assertTrue(vault.inspect().damaged)
    }

    @Test
    fun `rollback skips a damaged backup and keeps the first rescue`() {
        val blobs = MemoryBlobs()
        val vault = ProfileVault(blobs)
        val healthy = ProfileCodec.encode(ProfileState(listOf(profile("1", "saved")), "1"))
        blobs.values[ProfileVault.KEY_STATE] = "{broken"
        blobs.values[ProfileVault.KEY_BACKUP] = "{also-broken"
        blobs.values[ProfileVault.KEY_RESCUE] = healthy

        val restored = vault.rollback()
        assertNotNull(restored)
        assertFalse(restored!!.damaged)
        assertEquals(listOf("saved"), restored.state.profiles.map { it.login })

        blobs.values[ProfileVault.KEY_STATE] = "{broken-again"
        assertTrue(vault.saveCopy())
        assertEquals(healthy, blobs.values[ProfileVault.KEY_RESCUE])
        assertTrue(vault.resetDamaged())
        assertEquals(healthy, blobs.values[ProfileVault.KEY_RESCUE])
    }

    @Test
    fun `duplicates do not drop the remaining profiles`() {
        val raw = """
            {"version":1,"profiles":[
              {"id":"1","login":"a","password":"p"},
              {"id":"1","login":"b","password":"p"},
              {"id":"2","login":"c","password":"p"}
            ]}
        """.trimIndent()

        val detailed = ProfileCodec.decodeDetailed(raw)

        assertTrue(detailed.damaged)
        assertEquals(listOf("1", "2"), detailed.state.profiles.map { it.id })
        assertEquals(listOf("a", "c"), detailed.state.profiles.map { it.login })
    }
}
