package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordFormParserTest {
    @Test
    fun parsesCabinetPasswordForm() {
        val html = TestFixtures.read("section_password.html")
        val (form, pending) = parsePasswordForm(html, "test-login", "fallback-csrf")!!

        assertEquals("/api.php?r=password/settings", form.action)
        assertEquals("password/settings", form.r)
        assertEquals("yt0", form.submitName)
        assertEquals("Сменить", form.submitValue)
        assertTrue(form.csrf.isNotBlank())
        assertTrue(form.fields.containsAll(listOf("pass", "newpass", "newpassconfirm")))
        assertEquals(form.csrf, pending.csrf)
        assertEquals("test-login", pending.login)
    }
}
