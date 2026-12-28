package ru.vidikon.lk.demo

import android.content.Intent
import okhttp3.Request
import okhttp3.Response
import ru.vidikon.lk.data.Profile

/** В release demo выключен: extra vidikon_demo ничего не меняет. */
object DemoMode {
    const val EXTRA = "vidikon_demo"
    const val LOGIN = ""
    const val PASSWORD = ""
    const val PROFILE_ID = ""

    val isEnabled: Boolean = false

    fun enableFromIntent(intent: Intent?) {
        // Флаг из intent в release не читаем.
    }

    internal fun latch(requested: Boolean) {
        // Release demo не включает.
    }

    internal fun resetForTest() {
        // Release demo всегда выключен.
    }

    fun profile(): Profile = Profile(id = "", login = "", password = "")

    fun supportHtml(): String = ""

    fun captchaToken(): String = ""

    fun intercept(request: Request): Response? = null
}
