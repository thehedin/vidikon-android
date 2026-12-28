package ru.vidikon.lk.demo

import android.content.Intent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import ru.vidikon.lk.data.Profile
import java.io.IOException

/**
 * Debug-demo для скриншотов: включается extra vidikon_demo и не ходит в сеть.
 * В release этот класс заменён пустой заглушкой.
 */
object DemoMode {
    const val EXTRA = "vidikon_demo"
    const val LOGIN = "ivanov"
    const val PASSWORD = "demo-password"
    const val PROFILE_ID = "demo-profile"

    @Volatile
    var isEnabled: Boolean = false
        private set

    fun enableFromIntent(intent: Intent?) {
        latch(intent?.getBooleanExtra(EXTRA, false) == true)
    }

    /** Demo держится до конца процесса: intent без extra его не снимает. */
    internal fun latch(requested: Boolean) {
        if (requested) isEnabled = true
    }

    internal fun resetForTest() {
        isEnabled = false
    }

    fun profile(): Profile = Profile(
        id = PROFILE_ID,
        login = LOGIN,
        password = PASSWORD,
        contract = "000000",
        address = "г. Рязань, ул. Примерная, д. 1, кв. 1",
        phone = "+7 900 000-00-00",
        fio = "Иванов Иван Иванович",
        balance = "1 500,00",
        currency = "руб.",
    )

    fun supportHtml(): String = DemoFixtures.SUPPORT_HTML

    fun captchaToken(): String = "demo-captcha"

    /**
     * Готовый ответ без сокета. Если demo включён, неизвестный хост тоже
     * не пускаем в сеть: иначе скриншот мог бы уйти на живой кабинет.
     */
    fun intercept(request: Request): Response? {
        if (!isEnabled) return null
        val payload = DemoFixtures.payload(request)
            ?: throw IOException("Демо-режим не выполняет сетевые запросы")
        // POST логина в кабинете заканчивается страницей account/index.
        // Если оставить URL site/login, разбор сочтёт ответ формой входа.
        val responseRequest = if (
            request.method.equals("POST", ignoreCase = true) &&
            request.url.queryParameter("r").orEmpty().contains("site/login")
        ) {
            request.newBuilder()
                .url("https://cabinet.vidikon.tv/api.php?r=account/index")
                .build()
        } else {
            request
        }
        val mediaType = payload.contentType.toMediaType()
        return Response.Builder()
            .request(responseRequest)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(payload.body.toResponseBody(mediaType))
            .build()
    }
}
