package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EncryptedPrefsCacheTest {
    @Test
    fun `failed open is retried instead of cached as missing`() {
        var attempts = 0
        val cache = EncryptedPrefsCache {
            attempts++
            if (attempts == 1) null else "store"
        }
        assertNull(cache.get())
        assertEquals("store", cache.get())
        assertEquals(2, attempts)
        // Успех кэшируется: повторное чтение не открывает хранилище снова.
        assertEquals("store", cache.get())
        assertEquals(2, attempts)
    }

    @Test
    fun `successful open stays fail-closed only while opener keeps failing`() {
        var attempts = 0
        val cache = EncryptedPrefsCache<String> {
            attempts++
            null
        }
        assertNull(cache.get())
        assertNull(cache.get())
        assertEquals(2, attempts)
    }

    @Test
    fun `invalidate drops cached store so the next open can retry`() {
        var attempts = 0
        val cache = EncryptedPrefsCache {
            attempts++
            "store-$attempts"
        }
        assertEquals("store-1", cache.get())
        cache.invalidate()
        assertEquals("store-2", cache.get())
        assertEquals(2, attempts)
    }
}
