package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEpochTest {
    @Test
    fun `clear bumps epoch so in-flight login sees a foreign generation`() {
        val epoch = SessionEpoch()
        val started = epoch.current()
        assertTrue(epoch.isCurrent(started))
        epoch.bump()
        assertFalse(epoch.isCurrent(started))
        assertEquals(started + 1, epoch.current())
    }

    @Test
    fun `login started after clear uses the new generation`() {
        val epoch = SessionEpoch()
        epoch.bump()
        val started = epoch.current()
        assertTrue(epoch.isCurrent(started))
    }
}
