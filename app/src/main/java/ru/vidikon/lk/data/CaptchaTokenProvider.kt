package ru.vidikon.lk.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Минтер токенов reCAPTCHA v3 для форм подключения на сайте провайдера.
 *
 * Сервер сайта проверяет токен (проверено: пустой токен форма отвергает),
 * а получить его в нативном коде нельзя — только в браузерном окружении.
 * Поэтому используется скрытый WebView: он раз открывает страницу сайта,
 * где Elementor уже загрузил grecaptcha и отрисовал виджет, и выполняет
 * grecaptcha.execute. Токен одноразовый и живёт около двух минут, поэтому
 * выпускается непосредственно перед отправкой каждой формы.
 */
class CaptchaTokenProvider(context: Context) {

    companion object {
        private const val PAGE_URL = "https://vidikon.tv/internet/"
        private const val MINT_TIMEOUT_MS = 45_000L
        private const val POLL_INTERVAL_MS = 350L
        private const val READY_TIMEOUT_MS = 40_000L

        /** Одну страницу создаём и грузим на весь процесс: она переиспользуется. */
        @Volatile
        private var webView: WebView? = null

        @Volatile
        private var pageReady = false

        private val mutex = Mutex()

        /**
         * Уничтожает скрытый WebView (полный выход/сброс данных). Под тем же
         * mutex, что и выпуск токена: destroy во время работы уронил бы её.
         */
        suspend fun release() {
            mutex.withLock {
                withContext(Dispatchers.Main) {
                    val pageUrl = webView?.url
                    webView?.destroy()
                    webView = null
                    pageReady = false
                    // Данные сайта и капчи не должны пережить полный выход.
                    val manager = CookieManager.getInstance()
                    ru.vidikon.lk.scopedWebViewCookieExpiry(
                        pageUrl,
                        pageUrl?.let { manager.getCookie(it) },
                    ).forEach { (url, expired) ->
                        manager.setCookie(url, expired)
                    }
                    manager.flush()
                    WebStorage.getInstance().deleteAllData()
                }
            }
        }
    }

    private val appContext = context.applicationContext

    /** Токен (action «Form»); null — страница или капча недоступны. */
    suspend fun token(): String? = mutex.withLock {
        // Demo не открывает vidikon.tv даже ради скрытой капчи.
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) {
            return ru.vidikon.lk.demo.DemoMode.captchaToken()
        }
        withContext(Dispatchers.Main) {
            val view = ensureWebView()
            // Сначала страница (у неё свой дедлайн), затем выпуск токена:
            // иначе медленная загрузка съедала всё время минта.
            val ready = withTimeoutOrNull(READY_TIMEOUT_MS + 5_000L) { ensurePageReady(view) }
            if (ready != true) {
                pageReady = false
                return@withContext null
            }
            val token = try {
                withTimeoutOrNull(MINT_TIMEOUT_MS) { mintToken(view) }
            } catch (exception: CancellationException) {
                pageReady = false
                throw exception
            } catch (_: Exception) {
                pageReady = false
                null
            }
            if (!captchaPageReadyAfterMint(token)) pageReady = false
            token
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        val view = WebView(appContext)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        // WebView не в иерархии видов: размеры нужны, чтобы документ отрисился.
        view.layout(0, 0, 1080, 2400)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        webView = view
        return view
    }

    /** true — grecaptcha готов и виджет отрисован (при необходимости страница грузится). */
    private suspend fun ensurePageReady(view: WebView): Boolean {
        if (pageReady && isRecaptchaReady(view)) return true
        pageReady = false
        loadPage(view)
        val ready = waitForRecaptcha(view)
        if (ready) pageReady = true
        return ready
    }

    private suspend fun loadPage(view: WebView) {
        suspendCancellableCoroutine { continuation ->
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    view.webViewClient = WebViewClient()
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
            // Отмена не должна держать continuation в WebViewClient до конца
            // загрузки: останавливаем её и отвязываем клиент.
            continuation.invokeOnCancellation {
                view.post {
                    view.stopLoading()
                    view.webViewClient = WebViewClient()
                }
            }
            view.loadUrl(PAGE_URL)
        }
    }

    private suspend fun waitForRecaptcha(view: WebView): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (isRecaptchaReady(view)) return true
            delay(POLL_INTERVAL_MS)
        }
        return false
    }

    private suspend fun isRecaptchaReady(view: WebView): Boolean {
        val answer = evaluate(
            view,
            "typeof grecaptcha !== 'undefined' && window.___grecaptcha_cfg !== undefined " +
                "&& Object.keys(window.___grecaptcha_cfg.clients).length > 0",
        ) ?: return false
        return answer.contains("true")
    }

    private suspend fun mintToken(view: WebView): String? {
        val start = """
            (function(){
              window.__vidikonCaptcha = '';
              window.__vidikonCaptchaError = '';
              try {
                var ids = Object.keys((window.___grecaptcha_cfg && window.___grecaptcha_cfg.clients) || {});
                if (!ids.length) { window.__vidikonCaptchaError = 'no-widget'; return 'started'; }
                grecaptcha.execute(Number(ids[0]), {action:'Form'}).then(
                  function(token){ window.__vidikonCaptcha = token || ''; },
                  function(error){ window.__vidikonCaptchaError = String(error); }
                ).catch(function(error){ window.__vidikonCaptchaError = String(error); });
                return 'started';
              } catch (error) {
                window.__vidikonCaptchaError = String(error);
                return 'started';
              }
            })()
        """.trimIndent()
        evaluate(view, start) ?: run {
            pageReady = false
            return null
        }
        val deadline = System.currentTimeMillis() + MINT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val token = evaluate(view, "window.__vidikonCaptcha || ''")
                ?.let { parseJsStringResult(it) }
            if (!token.isNullOrEmpty()) return token
            val error = evaluate(view, "window.__vidikonCaptchaError || ''")
                ?.let { parseJsStringResult(it) }
            if (!error.isNullOrEmpty()) {
                pageReady = false
                return null
            }
            delay(POLL_INTERVAL_MS)
        }
        pageReady = false
        return null
    }

    private suspend fun evaluate(view: WebView, script: String): String? =
        suspendCancellableCoroutine { continuation ->
            try {
                view.evaluateJavascript(script) { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
}

/** После любой ошибки выпуска страница больше не считается готовой. */
internal fun captchaPageReadyAfterMint(token: String?): Boolean = !token.isNullOrEmpty()

internal fun parseJsStringResult(raw: String): String? = runCatching {
    val element = JsonParser.parseString(raw)
    when {
        element.isJsonNull -> null
        element.isJsonPrimitive && element.asJsonPrimitive.isString -> element.asString
        else -> raw.trim('"')
    }
}.getOrNull()

/** Ответ evaluateJavascript — JSON-литерал со строкой JSON внутри. */
internal fun parseCaptchaMintResult(raw: String): String? = runCatching {
    val element = JsonParser.parseString(raw)
    val payload = when {
        element.isJsonPrimitive && element.asJsonPrimitive.isString -> element.asString
        else -> raw
    }
    val root = JsonParser.parseString(payload)
    if (!root.isJsonObject) return null
    val obj = root.asJsonObject
    val ok = obj.get("ok")?.asBoolean ?: false
    if (!ok) return null
    (obj.get("token") as? JsonPrimitive)?.asString
}.getOrNull()
