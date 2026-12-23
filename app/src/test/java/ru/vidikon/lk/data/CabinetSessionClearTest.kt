package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CabinetSessionClearTest {
    @Test
    fun clearSessionAdvancesCookieGeneration() {
        val client = CabinetClient()
        val before = client.sessionEpochForTest()
        client.clearSession()
        assertEquals(before + 1, client.sessionEpochForTest())
        client.clearSession()
        assertEquals(before + 2, client.sessionEpochForTest())
    }
}
