package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptchaTokenProviderTest {
    @Test
    fun `parseJsStringResult unwraps evaluateJavascript json string`() {
        assertEquals("03AE...", parseJsStringResult("\"03AE...\""))
        assertEquals("", parseJsStringResult("\"\""))
        assertNull(parseJsStringResult("null"))
        assertEquals("", parseJsStringResult("\"\""))
    }

    @Test
    fun `parseCaptchaMintResult accepts json string payload`() {
        assertEquals(
            "token-123",
            parseCaptchaMintResult("\"{\\\"ok\\\":true,\\\"token\\\":\\\"token-123\\\"}\""),
        )
        assertNull(parseCaptchaMintResult("null"))
        assertNull(parseCaptchaMintResult("\"{\\\"ok\\\":false,\\\"error\\\":\\\"no-widget\\\"}\""))
    }

    @Test
    fun mintErrorClearsPageReady() {
        assertTrue(captchaPageReadyAfterMint("token-123"))
        assertFalse(captchaPageReadyAfterMint(null))
        assertFalse(captchaPageReadyAfterMint(""))
    }
}
