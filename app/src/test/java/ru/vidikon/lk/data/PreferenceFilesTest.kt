package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Запасная очистка хранилищ: после сбойной записи Android оставляет
 * `name.xml.bak` и восстанавливает его при следующем запуске.
 */
class PreferenceFilesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `removes main file together with its backup`() {
        val directory = temporaryFolder.newFolder("shared_prefs")
        File(directory, "vidikon_profiles.xml").writeText("main")
        File(directory, "vidikon_profiles.xml.bak").writeText("backup")

        assertTrue(deletePreferenceFiles(directory, "vidikon_profiles"))

        assertEquals(emptyList<File>(), directory.listFiles()!!.toList())
    }

    @Test
    fun `removes keyset file of older library versions`() {
        val directory = temporaryFolder.newFolder("shared_prefs")
        File(directory, "vidikon_security_preferences_keyset.xml").writeText("keys")

        assertTrue(deletePreferenceFiles(directory, "vidikon_security"))

        assertEquals(emptyList<File>(), directory.listFiles()!!.toList())
    }

    @Test
    fun `keeps unrelated preference files`() {
        val directory = temporaryFolder.newFolder("shared_prefs")
        // Имена с общим началом, но другие хранилища: их трогать нельзя.
        File(directory, "vidikon_profiles_extra.xml").writeText("other")
        File(directory, "vidikon_wipe.xml").writeText("wipe")
        File(directory, "vidikon_profiles.xml").writeText("main")

        assertTrue(deletePreferenceFiles(directory, "vidikon_profiles"))

        val names = directory.listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf("vidikon_profiles_extra.xml", "vidikon_wipe.xml"), names)
    }

    @Test
    fun `missing directory means nothing left to delete`() {
        val absent = File(temporaryFolder.root, "shared_prefs")

        assertTrue(deletePreferenceFiles(absent, "vidikon_profiles"))
    }

    @Test
    fun `deleted store leaves neither main file nor backup`() {
        val directory = temporaryFolder.newFolder("shared_prefs")
        File(directory, "vidikon_credentials.xml").writeText("main")
        File(directory, "vidikon_credentials.xml.bak").writeText("backup")

        assertTrue(deletePreferenceFiles(directory, "vidikon_credentials"))
        assertFalse(File(directory, "vidikon_credentials.xml").exists())
        assertFalse(File(directory, "vidikon_credentials.xml.bak").exists())
    }

    @Test
    fun `named store delete still removes leftover files after a throw`() {
        var leftoversDeleted = false
        val deleted = deleteSharedPreferenceStore(
            deleteNamedStore = { error("deleteSharedPreferences failed") },
            deleteLeftoverFiles = {
                leftoversDeleted = true
                true
            },
        )
        assertTrue(deleted)
        assertTrue(leftoversDeleted)
    }

    @Test
    fun `failed file delete still drops live cache generation and memory`() {
        var cacheInvalidated = false
        var generation = 3
        var lastKnown: String? = "old-pin-or-profile"

        val deleted = resetLiveStoreAfterDelete(
            deleteSucceeded = false,
            invalidateCache = { cacheInvalidated = true },
            bumpGeneration = { generation++ },
            resetMemory = { lastKnown = null },
        )

        assertFalse(deleted)
        assertTrue(cacheInvalidated)
        assertEquals(4, generation)
        assertEquals(null, lastKnown)
    }

    @Test
    fun `failed profile store delete keeps live cache generation and memory`() {
        var cacheInvalidated = false
        var generation = 3
        var lastKnown: String? = "last-known-profiles"

        val deleted = resetProfileStoreAfterDelete(
            deleteSucceeded = false,
            invalidateCache = { cacheInvalidated = true },
            bumpGeneration = { generation++ },
            resetMemory = { lastKnown = null },
        )

        assertFalse(deleted)
        assertFalse(cacheInvalidated)
        assertEquals(3, generation)
        assertEquals("last-known-profiles", lastKnown)
    }

    @Test
    fun `confirmed profile store delete resets cache generation and memory`() {
        var cacheInvalidated = false
        var generation = 3
        var lastKnown: String? = "last-known-profiles"

        val deleted = resetProfileStoreAfterDelete(
            deleteSucceeded = true,
            invalidateCache = { cacheInvalidated = true },
            bumpGeneration = { generation++ },
            resetMemory = { lastKnown = null },
        )

        assertTrue(deleted)
        assertTrue(cacheInvalidated)
        assertEquals(4, generation)
        assertEquals(null, lastKnown)
    }

    @Test
    fun `recognises only files of the given store`() {
        assertTrue(isPreferenceFile("vidikon_profiles.xml", "vidikon_profiles"))
        assertTrue(isPreferenceFile("vidikon_profiles.xml.bak", "vidikon_profiles"))
        assertTrue(
            isPreferenceFile(
                "vidikon_profiles_preferences_keyset.xml",
                "vidikon_profiles",
            ),
        )
        assertFalse(isPreferenceFile("vidikon_profiles_extra.xml", "vidikon_profiles"))
        assertFalse(isPreferenceFile("vidikon_credentials.xml", "vidikon_profiles"))
    }
}
