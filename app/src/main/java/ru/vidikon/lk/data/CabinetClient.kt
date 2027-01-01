package ru.vidikon.lk.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import ru.vidikon.lk.AvailableInternetPage
import ru.vidikon.lk.AVAILABLE_INTERNET_CONNECT_PATH
import ru.vidikon.lk.AVAILABLE_INTERNET_PAGE_PATH
import ru.vidikon.lk.availableInternetConnectPlan
import ru.vidikon.lk.cabinetAmount
import ru.vidikon.lk.parseAvailableInternetPage
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SessionExpiredException : Exception("Сессия кабинета истекла")
class PasswordChangeRequiredException(
    /**
     * Тело и адрес ответа 401/403, если кабинет вернул страницу смены пароля.
     * Вход по этим полям открывает форму, а не «Неверный логин или пароль».
     */
    val unauthorizedHtml: String? = null,
    val unauthorizedUrl: String? = null,
) : Exception("Кабинет требует смены пароля перед входом")

private const val BASE_URL = "https://cabinet.vidikon.tv"
private const val BASE_HOST = "cabinet.vidikon.tv"
private const val MAX_RESPONSE_BYTES = 5L * 1024 * 1024
private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/125.0 Mobile Safari/537.36"

private data class Page(val html: String, val url: String)

internal data class PendingChange(
    val login: String,
    val action: String,
    val csrf: String,
    val r: String,
    val submitName: String,
    val submitValue: String,
)

/**
 * Email для чека обязателен: без него кабинет не сможет отправить чек.
 * Возвращает адрес без пробелов по краям.
 */
internal fun receiptEmailOrThrow(email: String): String {
    val trimmed = email.trim()
    if (trimmed.isEmpty()) {
        throw IllegalStateException("Укажите email для чека")
    }
    return trimmed
}

/**
 * Прямое подключение к личному кабинету без серверного адаптера.
 * Cookie и CSRF живут только в памяти процесса; пароль не сохраняется.
 */
class CabinetClient {

    private val cookieStore = mutableMapOf<String, List<Cookie>>()
    // Запросы к кабинету могут идти параллельно (загрузка экрана и действие
    // пользователя), поэтому разделяемое состояние должно быть потокобезопасным.
    private val pendingChanges = ConcurrentHashMap<String, PendingChange>()

    /**
     * Общий замок поколения, cookie и pendingChanges: bump и очистка
     * не должны разъезжаться с записью jar, иначе устаревший вход
     * сотрёт cookie уже новой сессии.
     */
    private val sessionLock = Any()

    @Volatile
    private var cachedDashboard: Dashboard? = null

    @Volatile
    private var agreementId: String? = null

    /**
     * Поколение cookie: clearSession() увеличивает его даже если loginMutex
     * сейчас держит параллельный вход. Иначе logout успевал стереть cookie,
     * а вход тут же записывал новую сессию уже «после» выхода.
     */
    private val sessionEpoch = SessionEpoch()

    /** Поколение запроса на потоке execute(): cookie чужой эпохи не пишем. */
    private val requestEpoch = ThreadLocal<Int>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            // Ответы без Set-Cookie не должны стирать сессию, полученную на предыдущих шагах.
            if (cookies.isEmpty()) return
            val started = requestEpoch.get()
            // Несколько запросов могут идти одновременно (загрузка экрана и действие
            // пользователя), а OkHttp вызывает CookieJar из разных потоков. Без блокировки
            // параллельная запись в обычный HashMap может потерять свежие cookie сессии.
            synchronized(sessionLock) {
                if (started != null && !sessionEpoch.isCurrent(started)) return
                synchronized(cookieStore) {
                    // Ключ включает path: cookie с одинаковым именем, но разными
                    // путями (/ и /api) — разные cookie, их нельзя схлопывать.
                    fun key(cookie: Cookie): String =
                        "${cookie.name}\u0000${cookie.domain}\u0000${cookie.path}"
                    // Cookie шлюза оплаты не смешиваем с кабинетом: jar общий,
                    // а платёжный хост к сессии абонента не относится.
                    if (!url.host.equals(BASE_HOST, ignoreCase = true)) return
                    // RFC 6265: ответ может ставить cookie только своему хосту
                    // или его поддомену. Иначе шлюз «впрыснул» бы cookie в кабинет.
                    val host = url.host.lowercase()
                    val accepted = cookies.filter { cookie ->
                        val domain = cookie.domain.trimStart('.').lowercase()
                        host == domain || host.endsWith(".$domain")
                    }
                    if (accepted.isEmpty()) return
                    accepted.groupBy { it.domain.trimStart('.').lowercase() }.forEach { (domain, group) ->
                        val merged = cookieStore[domain].orEmpty()
                            .associateBy(::key)
                            .toMutableMap()
                        group.forEach { merged[key(it)] = it }
                        cookieStore[domain] = merged.values.toList()
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val started = requestEpoch.get()
            // Запрос чужой эпохи не должен уносить cookie уже сброшенной сессии.
            return synchronized(sessionLock) {
                if (started != null && !sessionEpoch.isCurrent(started)) {
                    return@synchronized emptyList()
                }
                synchronized(cookieStore) {
                    val now = System.currentTimeMillis()
                    // Истёкшие cookie больше не отдаём и сразу вычищаем из памяти:
                    // иначе хранилище растёт, а при скачке часов старое значение
                    // могло бы снова пройти фильтр expiresAt.
                    val domains = cookieStore.keys.toList()
                    for (domain in domains) {
                        val kept = cookieStore[domain].orEmpty().filter { it.expiresAt > now }
                        if (kept.isEmpty()) cookieStore.remove(domain) else cookieStore[domain] = kept
                    }
                    // На платёжный шлюз cookie кабинета не отправляем.
                    if (!url.host.equals(BASE_HOST, ignoreCase = true)) {
                        return@synchronized emptyList()
                    }
                    cookieStore.values.flatten()
                        .filter { it.matches(url) && it.expiresAt > now }
                        // RFC 6265 §5.4: одноимённые cookie с более длинным path
                        // должны идти первыми, иначе сервер прочитает устаревшую.
                        .sortedByDescending { it.path.length }
                }
            }
        }
    }

    /** Метка запроса, которому разрешён переход на внешний платёжный шлюз. */
    private object GatewayRedirect

    private val http = cabinetHttpClient(retryOnConnectionFailure = true)

    /**
     * Неидемпотентные POST (оплата, обещанный платёж, блокировка, смена
     * пароля) нельзя повторять при обрыве: OkHttp иначе отправил бы ту же
     * форму второй раз. GET и безопасные чтения остаются на клиенте с retry.
     */
    private val httpNoRetry = cabinetHttpClient(retryOnConnectionFailure = false)

    private fun cabinetHttpClient(retryOnConnectionFailure: Boolean): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .retryOnConnectionFailure(retryOnConnectionFailure)
            // Debug-demo отдаёт фикстуры до сокета: кабинет в этом режиме не открываем.
            .addInterceptor { chain ->
                ru.vidikon.lk.demo.DemoMode.intercept(chain.request())
                    ?: chain.proceed(chain.request())
            }
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // Общий предел операции: медленный сервер не должен держать запрос
            // и busy-флаг экрана неограниченно долго.
            .callTimeout(90, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                // Первый адрес запроса всегда должен быть доверенным origin.
                val request = chain.request()
                if (request.url.scheme != "https" || request.url.host != BASE_HOST) {
                    throw IOException("Кабинет перенаправил на небезопасный адрес")
                }
                chain.proceed(
                    request.newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .header("Accept-Language", "ru,en;q=0.8")
                        .build(),
                )
            }
            // Прикладной интерсептор видит только исходный запрос: редиректы
            // обрабатывает OkHttp ниже по цепочке. Поэтому каждый переход
            // проверяется сетевым интерсептором — иначе 302/307 на чужой хост
            // или http выполнялся бы молча, а при 307 OkHttp повторял бы POST
            // с логином и паролем уже на другой хост.
            .addNetworkInterceptor { chain ->
                ensureTrustedHop(chain.request())
                chain.proceed(chain.request())
            }
            .build()

    /**
     * Каждый сетевой переход выполняется только к доверенному origin.
     * Единственное исключение — переход на платёжный шлюз после отправки
     * формы оплаты: его адрес приложение только возвращает пользователю.
     */
    private fun ensureTrustedHop(request: Request) {
        val url = request.url
        val trusted = url.scheme == "https" && url.host.equals(BASE_HOST, ignoreCase = true)
        if (trusted) return
        // Шлюз тоже только по https: http-хоп увёл бы данные платежа
        // открытым текстом ещё до проверки итогового адреса.
        val gateway = request.tag(GatewayRedirect::class.java) != null && url.scheme == "https"
        if (!gateway) {
            throw IOException("Кабинет перенаправил на небезопасный адрес")
        }
    }

    /** Параллельные входы затирали бы cookie друг друга. */
    private val loginMutex = Mutex()

    suspend fun login(login: String, password: String): LoginResult =
        loginMutex.withLock { loginLocked(login, password) }

    private suspend fun loginLocked(login: String, password: String): LoginResult {
        // Поколение фиксируем до сети: параллельный clearSession() не должен
        // отдать наружу успех входа, чьи cookie уже стёр выход.
        var startedEpoch = sessionEpoch.current()
        try {
            return loginLockedBody(login, password, startedEpoch) { startedEpoch = it }
        } catch (exception: CancellationException) {
            // Отмена входа снимает cookie только своей эпохи: чужой logout
            // уже поднял поколение и новую сессию трогать нельзя.
            clearSessionCookies(startedEpoch)
            throw exception
        }
    }

    private suspend fun loginLockedBody(
        login: String,
        password: String,
        initialEpoch: Int,
        onEpoch: (Int) -> Unit,
    ): LoginResult {
        var startedEpoch = initialEpoch
        // Cookie старой сессии не стираем заранее: при сетевом сбое
        // reauthenticate должен оставить текущую сессию рабочей. Кэш
        // кабинета от прежней сессии недействителен в любом случае.
        invalidateDashboardIfCurrent(startedEpoch)
        synchronized(sessionLock) {
            if (sessionEpoch.isCurrent(startedEpoch)) agreementId = null
        }
        var start = fetch("/")
        var csrf = csrfFrom(start.html)
        // Если кабинет уже открыт старой сессией, форму входа не покажут:
        // POST логина мог бы «успешно» вернуть чужой кабинет и выдать его за
        // вход нужным логином. Чистим сессию только после удачного запроса,
        // чтобы сетевой сбой не оставил текущую сессию без cookie.
        if (csrf == null || !looksLikeLogin(start)) {
            // Сброс без нового поколения оставлял in-flight ответы прежней
            // сессии: они записывали cookie обратно, и POST логина уходил
            // уже со смешанными cookie. Своё поколение обновляем, иначе
            // вход принял бы собственный сброс за параллельный logout.
            startedEpoch = resetCookiesForFreshLogin()
            onEpoch(startedEpoch)
            start = fetch("/")
            csrf = csrfFrom(start.html)
        }
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }
        if (csrf == null) return LoginResult.Failure("Не удалось получить CSRF-токен кабинета")
        if (hasCaptcha(start.html)) {
            return LoginResult.Failure("Кабинет запросил капчу — откройте сайт в браузере")
        }

        val response = try {
            submit(
                "/api.php?r=site/login",
                mapOf(
                    "LoginForm[login]" to login,
                    "LoginForm[password]" to password,
                    "YII_CSRF_TOKEN" to csrf,
                    "yt0" to "Enter",
                ),
                referer = "$BASE_URL/",
            )
        } catch (exception: PasswordChangeRequiredException) {
            // 401/403 страницы смены пароля — не отказ в учётных данных:
            // кабинет уже принял логин и требует задать новый пароль.
            return passwordChangeRequiredFromLogin(exception, login, csrf, startedEpoch)
        } catch (exception: SessionExpiredException) {
            // Кабинет отвечает 401 на неверные данные, а 401 со страницей
            // входа общий разбор считает истёкшей сессией. На форме входа
            // это именно неверный логин/пароль.
            return LoginResult.Failure("Неверный логин или пароль")
        }
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }

        if (looksLikeLogin(response)) {
            // Капча после POST — не неверный пароль: честно объясняем причину.
            if (hasCaptcha(response.html)) {
                return LoginResult.Failure("Кабинет запросил капчу — откройте сайт в браузере")
            }
            return LoginResult.Failure(messageFrom(response.html) ?: "Неверный логин или пароль")
        }
        if (looksLikePasswordChange(response)) {
            val pending = parsePasswordForm(response.html, login, csrf)
                ?: fallbackPasswordForm(login, csrf)
                ?: return LoginResult.Failure("Не удалось разобрать форму смены пароля")
            val pendingToken = UUID.randomUUID().toString()
            rememberPending(pendingToken, pending.second)
            if (!sessionEpoch.isCurrent(startedEpoch)) {
                clearSessionCookies(startedEpoch)
                return LoginResult.Failure("Сессия кабинета сброшена")
            }
            return LoginResult.PasswordChangeRequired(pendingToken, pending.first)
        }

        val dashboard = try {
            loadDashboard()
        } catch (exception: PasswordChangeRequiredException) {
            // Эвристика ответа логина могла не сработать, но сам кабинет всё равно
            // редиректит на смену пароля. Повторно читаем форму уже из этой сессии.
            val form = passwordChangeForm()
            val pendingToken = UUID.randomUUID().toString()
            rememberPending(
                pendingToken,
                PendingChange(
                    login,
                    form.action,
                    form.csrf,
                    form.r,
                    form.submitName,
                    form.submitValue,
                ),
            )
            if (!sessionEpoch.isCurrent(startedEpoch)) {
                clearSessionCookies(startedEpoch)
                return LoginResult.Failure("Сессия кабинета сброшена")
            }
            return LoginResult.PasswordChangeRequired(pendingToken, form)
        } catch (exception: PasswordChangeRequiredException) {
            // После принятого логина 401/403 формы смены пароля нельзя
            // выдавать за неверный логин: сессия есть, кабинет ждёт новый пароль.
            return passwordChangeRequiredFromLogin(exception, login, csrf, startedEpoch)
        } catch (exception: SessionExpiredException) {
            // Мы только что отправили форму входа: если кабинет всё равно
            // показывает страницу входа, учётные данные не приняты. «Сессия
            // истекла» сразу после логина только путает пользователя.
            return LoginResult.Failure("Неверный логин или пароль")
        }
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }
        // Успешный вход закрывает прежние токены смены пароля этой сессии.
        clearPendingChanges()
        rememberDashboardIfCurrent(startedEpoch, dashboard)
        return LoginResult.Success(UUID.randomUUID().toString(), dashboard.balance, dashboard.accounts)
    }

    suspend fun changePassword(
        pendingToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): LoginResult = withContext(NonCancellable) {
        loginMutex.withLock {
            changePasswordLocked(pendingToken, currentPassword, newPassword, confirmPassword)
        }
    }

    private suspend fun changePasswordLocked(
        pendingToken: String,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): LoginResult {
        val startedEpoch = sessionEpoch.current()
        val pending = pendingChange(pendingToken)
            ?: return LoginResult.Failure("Нет активной сессии смены пароля")
        if (newPassword != confirmPassword) {
            return LoginResult.Failure("Пароли не совпадают")
        }
        if (newPassword.length < 6) {
            return LoginResult.Failure("Пароль не должен быть меньше 6 символов")
        }

        val response = submit(
            pending.action,
            mapOf(
                "pass" to currentPassword,
                "newpass" to newPassword,
                "newpassconfirm" to confirmPassword,
                "YII_CSRF_TOKEN" to pending.csrf,
                "r" to pending.r,
                pending.submitName to pending.submitValue,
            ),
            referer = "$BASE_URL/api.php?r=password/index",
            retryOnFailure = false,
        )
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }
        if (looksLikeLogin(response)) {
            // Кабинет обрывает сессию сразу после успешной смены пароля и отдаёт
            // страницу входа. Явно выходим (login() очищает cookie) и входим
            // заново уже с новым паролем. Это подтверждает смену и даёт рабочую
            // сессию, а не мёртвую.
            val verified = loginAfterPasswordChange(
                loginName = pending.login,
                newPassword = newPassword,
                currentPassword = currentPassword,
                alreadyLocked = true,
                startedEpoch = startedEpoch,
            )
            restorePendingOnFailure(verified, pendingToken, pending)
            return verified
        }
        // Валидация не прошла: кабинет снова показывает ту же форму.
        // Не пытаемся входить новым паролем — иначе пользователь увидит
        // «неверный логин или пароль» вместо причины отказа.
        val stillOnForm = Jsoup.parse(response.html)
            .getElementsByAttributeValue("name", "newpass").isNotEmpty()
        if (stillOnForm) {
            // Токен оставляем рабочим, иначе после первой же ошибки (например,
            // слишком простой пароль) повторная отправка с этого экрана была бы
            // невозможна. Форму перечитываем: кабинет мог выдать новый CSRF.
            parsePasswordForm(
                response.html,
                pending.login,
                csrfFrom(response.html) ?: pending.csrf,
            )?.second?.let { refreshed -> rememberPending(pendingToken, refreshed) }
            return LoginResult.Failure(
                messageFrom(response.html)
                    ?: errorText(response.html)
                    ?: "Не удалось сменить пароль",
            )
        }
        // Ответ не форма и не страница входа: успех не доказан. Проверяем
        // новый пароль повторным входом.
        val verified = loginAfterPasswordChange(
            loginName = pending.login,
            newPassword = newPassword,
            currentPassword = currentPassword,
            alreadyLocked = true,
            startedEpoch = startedEpoch,
        )
        restorePendingOnFailure(verified, pendingToken, pending)
        return verified
    }

    /**
     * Токен смены пароля теряется, когда проверка нового пароля выполняется
     * через attemptLogin → login(): тот очищает сессию вместе с pendingChanges.
     * Прежний CSRF после повторного входа уже недействителен: форму
     * перечитываем, а если это не удалось — токен не восстанавливаем.
     */
    private suspend fun restorePendingOnFailure(
        result: LoginResult,
        pendingToken: String,
        pending: PendingChange,
    ) {
        if (!shouldRestorePendingChange(result)) return
        val refreshed = pendingChangeFromRefreshedForm(
            previous = pending,
            refreshed = runCatching { passwordChangeForm() }.getOrNull(),
        ) ?: return
        rememberPending(pendingToken, refreshed)
    }

    /**
     * Повторный вход после смены пароля — единственное доказательство того,
     * что новый пароль действительно принят. Страница входа в ответ на POST
     * неоднозначна: её отдаёт и успешная смена, и истёкшая сессия/неверный
     * CSRF Поэтому сначала входим новым паролем, а при отказе проверяем
     * старый: если он ещё работает, сохранённый профиль не перезаписываем.
     */
    private suspend fun loginAfterPasswordChange(
        loginName: String,
        newPassword: String,
        currentPassword: String?,
        alreadyLocked: Boolean = false,
        startedEpoch: Int = sessionEpoch.current(),
    ): LoginResult {
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }
        val verified = attemptLogin(loginName, newPassword, alreadyLocked)
        if (verified is LoginResult.Success) return verified
        if (verified is LoginResult.PasswordChangeRequired) {
            // Новый пароль принят, но кабинет требует сменить его ещё раз.
            return LoginResult.Failure(
                message = "Пароль изменён, но кабинет требует сменить его ещё раз. " +
                    "Войдите с новым паролем.",
                passwordChanged = true,
            )
        }
        val newPasswordError = (verified as? LoginResult.Failure)?.message
            ?: "нет связи с кабинетом"

        // Если старый пароль всё ещё работает, смена не произошла: кабинет
        // отклонил форму (истёкшая сессия, CSRF, проверка сложности). Нельзя
        // затирать рабочий пароль в профиле непроверенным новым.
        if (!currentPassword.isNullOrBlank() && currentPassword != newPassword) {
            val oldPassword = attemptLogin(loginName, currentPassword, alreadyLocked)
            if (oldPassword is LoginResult.Success) {
                return LoginResult.Failure(
                    message = "Кабинет не принял новый пароль. Пароль не изменён: $newPasswordError",
                    passwordChanged = false,
                )
            }
        }
        return LoginResult.Failure(
            message = "Не удалось подтвердить смену пароля: $newPasswordError",
            passwordChanged = false,
        )
    }

    private suspend fun attemptLogin(
        loginName: String,
        password: String,
        alreadyLocked: Boolean = false,
    ): LoginResult = try {
        if (alreadyLocked) loginLocked(loginName, password) else login(loginName, password)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        LoginResult.Failure(exception.message ?: "нет связи с кабинетом")
    }

    /** Загружает форму смены пароля из уже авторизованной сессии. */
    suspend fun passwordChangeForm(): PasswordChangeForm {
        val page = fetch("/api.php?r=password")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        val csrf = csrfFrom(page.html)
        return parsePasswordForm(page.html, "", csrf)?.first
            ?: fallbackPasswordForm("", csrf)?.first
            ?: throw IllegalStateException("Не удалось разобрать форму смены пароля")
    }

    /**
     * Пытается продолжить в кабинете со стоковым паролем, не меняя его.
     * Возвращает обычную сессию, если сайт больше не требует смены пароля.
     */
    suspend fun continueWithCurrentPassword(): LoginResult = loginMutex.withLock {
        val startedEpoch = sessionEpoch.current()
        try {
            // Кэш мог хранить кабинет до требования смены пароля: проверяем заново.
            invalidateDashboardIfCurrent(startedEpoch)
            val dashboard = dashboard()
            if (!continuePasswordEpochCurrent(startedEpoch, sessionEpoch.current())) {
                return@withLock LoginResult.Failure("Сессия кабинета сброшена")
            }
            LoginResult.Success(UUID.randomUUID().toString(), dashboard.balance, dashboard.accounts)
        } catch (exception: PasswordChangeRequiredException) {
            LoginResult.Failure("Кабинет всё ещё требует смены пароля")
        } catch (exception: SessionExpiredException) {
            LoginResult.Failure("Сессия кабинета истекла")
        } catch (exception: CancellationException) {
            // Отмена корутины — не сбой кабинета: пробрасываем дальше.
            throw exception
        } catch (exception: Exception) {
            LoginResult.Failure(exception.message ?: "Не удалось продолжить без смены пароля")
        }
    }

    /** Меняет пароль из уже авторизованной сессии, не перелогиниваясь. */
    suspend fun changePasswordInSession(
        form: PasswordChangeForm,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        loginName: String,
    ): PasswordChangeResult = withContext(NonCancellable) {
        loginMutex.withLock {
            changePasswordInSessionLocked(form, currentPassword, newPassword, confirmPassword, loginName)
        }
    }

    private suspend fun changePasswordInSessionLocked(
        form: PasswordChangeForm,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        loginName: String,
    ): PasswordChangeResult {
        val startedEpoch = sessionEpoch.current()
        if (newPassword != confirmPassword) {
            return PasswordChangeResult.Failure("Пароли не совпадают")
        }
        if (newPassword.length < 6) {
            return PasswordChangeResult.Failure("Пароль не должен быть меньше 6 символов")
        }

        val response = submit(
            form.action,
            mapOf(
                "pass" to currentPassword,
                "newpass" to newPassword,
                "newpassconfirm" to confirmPassword,
                "YII_CSRF_TOKEN" to form.csrf,
                "r" to form.r,
                form.submitName to form.submitValue,
            ),
            referer = "$BASE_URL/api.php?r=password/index",
            retryOnFailure = false,
        )
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return PasswordChangeResult.Failure("Сессия кабинета сброшена")
        }
        if (looksLikeLogin(response)) {
            // После успешной смены кабинет сразу разрывает сессию и возвращает
            // на страницу входа. Явно выходим и входим заново с новым паролем,
            // чтобы у приложения была рабочая сессия.
            return loginAfterPasswordChange(
                loginName = loginName,
                newPassword = newPassword,
                currentPassword = currentPassword,
                alreadyLocked = true,
                startedEpoch = startedEpoch,
            ).toPasswordChangeResult()
        }
        // При ошибке валидации кабинет снова отдаёт ту же форму.
        val stillOnForm = Jsoup.parse(response.html)
            .getElementsByAttributeValue("name", "newpass").isNotEmpty()
        if (stillOnForm) {
            val detail = messageFrom(response.html) ?: errorText(response.html)
            // Обновляем форму для повтора: CSRF/action могли измениться,
            // а экран остаётся открытым и позволяет исправить пароль.
            val refreshed = parsePasswordForm(
                response.html,
                loginName,
                csrfFrom(response.html) ?: form.csrf,
            )?.first
            return PasswordChangeResult.Failure(
                detail ?: "Не удалось сменить пароль",
                refreshed,
            )
        }
        // Ответ не содержит ни формы, ни страницы входа. Это может быть 200-я
        // страница ошибки или промежуточный экран, поэтому успех не считаем
        // доказанным: проверяем новый пароль свежим входом.
        invalidateDashboardIfCurrent(startedEpoch)
        return loginAfterPasswordChange(
            loginName = loginName,
            newPassword = newPassword,
            currentPassword = currentPassword,
            alreadyLocked = true,
            startedEpoch = startedEpoch,
        ).toPasswordChangeResult()
    }

    private fun LoginResult.toPasswordChangeResult(): PasswordChangeResult = when (this) {
        is LoginResult.Success -> PasswordChangeResult.Changed(this)
        is LoginResult.Failure -> PasswordChangeResult.Failure(message, passwordChanged = passwordChanged)
        is LoginResult.PasswordChangeRequired -> PasswordChangeResult.Failure(
            "Пароль изменён, но кабинет снова запросил его смену",
        )
    }

    suspend fun dashboard(): Dashboard {
        cachedDashboard?.let { return it }
        val started = sessionEpoch.current()
        val loaded = loadDashboard()
        rememberDashboardIfCurrent(started, loaded)
        return loaded
    }

    suspend fun payments(from: String? = null, to: String? = null): PaymentsResponse {
        val startedEpoch = sessionEpoch.current()
        // История запрашивается и после зачисления: кэш кабинета устарел.
        invalidateDashboardIfCurrent(startedEpoch)
        val history = fetch(historyUrl("/api.php?r=payment/history", from, to))
        if (looksLikeLogin(history)) throw SessionExpiredException()
        ensureNotPasswordChange(history)
        val promised = fetch(historyUrl("/api.php?r=payment/promisedhistory", from, to))
        if (looksLikeLogin(promised)) throw SessionExpiredException()
        ensureNotPasswordChange(promised)
        val items = parsePayments(history.html)
        val promisedItems = parsePayments(promised.html)
        // Пустая история бывает законной (за период ничего не было), но если
        // кабинет вместо таблицы отдал 200-страницу ошибки, пользователь не
        // должен видеть «платежей нет» вместо причины сбоя.
        if (items.isEmpty()) failOnErrorPage(history.html)
        if (promisedItems.isEmpty()) failOnErrorPage(promised.html)
        return PaymentsResponse(items, promisedItems)
    }

    /**
     * Только история платежей — лёгкий запрос для частых проверок зачисления:
     * полный payments() тянет ещё и историю обещанных платежей.
     */
    /** Строки «Поступившие платежи…» и «Расход…» со страницы состояния счёта. */
    suspend fun invoiceMonthTotals(): InvoiceMonthTotals {
        val page = fetch("/api.php?r=invoice/info")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val totals = parseInvoiceMonthTotals(page.html)
        if (totals.paymentsAmount == null && totals.spendAmount == null) {
            failOnErrorPage(page.html)
        }
        return totals
    }

    /**
     * Страница «Расход средств». Без периода открывает текущий месяц кабинета;
     * с периодом повторяет GET «Применить».
     */
    suspend fun invoiceCharges(
        period: SpendingMonth? = null,
        agrmid: String? = null,
        vgid: String? = null,
    ): InvoiceChargesPage {
        val path = if (period == null) {
            "/api.php?r=invoice/charges"
        } else {
            fullUrl("/api.php").newBuilder()
                .addQueryParameter("r", "invoice/charges")
                .addQueryParameter("step", "1")
                .addQueryParameter("params[1][agrmid]", agrmid?.takeIf { it.isNotBlank() } ?: "0")
                .addQueryParameter("params[1][vgid]", vgid?.takeIf { it.isNotBlank() } ?: "0")
                .addQueryParameter("params[1][period]", spendingPeriodValue(period))
                .addQueryParameter("yt0", "Применить")
                .build()
                .toString()
        }
        val page = fetch(path)
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val parsed = parseInvoiceChargesPage(page.html)
        if (parsed.form.contract == null && parsed.rows.isEmpty()) {
            failOnErrorPage(page.html)
            throw IllegalStateException(errorText(page.html) ?: "Не удалось загрузить расход средств")
        }
        return parsed
    }

    /** Страница «Доступный интернет»: только GET, без подключения услуги. */
    suspend fun availableInternetPage(): AvailableInternetPage {
        val page = fetch(AVAILABLE_INTERNET_PAGE_PATH)
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        return parseAvailableInternetPage(page.html)
            ?: throw IllegalStateException(
                errorText(page.html) ?: "Не удалось загрузить страницу «Доступный интернет»",
            )
    }

    /**
     * Подключает «Доступный интернет» тем же GET ajax, что кнопка сайта,
     * затем открывает account/index, как complete-обработчик страницы.
     * Вызывается только по явному нажатию в приложении.
     */
    suspend fun connectAvailableInternet(): Dashboard {
        val plan = availableInternetConnectPlan()
        try {
            val page = fetch(
                plan.request.path.ifBlank { AVAILABLE_INTERNET_CONNECT_PATH },
                referer = "$BASE_URL$AVAILABLE_INTERNET_PAGE_PATH",
                ajax = plan.request.ajax,
            )
            if (looksLikeLogin(page)) throw SessionExpiredException()
            ensureNotPasswordChange(page)
        } catch (exception: SessionExpiredException) {
            throw exception
        } catch (exception: PasswordChangeRequiredException) {
            throw exception
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Сайт в complete всё равно уходит на account/index.
        }
        invalidateDashboardIfCurrent(sessionEpoch.current())
        return dashboard()
    }

    suspend fun paymentHistory(): List<Payment> {
        val startedEpoch = sessionEpoch.current()
        // История запрашивается и после зачисления: кэш кабинета устарел.
        invalidateDashboardIfCurrent(startedEpoch)
        val history = fetch(historyUrl("/api.php?r=payment/history", null, null))
        if (looksLikeLogin(history)) throw SessionExpiredException()
        ensureNotPasswordChange(history)
        val items = parsePayments(history.html)
        // Пустая история законна, но 200-страницу ошибки не прячем за «пусто».
        if (items.isEmpty()) failOnErrorPage(history.html)
        return items
    }

    /** Загружает данные для нативной формы оплаты кабинета. */
    suspend fun paymentForm(): PaymentFormInfo {
        val page = fetch("/api.php?r=payment/pay")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        return parsePaymentForm(page.html)
            ?: throw IllegalStateException(
                errorText(page.html) ?: "Не удалось загрузить форму оплаты",
            )
    }

    /** Загружает условия обещанного платежа для выбранного договора. */
    suspend fun promisedPayment(): PromisedPaymentInfo {
        val url = fullUrl("/api.php?r=payment/promised").newBuilder()
            .addQueryParameter("step", "1")
            .addQueryParameter("params[1][agrmid]", currentAgreementId())
            .build()
            .toString()
        val page = fetch(url)
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        return parsePromisedInfo(page.html)
            ?: throw IllegalStateException(promisedErrorMessage(page.html))
    }

    /**
     * Отправляет форму оплаты и возвращает адрес платёжного шлюза,
     * куда пользователь вводит данные карты уже в системном браузере.
     */
    suspend fun submitPayment(sum: String, email: String): String {
        val startedEpoch = sessionEpoch.current()
        val amount = cabinetAmount(sum)
            ?: throw IllegalStateException("Неверная сумма платежа")
        // Чек по закону отправляется на email, поэтому пустой адрес не принимаем
        // даже в обход интерфейса: кабинет не должен создавать платёж без чека.
        val receiptEmail = receiptEmailOrThrow(email)
        val form = paymentForm()
        val csrf = form.csrf ?: throw IllegalStateException("Не удалось получить CSRF-токен оплаты")
        val agrmid = form.agrmid ?: throw IllegalStateException("Не удалось определить договор")
        val page = submit(
            "/api.php?r=payment/paymaster",
            mapOf(
                "params[2][sum]" to amount,
                "params[2][agrmid]" to agrmid,
                "step" to "2",
                "YII_CSRF_TOKEN" to csrf,
                "email" to receiptEmail,
                "mobile" to "",
                "yt0" to "Оплатить",
            ),
            referer = "$BASE_URL/api.php?r=payment/pay",
            // Успех этой формы — переход на платёжный шлюз.
            gatewayRedirect = true,
            retryOnFailure = false,
        )
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        // Редирект на внешний платёжный шлюз — это уже успех. На странице шлюза
        // могут быть свои элементы с классом .error, не относящиеся к кабинету:
        // проверять по ним отказ нельзя, иначе пользователь не попадёт на оплату.
        val finalUrl = page.url.toHttpUrl()
        // Ввод карты допустим только на HTTPS: http-страницу шлюза не открываем.
        if (finalUrl.scheme == "http") {
            throw IllegalStateException("Платёжный шлюз открыт по незащищённому адресу")
        }
        val externalGateway = finalUrl.scheme == "https" &&
            !finalUrl.host.equals(BASE_HOST, ignoreCase = true)
        if (externalGateway) {
            // После оплаты баланс и история изменятся: кэш больше не актуален.
            invalidateDashboardIfCurrent(startedEpoch)
            return page.url
        }
        // Ответ остался на внутреннем адресе кабинета: это не шлюз, а форма
        // с ошибкой или промежуточная страница. Не отдаём её как адрес оплаты.
        paymentRejection(page.html)?.let { throw IllegalStateException(it) }
        throw IllegalStateException(
            errorText(page.html) ?: "Кабинет не перенаправил на платёжный шлюз",
        )
    }

    /** Подтверждает обещанный платёж на ту же сумму, что и на сайте кабинета. */
    suspend fun submitPromisedPayment(info: PromisedPaymentInfo, sum: String) {
        val startedEpoch = sessionEpoch.current()
        val amount = cabinetAmount(sum)
            ?: throw IllegalStateException("Неверная сумма платежа")
        val csrf = info.csrf ?: throw IllegalStateException("Не удалось получить CSRF-токен платежа")
        val agrmid = info.agrmid ?: throw IllegalStateException("Не удалось определить договор")
        val page = submit(
            "/api.php?r=payment/promised",
            mapOf(
                "params[2][sum]" to amount,
                "params[1][agrmid]" to agrmid,
                "step" to "2",
                "YII_CSRF_TOKEN" to csrf,
                "yt0" to "Оплатить",
            ),
            referer = "$BASE_URL/api.php?r=payment/promised",
            retryOnFailure = false,
        )
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        if (promisedPaymentSucceeded(page.html, page.url)) {
            invalidateDashboardIfCurrent(startedEpoch)
            return
        }
        throw IllegalStateException(errorText(page.html) ?: "Не удалось провести обещанный платеж")
    }

    suspend fun profile(): ProfileInfo {
        val page = fetch("/api.php?r=profile/index")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val info = parseProfile(page.html)
        // Ни одного распознанного поля: страница ошибки/WAF со статусом 200
        // не должна выглядеть как «пустой профиль».
        if (info.fio == null && info.phone == null &&
            info.address == null && info.addressDetail == null
        ) {
            throw IllegalStateException(
                errorText(page.html) ?: "Кабинет вернул пустую страницу профиля",
            )
        }
        return info
    }

    // MARK: Смена тарифного плана

    /** step=1: учётные записи активной сессии, по которым доступна смена тарифа. */
    suspend fun tariffChangeAccounts(): List<TariffChangeAccount> {
        val page = fetch(fullUrl("/api.php?r=internet/tariffChanging&step=1").toString())
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val accounts = parseTariffChangeAccounts(page.html)
        if (accounts.isEmpty()) {
            throw IllegalStateException("Смена тарифа недоступна для этого аккаунта")
        }
        return accounts
    }

    /** step=2: тарифы, доступные для смены у выбранной учётной записи. */
    suspend fun tariffOptions(vgid: String): List<TariffOption> {
        val url = fullUrl("/api.php").newBuilder()
            .addQueryParameter("r", "internet/tariffChanging")
            .addQueryParameter("step", "2")
            .addQueryParameter("params[2][vgid]", vgid)
            .build()
        val page = fetch(url.toString())
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val options = parseTariffOptions(page.html)
        if (options.isEmpty()) {
            throw IllegalStateException("Тарифы, доступные для смены, не найдены")
        }
        return options
    }

    /** step=3: страница подтверждения — учётная запись, тариф, дата по умолчанию. */
    suspend fun tariffChangeInfo(vgid: String, tarid: String): TariffChangeInfo {
        val url = fullUrl("/api.php").newBuilder()
            .addQueryParameter("r", "internet/tariffChanging")
            .addQueryParameter("step", "3")
            .addQueryParameter("params[2][vgid]", vgid)
            .addQueryParameter("params[3][tarid]", tarid)
            .build()
        val page = fetch(url.toString())
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        return parseTariffChangeInfo(page.html)
            ?: throw IllegalStateException("Не удалось разобрать форму смены тарифа")
    }

    /**
     * Планирует смену тарифа на выбранную дату. Сайт отправляет эту форму
     * GET-ом (у формы нет method, только поля), без CSRF: повторяем точный
     * запрос браузера, а не POST с телом.
     */
    suspend fun submitTariffChange(vgid: String, tarid: String, date: String): String {
        val startedEpoch = sessionEpoch.current()
        val url = fullUrl("/api.php").newBuilder()
            .addQueryParameter("params[4][changetime]", date)
            .addQueryParameter("yt0", "Сменить")
            .addQueryParameter("step", "4")
            .addQueryParameter("params[2][vgid]", vgid)
            .addQueryParameter("params[3][tarid]", tarid)
            .addQueryParameter("r", "internet/tariffChanging")
            .build()
        val page = fetch(url.toString())
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        // Успех только по положительному маркеру: возврат к списку учёток,
        // отсутствие кнопки и ошибка в .page-message раньше давали ложное
        // «запланировано».
        if (!tariffChangeSucceeded(page.html, page.url)) {
            throw IllegalStateException(
                tariffChangeFailureText(page.html) ?: "Не удалось запланировать смену тарифа",
            )
        }
        // Тариф сменится — закэшированный баланс/услуги уже неактуальны.
        invalidateDashboardIfCurrent(startedEpoch)
        return "Смена тарифного плана запланирована"
    }

internal fun parseTariffChangeAccounts(html: String): List<TariffChangeAccount> {
        val doc = Jsoup.parse(html)
        val accounts = mutableListOf<TariffChangeAccount>()
        for (row in doc.select("tr[class*=tariff-changing-vgroups]")) {
            val vgid = Regex("tariff-changing-vgroups-(\\d+)").find(row.attr("class"))?.groupValues?.get(1)
                ?: continue
            val link = row.selectFirst("a[href*=tariffChanging]") ?: continue
            val cells = row.select("td")
            accounts.add(
                TariffChangeAccount(
                    vgid = vgid,
                    account = link.text().trim(),
                    currentTariff = cells.getOrNull(1)?.text()?.trim().orEmpty(),
                    fee = cells.getOrNull(2)?.text()?.trim().orEmpty(),
                ),
            )
        }
        return accounts
    }

internal fun parseTariffOptions(html: String): List<TariffOption> {
        val doc = Jsoup.parse(html)
        val options = mutableListOf<TariffOption>()
        for (row in doc.select("tr:has(a[href*=tariffChanging])")) {
            val link = row.selectFirst("a[href*=tariffChanging]") ?: continue
            val href = link.attr("href")
            // Относительный href кабинета («/api.php?...») не является абсолютным
            // URL: сначала резолвим его от BASE_URL, иначе tarid терялся.
            val tarid = tariffIdFromHref(href) ?: continue
            val cells = row.select("td")
            options.add(
                TariffOption(
                    tarid = tarid,
                    name = link.text().trim(),
                    description = cells.getOrNull(1)?.text()?.trim().orEmpty(),
                    fee = cells.getOrNull(2)?.text()?.trim().orEmpty(),
                ),
            )
        }
        return options
    }

internal fun parseTariffChangeInfo(html: String): TariffChangeInfo? {
        val doc = Jsoup.parse(html)
        val vgid = doc.selectFirst("#params_2_vgid")?.attr("value")?.trim().orEmpty()
        val tarid = doc.selectFirst("#params_3_tarid")?.attr("value")?.trim().orEmpty()
        if (vgid.isEmpty() || tarid.isEmpty()) return null
        val account = Regex("(?s)Учётная запись:.*?<strong>([^<]+)</strong>").find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val tariff = Regex("(?s)Выбранный тарифный план:.*?<strong>([^<]+)</strong>").find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val defaultDate = doc.selectFirst("#params_4_changetime")?.attr("value")?.trim().orEmpty()
        return TariffChangeInfo(
            vgid = vgid,
            tarid = tarid,
            account = account,
            tariff = tariff,
            defaultDate = defaultDate,
        )
    }

    /** Загружает страницу добровольной блокировки с уже выбранными договором и учётной записью. */
    suspend fun voluntaryBlockForm(): VoluntaryBlockForm {
        val agrmid = currentAgreementId()
        // Значения из HTML могут содержать символы, которые нельзя склеивать
        // в query вручную: собираем URL через HttpUrl.
        val baseUrl = fullUrl("/api.php?r=invoice/voluntary").newBuilder()
            .addQueryParameter("step", "1")
            .addQueryParameter("params[1][agrmid]", agrmid)
            .build()
        var page = fetch(baseUrl.toString())
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)

        // Кабинет сначала показывает список договоров; учётную запись нужно выбрать
        // отдельным запросом. В приложении выбор скрыт от пользователя, поэтому
        // подставляем первый доступный vgid так же, как это делает страница.
        val doc = Jsoup.parse(page.html)
        val selectedVgid = doc.selectFirst("#params_1_vgid")?.attr("value")?.trim()
        if (selectedVgid.isNullOrBlank() || selectedVgid == "0") {
            val firstVgid = doc.select("#locationvg_id option")
                .firstOrNull { it.attr("value").trim().let { value -> value.isNotEmpty() && value != "0" } }
                ?.attr("value")?.trim()
                ?: throw IllegalStateException("Добровольная блокировка недоступна для этого аккаунта")
            page = fetch(
                baseUrl.newBuilder()
                    .addQueryParameter("params[1][vgid]", firstVgid)
                    .build()
                    .toString(),
            )
            if (looksLikeLogin(page)) throw SessionExpiredException()
            ensureNotPasswordChange(page)
        }
        return parseVoluntaryBlockForm(page.html)
            ?: throw IllegalStateException("Добровольная блокировка недоступна для этого аккаунта")
    }

    suspend fun submitVoluntaryBlock(
        form: VoluntaryBlockForm,
        startDate: String,
        endDate: String,
        duration: Int,
    ): VoluntaryBlockResult {
        val csrf = form.csrf ?: return VoluntaryBlockResult.Failure("Не удалось получить CSRF-токен")
        val agrmid = form.agrmid ?: return VoluntaryBlockResult.Failure("Не удалось определить договор")
        val vgid = form.vgid ?: return VoluntaryBlockResult.Failure("Не удалось определить учётную запись")
        val page = submit(
            "/api.php?r=invoice/voluntary",
            mapOf(
                "params[2][dtfrom]" to startDate,
                "params[2][duration]" to duration.toString(),
                "params[2][dtto]" to endDate,
                "yt0" to "Назначить блокировку",
                "YII_CSRF_TOKEN" to csrf,
                "step" to "2",
                "params[1][vgid]" to vgid,
                "params[1][agrmid]" to agrmid,
            ),
            referer = fullUrl("/api.php?r=invoice/voluntary").newBuilder()
                .addQueryParameter("step", "1")
                .addQueryParameter("params[1][agrmid]", agrmid)
                .build()
                .toString(),
            retryOnFailure = false,
        )
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val preview = parseVoluntaryBlockPreview(page.html)
            ?: return VoluntaryBlockResult.Failure(
                errorText(page.html) ?: "Не удалось подготовить блокировку",
            )
        return VoluntaryBlockResult.NeedConfirm(preview)
    }

    suspend fun confirmVoluntaryBlock(preview: VoluntaryBlockPreview): VoluntaryBlockResult {
        val startedEpoch = sessionEpoch.current()
        val csrf = preview.csrf ?: return VoluntaryBlockResult.Failure("Не удалось получить CSRF-токен")
        // Без исходного значения поля подтверждения кабинет может создать
        // блокировку по своим правилам. Это необратимо — лучше отказаться.
        val done = preview.done
            ?: return VoluntaryBlockResult.Failure("Не удалось получить параметры подтверждения")
        val from = preview.from?.takeIf { it.isNotBlank() }
            ?: return VoluntaryBlockResult.Failure("Не удалось получить дату начала блокировки")
        val to = preview.to?.takeIf { it.isNotBlank() }
            ?: return VoluntaryBlockResult.Failure("Не удалось получить дату окончания блокировки")
        val duration = preview.duration?.takeIf { it.isNotBlank() }
            ?: return VoluntaryBlockResult.Failure("Не удалось получить период блокировки")
        val vgid = preview.vgid?.takeIf { it.isNotBlank() }
            ?: return VoluntaryBlockResult.Failure("Не удалось определить учётную запись")
        val agrmid = preview.agrmid?.takeIf { it.isNotBlank() }
            ?: return VoluntaryBlockResult.Failure("Не удалось определить договор")
        val page = submit(
            "/api.php?r=invoice/voluntary",
            mapOf(
                "YII_CSRF_TOKEN" to csrf,
                "params[3][done]" to done,
                "step" to "3",
                "params[2][dtfrom]" to from,
                "params[2][duration]" to duration,
                "params[2][dtto]" to to,
                "params[1][vgid]" to vgid,
                "params[1][agrmid]" to agrmid,
                "yt0" to "Подтвердить",
            ),
            referer = "$BASE_URL/api.php?r=invoice/voluntary",
            retryOnFailure = false,
        )
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        // Сначала отказ: повторно показанная форма или явная ошибка важнее
        // случайной фразы об успехе в тексте той же страницы.
        if (parseVoluntaryBlockPreview(page.html) != null) {
            return VoluntaryBlockResult.Failure("Подтверждение не было принято кабинетом")
        }
        errorText(page.html)?.let { return VoluntaryBlockResult.Failure(it) }
        voluntaryBlockSuccessMessage(page.html)?.let {
            invalidateDashboardIfCurrent(startedEpoch)
            return VoluntaryBlockResult.Success(it)
        }
        // Заголовок «Запланированные блокировки» есть и на обычной форме шага 1,
        // поэтому он не доказывает успех. Без явного сообщения считаем результат
        // неизвестным: повторная отправка могла бы создать вторую блокировку.
        return VoluntaryBlockResult.Failure(
            "Кабинет не подтвердил блокировку. Проверьте список запланированных блокировок",
        )
    }

    fun clearSession() {
        // bump и очистка под одним замком с jar: иначе устаревший вход
        // мог стереть cookie уже новой сессии после параллельного logout.
        synchronized(sessionLock) {
            sessionEpoch.bump()
            clearSessionCookiesLocked()
        }
    }

    /**
     * Стирает cookie только если [expectedEpoch] ещё текущее поколение.
     * Устаревший вход не должен снимать cookie сессии, которая уже сменилась.
     */
    private fun clearSessionCookies(expectedEpoch: Int) {
        synchronized(sessionLock) {
            if (!sessionEpoch.isCurrent(expectedEpoch)) return
            clearSessionCookiesLocked()
        }
    }

    /** Безусловная очистка: вызывать только под [sessionLock] после bump. */
    private fun clearSessionCookiesLocked() {
        synchronized(cookieStore) { cookieStore.clear() }
        pendingChanges.clear()
        cachedDashboard = null
        agreementId = null
    }

    /** Инвалидирует кэш кабинета, только если запрос ещё принадлежит текущей сессии. */
    private fun invalidateDashboardIfCurrent(startedEpoch: Int) {
        synchronized(sessionLock) {
            if (sessionEpoch.isCurrent(startedEpoch)) cachedDashboard = null
        }
    }

    /** Сохраняет кэш кабинета, только если запрос ещё принадлежит текущей сессии. */
    private fun rememberDashboardIfCurrent(startedEpoch: Int, dashboard: Dashboard) {
        synchronized(sessionLock) {
            if (sessionEpoch.isCurrent(startedEpoch)) cachedDashboard = dashboard
        }
    }

    /** Сохраняет номер договора, только если запрос ещё принадлежит текущей сессии. */
    private fun rememberAgreementIdIfCurrent(startedEpoch: Int, value: String?) {
        synchronized(sessionLock) {
            if (sessionEpoch.isCurrent(startedEpoch)) agreementId = value
        }
    }

    /**
     * Готовит чистое хранилище cookie перед повторным открытием формы входа.
     * Поколение поднимаем вместе с очисткой: иначе ответ запроса, начатого
     * ещё со старой сессией, запишет cookie обратно уже после сброса.
     */
    private fun resetCookiesForFreshLogin(): Int {
        synchronized(sessionLock) {
            sessionEpoch.bump()
            clearSessionCookiesLocked()
            return sessionEpoch.current()
        }
    }

    private fun rememberPending(token: String, pending: PendingChange) {
        synchronized(sessionLock) { pendingChanges[token] = pending }
    }

    private fun pendingChange(token: String): PendingChange? =
        synchronized(sessionLock) { pendingChanges[token] }

    private fun clearPendingChanges() {
        synchronized(sessionLock) { pendingChanges.clear() }
    }

    /**
     * 401/403 со страницей смены пароля во время входа: разбираем форму из
     * тела ответа и не мапим отказ в «Неверный логин или пароль».
     */
    private suspend fun passwordChangeRequiredFromLogin(
        exception: PasswordChangeRequiredException,
        login: String,
        csrf: String,
        startedEpoch: Int,
    ): LoginResult {
        val html = exception.unauthorizedHtml
        val url = exception.unauthorizedUrl
        val pending = if (html != null && url != null && looksLikePasswordChange(Page(html, url))) {
            val token = csrfFrom(html) ?: csrf
            parsePasswordForm(html, login, token) ?: fallbackPasswordForm(login, token)
        } else {
            val form = runCatching { passwordChangeForm() }.getOrNull()
            form?.let {
                it to PendingChange(login, it.action, it.csrf, it.r, it.submitName, it.submitValue)
            }
        } ?: return LoginResult.Failure("Не удалось разобрать форму смены пароля")
        val pendingToken = UUID.randomUUID().toString()
        rememberPending(pendingToken, pending.second)
        if (!sessionEpoch.isCurrent(startedEpoch)) {
            clearSessionCookies(startedEpoch)
            return LoginResult.Failure("Сессия кабинета сброшена")
        }
        return LoginResult.PasswordChangeRequired(pendingToken, pending.first)
    }

    /** Для тестов: текущее поколение cookie-сессии. */
    internal fun sessionEpochForTest(): Int = sessionEpoch.current()

    internal fun cookieJarForTest(): CookieJar = cookieJar

    internal fun bindRequestEpochForTest(epoch: Int) {
        requestEpoch.set(epoch)
    }

    internal fun unbindRequestEpochForTest() {
        requestEpoch.remove()
    }

    internal fun cookieCountForTest(): Int = synchronized(sessionLock) {
        synchronized(cookieStore) {
            cookieStore.values.sumOf { it.size }
        }
    }

    internal fun clearSessionCookiesForTest(expectedEpoch: Int) {
        clearSessionCookies(expectedEpoch)
    }

    internal fun resetCookiesForFreshLoginForTest(): Int = resetCookiesForFreshLogin()

    internal fun httpErrorForTest(code: Int, html: String, url: String): Exception =
        httpError(code, html, url)

    internal suspend fun passwordChangeRequiredFromLoginForTest(
        exception: PasswordChangeRequiredException,
        login: String,
        csrf: String,
    ): LoginResult = passwordChangeRequiredFromLogin(
        exception,
        login,
        csrf,
        sessionEpoch.current(),
    )

    internal fun clearPendingOnSuccessForTest() {
        clearPendingChanges()
    }

    internal fun pendingCsrfForTest(token: String): String? = pendingChange(token)?.csrf

    internal fun rememberDashboardForTest(started: Int, dashboard: Dashboard) {
        rememberDashboardIfCurrent(started, dashboard)
    }

    internal fun cachedDashboardForTest(): Dashboard? = cachedDashboard

    internal fun rememberPendingForTest(token: String, pending: PendingChange) {
        rememberPending(token, pending)
    }

    internal fun pendingCountForTest(): Int = synchronized(sessionLock) { pendingChanges.size }

    internal suspend fun holdLoginMutexForTest(block: suspend () -> Unit) {
        loginMutex.withLock { block() }
    }

    internal fun loginMutexLockedForTest(): Boolean = loginMutex.isLocked

    /** Отмена входа чистит cookie только если эпоха ещё своя. */
    internal fun clearCookiesAfterCancelledLoginForTest(startedEpoch: Int) {
        clearSessionCookies(startedEpoch)
    }

    /** Тот же путь, что у GET и неидемпотентного POST: отмена и NonCancellable. */
    internal suspend fun executeCallForTest(
        client: OkHttpClient,
        request: Request,
        cancelOnAbort: Boolean,
    ): String {
        val started = sessionEpoch.current()
        val run: suspend () -> String = {
            executePage(client, request, started, cancelOnAbort) { response ->
                Page(response.body?.string().orEmpty(), request.url.toString())
            }.html
        }
        return if (cancelOnAbort) run() else withContext(NonCancellable) { run() }
    }

    private fun historyUrl(path: String, from: String?, to: String?): String {
        val builder = fullUrl(path).newBuilder()
        if (!from.isNullOrBlank() && !to.isNullOrBlank()) {
            builder.addQueryParameter("step", "1")
            builder.addQueryParameter("params[1][agrmid]", "0")
            builder.addQueryParameter("params[1][dtfrom]", from)
            builder.addQueryParameter("params[1][dtto]", to)
            builder.addQueryParameter("yt0", "Показать")
        }
        return builder.build().toString()
    }

    private suspend fun currentAgreementId(): String {
        agreementId?.let { return it }
        val started = sessionEpoch.current()
        val page = fetch("/api.php?r=account/index")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        // В кэш попадает только выбранный или единственный договор: первый
        // пункт списка при нескольких договорах уводил платёж и блокировку.
        val parsed = parseAccountMeta(page.html).agrmid
        rememberAgreementIdIfCurrent(started, parsed)
        return parsed ?: throw IllegalStateException("Не удалось определить номер договора")
    }

    private suspend fun loadDashboard(): Dashboard {
        val page = fetch("/api.php?r=account/index")
        if (looksLikeLogin(page)) throw SessionExpiredException()
        ensureNotPasswordChange(page)
        val dashboard = buildDashboard(page.html)
        // Проверяем, что это действительно личный кабинет, а не пустая/чужая
        // страница с кодом 200. Иначе ошибка кабинета выглядела бы как успешный
        // вход с нулевым балансом и кэшировалась до конца сессии.
        if (dashboard.balance.balance == null) {
            throw IllegalStateException("Кабинет вернул неожиданную страницу")
        }
        return dashboard
    }

    private suspend fun buildDashboard(indexHtml: String): Dashboard {
        val meta = parseAccountMeta(indexHtml)
        val started = sessionEpoch.current()
        rememberAgreementIdIfCurrent(started, meta.agrmid)
        val accounts = if (meta.url != null && meta.crf != null && meta.agrmid != null) {
            try {
                val grid = submit(
                    meta.url,
                    mapOf("agrmid" to meta.agrmid, "YII_CSRF_TOKEN" to meta.crf),
                    referer = "$BASE_URL/api.php?r=account/index",
                    ajax = true,
                )
                // AJAX-ответ может оказаться страницей входа или смены пароля:
                // это не «пустые учётные записи», а разорванная сессия.
                if (looksLikeLogin(grid)) throw SessionExpiredException()
                ensureNotPasswordChange(grid)
                parseVgroups(grid.html)
            } catch (exception: CancellationException) {
                // Отмена корутины — не сбой парсинга: пробрасываем дальше.
                throw exception
            }
            // Остальные ошибки (сеть, битый JSON) не подменяем пустым списком:
            // иначе неполный dashboard закэшируется до конца сессии и баланс
            // будет считаться «без услуг». Пусть экран покажет ошибку.
        } else {
            // Нет ссылки на услуги (url/crf/agrmid) — неполный dashboard,
            // а не «услуг нет»: баланс с пустым списком ломал тариф/блокировку.
            throw IllegalStateException(errorText(indexHtml) ?: "Не удалось загрузить список услуг кабинета")
        }
        return Dashboard(
            balance = parseBalance(indexHtml),
            accounts = accounts,
        )
    }

    private suspend fun fetch(path: String, referer: String? = null, ajax: Boolean = false): Page {
        val started = sessionEpoch.current()
        val request = Request.Builder()
            .url(fullUrl(path))
            .applyHeaders(referer, ajax)
            .get()
            .build()
        val page = executePage(http, request, started, cancelOnAbort = true) { response ->
            val html = response.body?.readTextLimited(MAX_RESPONSE_BYTES).orEmpty()
            if (!response.isSuccessful) {
                throw httpError(response.code, html, response.request.url.toString())
            }
            Page(html, response.request.url.toString())
        }
        if (!sessionEpoch.isCurrent(started)) {
            throw CancellationException("Сессия кабинета сброшена")
        }
        return page
    }

    private suspend fun submit(
        path: String,
        fields: Map<String, String>,
        referer: String? = null,
        ajax: Boolean = false,
        // true — кабинет отвечает переходом на внешний платёжный шлюз.
        gatewayRedirect: Boolean = false,
        // false — неидемпотентный POST: обрыв не должен отправить форму повторно.
        retryOnFailure: Boolean = true,
    ): Page {
        val submitOnce: suspend () -> Page = {
            val started = sessionEpoch.current()
            val body = FormBody.Builder().apply {
                fields.forEach { (name, value) -> add(name, value) }
            }.build()
            val request = Request.Builder()
                .url(fullUrl(path))
                .applyHeaders(referer, ajax)
                .post(body)
                .apply {
                    if (gatewayRedirect) tag(GatewayRedirect::class.java, GatewayRedirect)
                }
                .build()
            val client = if (retryOnFailure) http else httpNoRetry
            // Неидемпотентный POST нельзя бросать на полпути: иначе пароль на
            // сайте уже новый, а ответ и запись в профиль теряются вместе с отменой.
            val page = executePage(client, request, started, cancelOnAbort = retryOnFailure) { response ->
                val finalUrl = response.request.url
                // Переход на внешний шлюз: тело страницы оплаты нам не нужно
                // (его откроет WebView), а скачивание могли задержать на минуты.
                val gatewayPage = gatewayRedirect && response.isSuccessful &&
                    !finalUrl.host.equals(BASE_HOST, ignoreCase = true)
                val html = if (gatewayPage) {
                    ""
                } else {
                    response.body?.readTextLimited(MAX_RESPONSE_BYTES).orEmpty()
                }
                if (!response.isSuccessful) {
                    throw httpError(response.code, html, finalUrl.toString())
                }
                Page(html, finalUrl.toString())
            }
            // GET чужой эпохи отбрасываем. Неидемпотентный POST уже мог сменить
            // пароль на сайте: ответ отдаём, cookie чужой эпохи jar не пишет.
            if (!sessionEpoch.isCurrent(started) && retryOnFailure) {
                throw CancellationException("Сессия кабинета сброшена")
            }
            page
        }
        return if (retryOnFailure) submitOnce() else withContext(NonCancellable) { submitOnce() }
    }

    private suspend fun executePage(
        client: OkHttpClient,
        request: Request,
        startedEpoch: Int,
        cancelOnAbort: Boolean,
        parse: (okhttp3.Response) -> Page,
    ): Page {
        val block: suspend () -> Page = {
            withContext(Dispatchers.IO) {
                requestEpoch.set(startedEpoch)
                try {
                    val call = client.newCall(request)
                    val response = if (cancelOnAbort) {
                        awaitCall(call)
                    } else {
                        call.execute()
                    }
                    response.use(parse)
                } finally {
                    requestEpoch.remove()
                }
            }
        }
        return if (cancelOnAbort) block() else withContext(NonCancellable) { block() }
    }

    private suspend fun awaitCall(call: okhttp3.Call): okhttp3.Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            try {
                val response = call.execute()
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            } catch (exception: IOException) {
                if (call.isCanceled()) {
                    continuation.cancel(exception)
                } else if (continuation.isActive) {
                    continuation.resumeWithException(exception)
                }
            }
        }

    private fun httpError(code: Int, html: String, url: String): Exception = when (code) {
        // 401/403 не всегда означают истёкшую сессию: так же отвечают
        // устаревший CSRF, WAF и ошибка прав. Считаем сессию истёкшей только
        // если кабинет действительно вернул страницу входа/смены пароля.
        401, 403 -> {
            val page = Page(html, url)
            if (looksLikePasswordChange(page)) {
                // Страницу и адрес сохраняем: вход не должен превратить
                // требование смены пароля в «Неверный логин или пароль».
                PasswordChangeRequiredException(html, url)
            } else if (looksLikeLogin(page)) {
                SessionExpiredException()
            } else {
                IOException(
                    "Кабинет отклонил запрос (HTTP $code). Обновите данные и попробуйте снова.",
                )
            }
        }
        429 -> IOException(
            "Кабинет временно ограничил запросы (HTTP 429). Попробуйте позже.",
        )
        else -> IOException("Кабинет вернул ошибку HTTP $code")
    }

    private fun Request.Builder.applyHeaders(referer: String?, ajax: Boolean): Request.Builder {
        referer?.let { header("Referer", it) }
        if (ajax) header("X-Requested-With", "XMLHttpRequest")
        return this
    }

    /**
     * Читает тело с жёстким лимитом. Content-Length может отсутствовать
     * (chunked), поэтому ограничиваем сам поток, а не только заголовок.
     */
    private fun ResponseBody.readTextLimited(maxBytes: Long): String =
        readTextLimited(maxBytes, "Ответ кабинета слишком большой")

    private fun fullUrl(path: String): HttpUrl {
        if (path.startsWith("http://") || path.startsWith("https://")) return path.toHttpUrl()
        // Относительный action формы (например, «api.php?r=password») резолвим
        // от BASE_URL: простая склейка давала бы хост «cabinet.vidikon.tvapi.php».
        return BASE_URL.toHttpUrl().resolve(path) ?: (BASE_URL + "/" + path.trimStart('/')).toHttpUrl()
    }
}

private fun csrfFrom(html: String): String? =
    Jsoup.parse(html).getElementsByAttributeValue("name", "YII_CSRF_TOKEN")
        .firstOrNull()?.attr("value")?.trim()?.takeIf { it.isNotEmpty() }

/**
 * `\s` в Java по умолчанию не включает NBSP и другие пробелы Unicode,
 * поэтому перед разбором все разделители сводим к обычному пробелу.
 */
private val PARSER_SPACES = Regex("""[\s\p{Z}]+""")

/**
 * `\b` опирается на ASCII `\w`. На JDK 17 граница всё же находится у
 * кириллицы, на JDK 21 — уже нет, и «не проведён» перестаёт быть отказом.
 * Lookaround по буквам не зависит от этой разницы между JDK и Android.
 */
private const val WORD_START = """(?<![\p{L}\p{N}_])"""
private const val WORD_END = """(?![\p{L}\p{N}_])"""

private fun normalizeParserText(text: String): String =
    text.replace(PARSER_SPACES, " ")
        .trim()

private fun normalizeAlert(text: String): String =
    normalizeParserText(text.replace("×", ""))

internal fun errorText(html: String): String? {
    val doc = Jsoup.parse(html)
    // .page-message не берём: это общий баннер, в нём бывает и успех.
    return listOf(".alert-error", ".error", ".errorSummary")
        .firstNotNullOfOrNull { selector ->
            doc.select(selector)
                .firstOrNull { node -> selector != ".error" || visibleError(node) }
                ?.let { normalizeAlert(it.text()) }
                ?.takeIf { it.isNotEmpty() }
        }
}

/** Скрытый .error в шаблоне кабинета не должен перекрывать живую ошибку. */
internal fun visibleError(node: Element): Boolean {
    var current: Element? = node
    while (current != null) {
        if (current.hasAttr("hidden")) return false
        val style = current.attr("style").lowercase().replace(" ", "")
        if (style.contains("display:none") || style.contains("visibility:hidden")) return false
        if (current.hasClass("hidden") || current.hasClass("hide")) return false
        current = current.parent()
    }
    return true
}

/** Страница с кодом 200, но с текстом ошибки вместо данных. */
private fun failOnErrorPage(html: String) {
    errorText(html)?.let { throw IllegalStateException(it) }
}

/**
 * Успех обещанного платежа кабинет подтверждает разными способами: сообщением
 * «Обещанный платеж успешно проведен», зелёным alert или переходом в историю
 * обещанных платежей. Точное совпадение одной фразы ломается при смене
 * формулировки, поэтому проверяем все варианты, а ошибку — отдельно.
 */
internal fun promisedPaymentSucceeded(html: String, url: String): Boolean {
    // Ошибки проверяем первыми: страница истории обещанных платежей может
    // содержать alert с отказом, и переход по URL не должен выдавать его
    // за успешно проведённый платёж.
    if (promisedPaymentRejected(html)) return false
    if (url.contains("payment/promisedhistory", ignoreCase = true)) {
        // Переход в историю сам по себе не доказывает успех: форма на
        // странице или текст ошибки означают, что платёж не прошёл.
        val parsed = Jsoup.parse(html)
        if (parsed.selectFirst("#params_2_sum") != null) return false
        if (errorText(html) != null) return false
        return true
    }
    val doc = Jsoup.parse(html)
    val successMessage = Regex(
        """Обещанн[а-яё]*\s+плат[её]ж\s+успешно\s+провед[её]н""",
        RegexOption.IGNORE_CASE,
    )
    // Ищем только в блоках-сообщениях, а не по всему документу: та же фраза
    // может встретиться в справке или в старой записи истории.
    return doc.select(".alert-success, .alert, .page-message").any { alert ->
        val alertText = normalizeAlert(alert.text())
        if (alertText.isEmpty()) return@any false
        if (NOT_PERFORMED.containsMatchIn(alertText)) return@any false
        if (PERFORMED_NOT_DONE.containsMatchIn(alertText)) return@any false
        // Будущее/возможное проведение — не успех: «платёж будет проведён
        // после пополнения» нельзя показывать как проведённую операцию.
        if (PROMISED_NOT_CONFIRMED.containsMatchIn(alertText)) return@any false
        val explicitSuccess = alert.hasClass("alert-success") ||
            alertText.contains("успешно", ignoreCase = true)
        successMessage.containsMatchIn(alertText) ||
            (explicitSuccess &&
                alertText.contains("плат", ignoreCase = true) &&
                alertText.contains("провед", ignoreCase = true))
    }
}

private val NOT_PERFORMED = Regex(
    WORD_START + """не\s+(?:(?:был|была|было|были|будет|может\s+быть)\s+)?провед""",
    RegexOption.IGNORE_CASE,
)

/** «Платёж проведён не был»: отрицание стоит ПОСЛЕ глагола. */
private val PERFORMED_NOT_DONE = Regex(
    WORD_START + """провед\S*\s+не\s+(?:был|была|было|были)""" + WORD_END,
    RegexOption.IGNORE_CASE,
)

private val PROMISED_NOT_CONFIRMED = Regex(
    WORD_START + """(?:будет|будут|может|могут|должен|должна|должно|проводится|планируется)""" + WORD_END,
    RegexOption.IGNORE_CASE,
)

/** Явный отказ кабинета на странице обещанного платежа. */
internal fun promisedPaymentRejected(html: String): Boolean {
    val doc = Jsoup.parse(html)
    val alerts = doc.select(".alert-error, .alert, .error, .errorSummary, .page-message")
    if (alerts.any { it.hasClass("alert-error") || it.hasClass("error") || it.hasClass("errorSummary") }) {
        return true
    }
    return alerts.any { alert ->
        val text = normalizeAlert(alert.text())
        text.isNotEmpty() &&
            (NOT_PERFORMED.containsMatchIn(text) || PERFORMED_NOT_DONE.containsMatchIn(text))
    }
}

/**
 * Признак того, что кабинет не принял параметры обычной оплаты.
 * Успешный ответ — это переход к платёжному шлюзу; страница с той же формой
 * (`#params_2_sum`/`#params_2_agrmid`) или с явной ошибкой означает отказ.
 * Проверять только URL опасно: action формы тоже содержит «paymaster»,
 * поэтому ошибка валидации выглядела бы как успешный переход.
 */
internal fun paymentRejection(html: String): String? {
    val doc = Jsoup.parse(html)
    val error = listOf(".alert-error", ".errorSummary", ".error")
        .firstNotNullOfOrNull { selector ->
            normalizeAlert(doc.selectFirst(selector)?.text().orEmpty()).takeIf { it.isNotEmpty() }
        }
    if (error != null) return error
    val formAgain = doc.selectFirst("#params_2_sum") != null ||
        doc.selectFirst("#params_2_agrmid") != null
    return if (formAgain) "Кабинет не принял параметры оплаты" else null
}

/** Когда форма недоступна, кабинет показывает причину в блоке .alert. */
internal fun promisedErrorMessage(html: String): String {
    val doc = Jsoup.parse(html)
    return errorText(html)
        ?: doc.select(".alert")
            .map { normalizeAlert(it.text()) }
            .firstOrNull { it.isNotEmpty() }
        ?: "Не удалось загрузить форму обещанного платежа"
}

internal fun parsePaymentForm(html: String): PaymentFormInfo? {
    val doc = Jsoup.parse(html)
    val agrmid = doc.selectFirst("#params_2_agrmid")?.attr("value")?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    return PaymentFormInfo(
        agreement = doc.selectFirst("#locationsList option[selected]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: agrmid,
        agrmid = agrmid,
        csrf = csrfFrom(html),
        sum = doc.selectFirst("#params_2_sum")?.attr("value")?.trim()?.takeIf { it.isNotEmpty() },
        minAmount = Regex("""minAmount\s*=\s*(\d+(?:[.,]\d+)?)""")
            .find(html)?.groupValues?.get(1)?.replace(',', '.')?.toBigDecimalOrNull(),
    )
}

internal fun parsePromisedInfo(html: String): PromisedPaymentInfo? {
    val doc = Jsoup.parse(html)
    val form = doc.selectFirst("form[action*='payment/promised']") ?: return null
    val agrmid = form.selectFirst("#params_1_agrmid")?.attr("value")?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    return PromisedPaymentInfo(
        agreement = doc.selectFirst("#locationsList option[selected]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: agrmid,
        agrmid = agrmid,
        csrf = csrfFrom(html),
        validUntil = fieldValue(doc, "Срок действия платежа"),
        minAmount = fieldValue(doc, "Минимальная сумма платежа"),
        maxAmount = fieldValue(doc, "Максимальная сумма платежа"),
        recommendedAmount = fieldValue(doc, "Рекомендуемый"),
        fee = Regex("""fee\s*=\s*(\d+(?:[.,]\d+)?)""")
            .find(html)?.groupValues?.get(1)?.replace(',', '.')?.toBigDecimalOrNull(),
    )
}

private fun hiddenValue(doc: org.jsoup.nodes.Document, name: String): String? =
    doc.selectFirst("input[type=hidden][name='$name']")?.attr("value")?.trim()?.takeIf { it.isNotEmpty() }

internal fun parseVoluntaryBlockForm(html: String): VoluntaryBlockForm? {
    val doc = Jsoup.parse(html)
    val agrmid = hiddenValue(doc, "params[1][agrmid]")
        ?: doc.selectFirst("#locationsList option[selected]")?.attr("value")?.trim()
            ?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val vgid = hiddenValue(doc, "params[1][vgid]")
        ?: doc.selectFirst("#locationvg_id option[selected]")?.attr("value")?.trim()
            ?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    if (doc.selectFirst("#setDateTo") == null && doc.selectFirst("#params_2_dtfrom") == null) return null

    val text = normalizeParserText(doc.text())
    val agreement = doc.selectFirst("#locationsList option[selected]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
    val account = doc.selectFirst("#locationvg_id option[selected]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
    val scheduled = mutableListOf<ScheduledBlock>()
    val heading = doc.selectFirst("h4:contains(Запланированные блокировки)")
    val table = heading?.nextElementSibling()?.selectFirst("table.panel-grid")
        ?: doc.selectFirst("h4:contains(Запланированные блокировки) ~ div table.panel-grid")
    table?.select("tbody tr")?.forEach { row ->
        val cells = row.children().filter { it.tagName() == "td" }
        if (cells.isEmpty() || cells.any { it.hasAttr("colspan") }) return@forEach
        val values = cells.map { it.text().trim() }
        if (values.all { it.isEmpty() }) return@forEach
        scheduled.add(
            ScheduledBlock(
                account = values.getOrNull(0),
                from = values.getOrNull(1),
                to = values.getOrNull(2),
                state = values.getOrNull(3),
            ),
        )
    }

    return VoluntaryBlockForm(
        agreement = agreement,
        agrmid = agrmid,
        account = account,
        vgid = vgid,
        available = Regex("""Доступно\s+блокировок:\s*(\d+)""").find(text)?.groupValues?.get(1),
        period = Regex("""От\s*\d+\s*до\s*\d+\s*дней""").find(text)?.value,
        note = Regex("""Услугу можно подключить при отсутствии финансовой блокировки""").find(text)?.value,
        csrf = csrfFrom(html),
        startDate = doc.selectFirst("#params_2_dtfrom")?.attr("value")?.trim()?.takeIf { it.isNotEmpty() },
        scheduled = scheduled,
    )
}

/**
 * Кабинет подтверждает блокировку разными фразами («Блокировка создана»,
 * «Блокировка с 25.11.2026 по 02.12.2026 назначена», «Успешно создана блокировка»).
 * Возвращаем найденный текст, а не флаг, чтобы показать пользователю сообщение кабинета.
 */
internal fun voluntaryBlockSuccessMessage(html: String): String? {
    val text = normalizeParserText(Jsoup.parse(html).text())
    val patterns = listOf(
        Regex(
            """Блокировка(?:\s+\S+){0,4}\s+(?:успешно\s+)?(?:создана|назначена|запланирована)""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """(?:успешно\s+)?(?:создана|назначена|запланирована)\s+блокировка""",
            RegexOption.IGNORE_CASE,
        ),
    )
    for (pattern in patterns) {
        val match = pattern.find(text) ?: continue
        // Проверяем только предложение с найденной фразой: соседняя фраза
        // «блокировку можно назначить...» не должна отменять реальный успех,
        // а «будет создана» в самом предложении — не должна выдаваться за него.
        val context = sentenceAround(text, match.range.first, match.range.last)
        // «Блокировка не создана», «не удалось назначить блокировку» — не успех.
        if (VOLUNTARY_BLOCK_NEGATION.containsMatchIn(context)) continue
        // «Блокировка будет создана», «может быть назначена», «планируется
        // создать» — это описание/инструкция, а не подтверждение операции.
        if (VOLUNTARY_BLOCK_FUTURE.containsMatchIn(context)) continue
        return match.value
    }
    return null
}

/** Предложение вокруг совпадения: по точке/восклицанию/точке с запятой. */
private fun sentenceAround(text: String, matchStart: Int, matchEnd: Int): String {
    var from = matchStart
    while (from > 0 && text[from - 1] !in ".!?;\n") from--
    var to = matchEnd + 1
    while (to < text.length && text[to] !in ".!?;\n") to++
    return text.substring(from, to)
}

private val VOLUNTARY_BLOCK_NEGATION = Regex(
    WORD_START + """не\s+(?:(?:была|было|будет|может\s+быть)\s+)?(?:создана|назначена|запланирована)|""" +
        WORD_START + """не\s+удалось\s+(?:создать|назначить|запланировать)""",
    RegexOption.IGNORE_CASE,
)

private val VOLUNTARY_BLOCK_FUTURE = Regex(
    WORD_START + """(?:будет|будут|может|могут|должна|должен|должно|возможно)""" + WORD_END + "|" +
        WORD_START + """планируется""" + WORD_END,
    RegexOption.IGNORE_CASE,
)

internal fun parseVoluntaryBlockPreview(html: String): VoluntaryBlockPreview? {
    val doc = Jsoup.parse(html)
    val csrf = hiddenValue(doc, "YII_CSRF_TOKEN") ?: return null
    val step = hiddenValue(doc, "step")
    if (step != "3" && !doc.text().contains("Подтвердить активацию блокировки")) return null
    val values = doc.select(".panel-form-item-value strong").map { it.text().trim() }
    return VoluntaryBlockPreview(
        agreement = values.getOrNull(0),
        account = values.getOrNull(1),
        // Для подтверждения нужны скрытые поля формы, а не только подписи:
        // кабинет может показывать дату в другом формате, чем принимает в POST.
        from = hiddenValue(doc, "params[2][dtfrom]") ?: values.getOrNull(2),
        to = hiddenValue(doc, "params[2][dtto]") ?: values.getOrNull(3),
        csrf = csrf,
        agrmid = hiddenValue(doc, "params[1][agrmid]"),
        vgid = hiddenValue(doc, "params[1][vgid]"),
        duration = hiddenValue(doc, "params[2][duration]"),
        done = hiddenValue(doc, "params[3][done]"),
    )
}

private fun fieldValue(root: Element, label: String): String? =
    root.select(".panel-form-table")
        .firstOrNull { row ->
            row.selectFirst(".panel-form-item-label")?.text().orEmpty().contains(label)
        }
        ?.selectFirst(".panel-form-item-value strong")
        ?.text()
        ?.let(::normalizeParserText)
        ?.takeIf { it.isNotEmpty() }

private fun messageFrom(html: String): String? {
    val doc = Jsoup.parse(html)
    val node = doc.selectFirst(".page-message") ?: doc.selectFirst(".errorSummary")
    return node?.text()?.trim()?.takeIf { it.isNotEmpty() }
}

private fun hasCaptcha(html: String): Boolean {
    val doc = Jsoup.parse(html)
    return doc.selectFirst(".h-captcha") != null ||
        doc.getElementsByAttribute("data-sitekey").isNotEmpty() ||
        doc.getAllElements().any { it.className().contains("hcaptcha", ignoreCase = true) }
}

private fun looksLikeLogin(page: Page): Boolean {
    if (page.url.contains("site/login")) return true
    return Jsoup.parse(page.html).getElementsByAttributeValue("name", "LoginForm[login]").isNotEmpty()
}

private fun looksLikePasswordChange(page: Page): Boolean {
    if (page.url.contains("password/index") ||
        page.url.contains("password/change") ||
        page.url.contains("password/settings")
    ) {
        return true
    }
    // Текст «смените пароль» встречается в меню/справке обычных страниц.
    // Требование смены подтверждает только сама форма с полем нового пароля.
    val doc = Jsoup.parse(page.html)
    return doc.getElementsByAttributeValue("name", "newpass").isNotEmpty()
}

private fun ensureNotPasswordChange(page: Page) {
    if (looksLikePasswordChange(page)) throw PasswordChangeRequiredException()
}

private fun parseBalance(html: String): BalanceResponse {
    val doc = Jsoup.parse(html)
    val node = doc.selectFirst(".balance-home")
        ?: doc.selectFirst(".content-balance .balance span")
        ?: return BalanceResponse()
    val raw = node.text().replace('\u00a0', ' ').trim()
    val match = Regex("^(-?[\\d\\s.,]+)\\s*(\\S.*)?$").find(raw)
    return if (match != null) {
        BalanceResponse(
            balance = match.groupValues[1].trim(),
            currency = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() },
        )
    } else {
        BalanceResponse(balance = raw)
    }
}

internal data class AccountMeta(val agrmid: String?, val url: String?, val crf: String?)

/**
 * Единственное место разбора номера договора из разметки: только цифры и
 * никогда «0». Иначе `id="show-vgroups"` или `id="...-0"` превращались бы в
 * договор «vgroups»/«0» и уходили в POST обещанного платежа и блокировки.
 */
internal fun validAgreementId(raw: String?): String? =
    raw?.trim()?.takeIf { value -> value.isNotEmpty() && value != "0" && value.all { it.isDigit() } }

internal fun parseAccountMeta(html: String): AccountMeta {
    val doc = Jsoup.parse(html)
    val nodes = doc.select("a.show-vgroups")
    if (nodes.isEmpty()) return AccountMeta(null, null, null)
    val selected = validAgreementId(
        doc.selectFirst("#locationsList option[selected]")?.attr("value"),
    )
    val ids = nodes.mapNotNull { node ->
        validAgreementId(node.attr("id").substringAfterLast('-').takeIf { node.attr("id").contains('-') })
    }.distinct()
    val agrmid = selected ?: ids.singleOrNull()
    val node = nodes.firstOrNull { candidate ->
        val id = validAgreementId(
            candidate.attr("id").substringAfterLast('-').takeIf { candidate.attr("id").contains('-') },
        )
        agrmid != null && id == agrmid
    } ?: nodes.first()
    return AccountMeta(
        agrmid = agrmid,
        url = node?.attr("url")?.takeIf { it.isNotBlank() },
        crf = node?.attr("crf")?.takeIf { it.isNotBlank() },
    )
}

/**
 * Успех смены тарифа только по положительному маркеру.
 * Возврат к списку учёток step=1 и явное «тариф не изменён» успехом не считаются.
 */
internal fun tariffChangeSucceeded(html: String, url: String): Boolean {
    if (html.contains("changeTarBtn")) return false
    // Страница подтверждения step=3 — ещё не успех: не создаём клиент ради разбора.
    if (tariffChangeConfirmPage(html)) return false
    if (errorText(html) != null) return false
    if (tariffChangeFailureText(html) != null && !tariffChangeSuccessText(html)) return false
    if (looksLikeLogin(Page(html, url))) return false
    // Успех только по положительному маркеру, без эвристики «вернулись к списку».
    return tariffChangeSuccessText(html)
}

/** step=3: форма подтверждения с vgid и tarid, без маркера успеха. */
private fun tariffChangeConfirmPage(html: String): Boolean {
    val doc = Jsoup.parse(html)
    val vgid = doc.selectFirst("#params_2_vgid")?.attr("value")?.trim().orEmpty()
    val tarid = doc.selectFirst("#params_3_tarid")?.attr("value")?.trim().orEmpty()
    return vgid.isNotEmpty() && tarid.isNotEmpty()
}

/** Продолжение без смены пароля публикуем только в той же эпохе сессии. */
internal fun continuePasswordEpochCurrent(started: Int, current: Int): Boolean = started == current

/** tarid из абсолютного или относительного href смены тарифа. */
internal fun tariffIdFromHref(href: String): String? {
    val resolved = href.toHttpUrlOrNull() ?: BASE_URL.toHttpUrl().resolve(href)
    resolved?.queryParameter("params[3][tarid]")
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }
    return Regex("tarid%5D=(\\d+)").find(href)?.groupValues?.get(1)
        ?: Regex("""tarid]=(\d+)""").find(href)?.groupValues?.get(1)
}

internal fun tariffChangeFailureText(html: String): String? {
    errorText(html)?.let { return it }
    val text = Jsoup.parse(html).selectFirst(".page-message")?.text()
        ?.let(::normalizeAlert)
        ?.takeIf { it.isNotEmpty() }
        ?: return null
    val lower = text.lowercase()
    return if (
        lower.contains("не удалось") ||
        lower.contains("ошиб") ||
        lower.contains("невозмож") ||
        lower.contains("нельзя") ||
        tariffChangeNegated(lower)
    ) {
        text
    } else {
        null
    }
}

/** «Тариф не изменён» содержит «изменен», но это отказ, а не успех. */
private fun tariffChangeNegated(lower: String): Boolean =
    lower.contains("не изменен") ||
        lower.contains("не изменён") ||
        lower.contains("не сменен") ||
        lower.contains("не сменён") ||
        lower.contains("не запланирован")

private fun tariffChangeSuccessText(html: String): Boolean {
    val nodes = Jsoup.parse(html).select(".alert-success, .alert, .page-message")
    return nodes.any { node ->
        val text = normalizeAlert(node.text()).lowercase()
        if (text.isEmpty()) return@any false
        if (text.contains("не удалось") || text.contains("ошиб")) return@any false
        if (tariffChangeNegated(text)) return@any false
        val aboutTariff = text.contains("тариф")
        val done = text.contains("запланирован") ||
            text.contains("изменен") ||
            text.contains("изменён") ||
            text.contains("сменен") ||
            text.contains("сменён") ||
            text.contains("успешн")
        aboutTariff && done
    }
}

private fun JsonObject.str(name: String): String? {
    val value = get(name) ?: return null
    if (value.isJsonNull || !value.isJsonPrimitive) return null
    return value.asString.trim().takeIf { it.isNotEmpty() }
}

internal fun parseVgroups(payload: String): List<ServiceAccount> {
    // Битый/неполный JSON AJAX-ответа услуг — ошибка кабинета, а не пустой
    // список «услуг нет». В сообщение не попадает тело ответа с данными.
    val brokenVgroups = IllegalStateException("Не удалось загрузить список услуг кабинета")
    val root = runCatching { JsonParser.parseString(payload).asJsonObject }
        .getOrElse { throw brokenVgroups }
    val body = root.get("body") as? JsonArray ?: throw brokenVgroups
    return body.mapNotNull { element ->
        if (!element.isJsonObject) return@mapNotNull null
        val row = element.asJsonObject
        val login = when (val value = row.get("login")) {
            is JsonPrimitive -> value.asString
            is JsonObject -> value.str("login")
            else -> null
        }
        val status = when (val value = row.get("state")) {
            is JsonPrimitive -> value.asString
            is JsonObject -> value.str("state")
            else -> null
        }
        ServiceAccount(
            login = login,
            tariff = row.str("tarifdescr")?.let { Jsoup.parse(it).text().trim().takeIf { text -> text.isNotEmpty() } },
            rent = row.str("rent"),
            status = status,
            address = row.str("address"),
        )
    }
}

private val PAYMENT_COLUMNS = mapOf(
    "Дата" to "date",
    "Запрошен" to "date",
    "Номер платежа" to "payment_id",
    "Договор" to "contract",
    "Состояние" to "status",
    "Статус" to "status",
    "Способ платежа" to "method",
    "Сумма" to "amount",
    "Срок действия платежа" to "validUntil",
    "Комиссия" to "fee",
    "Кто оформил" to "operator",
)

internal fun parsePayments(html: String): List<Payment> {
    // Страница 200 без таблицы истории — сбой выдачи кабинета, а не
    // «платежей за период нет»: пустой список скрывал бы причину ошибки.
    val table = Jsoup.parse(html).selectFirst("table.panel-grid.panel-grid-statistics")
        ?: throw IllegalStateException(errorText(html) ?: "Не удалось загрузить историю платежей")
    val headers = table.select("thead th").map { it.text().trim() }
    val result = mutableListOf<Payment>()
    for (tr in table.select("tbody tr")) {
        val cells = tr.children().filter { it.tagName() == "td" }
        if (cells.isEmpty() || cells.any { it.hasAttr("colspan") }) continue
        val values = cells.map { it.text().trim() }
        if (values.all { it.isEmpty() }) continue
        val normalized = headers.mapIndexed { index, header -> header to values.getOrElse(index) { "" } }
            .mapNotNull { (header, value) -> PAYMENT_COLUMNS[header]?.to(value) }
            .toMap()
        if (normalized.isEmpty()) continue
        result.add(
            Payment(
                date = normalized["date"],
                amount = normalized["amount"],
                status = normalized["status"],
                method = normalized["method"],
                paymentId = normalized["payment_id"],
                contract = normalized["contract"],
                validUntil = normalized["validUntil"],
                fee = normalized["fee"],
                operator = normalized["operator"],
            ),
        )
    }
    return result
}

private fun parseProfile(html: String): ProfileInfo {
    val values = mutableMapOf<String, String>()
    for (row in Jsoup.parse(html).select(".panel-form-table")) {
        val label = row.selectFirst(".panel-form-item-label")?.text()?.trim()?.trimEnd(':') ?: continue
        val node = row.selectFirst(".panel-form-item-value") ?: continue
        val raw = node.selectFirst("a")?.text() ?: node.selectFirst("strong")?.text() ?: node.text()
        val value = raw.trim().takeIf { it.isNotEmpty() && it != "Добавить" } ?: continue
        values[label] = value
    }
    val (city, detail) = splitAddress(values["Адрес регистрации"])
    return ProfileInfo(
        fio = values["ФИО"],
        phone = values["Мобильный телефон"] ?: values["Контактный телефон"],
        address = city,
        addressDetail = detail,
    )
}

/** Разделяем адрес после города: «…, г <город>» и всё остальное отдельной строкой. */
private fun splitAddress(address: String?): Pair<String?, String?> {
    if (address.isNullOrBlank()) return null to null
    val match = Regex("^(.*?,\\s*г\\.?\\s+[^,]+?)\\s*,\\s*(.+)$").find(address)
    return if (match != null) {
        match.groupValues[1].trim() to match.groupValues[2].trim()
    } else {
        address to null
    }
}

internal fun parsePasswordForm(
    html: String,
    login: String,
    fallbackCsrf: String?,
): Pair<PasswordChangeForm, PendingChange>? {
    val doc = Jsoup.parse(html)
    // Кабинет может отдавать форму как password/settings, так и password/change.
    // Надёжнее искать по полям смены пароля, а не по одному URL.
    val form = doc.getElementsByTag("form")
        .firstOrNull { candidate ->
            candidate.attr("action").contains("password/") ||
                candidate.getElementsByAttributeValue("name", "newpass").isNotEmpty()
        }
        ?: return null

    fun fieldValue(name: String): String? =
        form.getElementsByAttributeValue("name", name).firstOrNull()?.attr("value")?.takeIf { it.isNotBlank() }

    val action = form.attr("action").trim().takeIf { it.isNotBlank() }
        ?: "/api.php?r=password/settings"
    // Без CSRF отправка заведомо не пройдёт: не подставляем пустой токен.
    val csrf = fieldValue("YII_CSRF_TOKEN")
        ?: fallbackCsrf?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    val r = fieldValue("r")
        ?: Regex("""[?&]r=([^&]+)""").find(action)?.groupValues?.get(1)
        ?: "password/settings"
    // Имя кнопки отправки берём из самой формы: Yii не всегда называет её yt0,
    // а без правильного поля кабинет молча не примет смену пароля.
    val submitInput = form.getElementsByTag("input").firstOrNull { input ->
        input.attr("type").equals("submit", ignoreCase = true) &&
            input.attr("name").isNotBlank()
    }
    val submitName = submitInput?.attr("name")?.trim()?.takeIf { it.isNotEmpty() } ?: "yt0"
    val submitValue = submitInput?.attr("value")?.trim()?.takeIf { it.isNotEmpty() }
        ?: fieldValue("yt0")
        ?: "Сменить"
    val fields = form.getElementsByTag("input")
        .map { it.attr("name") }
        .filter { it.isNotBlank() }
        .distinct()
    val requirements = doc.selectFirst(".page-message")?.text()?.trim()?.takeIf { it.isNotEmpty() }

    val uiForm = PasswordChangeForm(
        action = action,
        csrf = csrf,
        fields = fields,
        requirements = requirements,
        r = r,
        submitName = submitName,
        submitValue = submitValue,
    )
    val pending = PendingChange(login, action, csrf, r, submitName, submitValue)
    return uiForm to pending
}

private fun fallbackPasswordForm(
    login: String,
    csrf: String?,
): Pair<PasswordChangeForm, PendingChange>? {
    // Fallback допустим только с реальным CSRF: пустой токен гарантирует отказ.
    val token = csrf?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val action = "/api.php?r=password/settings"
    return PasswordChangeForm(
        action = action,
        csrf = token,
        fields = listOf("pass", "newpass", "newpassconfirm"),
    ) to PendingChange(login, action, token, "password/settings", "yt0", "Сменить")
}

/**
 * Токен смены пароля теряется, когда проверка нового пароля выполняется
 * через attemptLogin → login(): тот очищает сессию вместе с pendingChanges.
 * Восстанавливать токен нужно только когда пароль НЕ подтверждён и НЕ сменён
 * (`passwordChanged = false`): при passwordChanged = true прежняя сессия и
 * форма уже бесполезны, а при успехе токен очищается самим login().
 */
internal fun shouldRestorePendingChange(result: LoginResult): Boolean =
    result is LoginResult.Failure && !result.passwordChanged

/**
 * После неудачного подтверждения пароля нельзя возвращать CSRF прошлой
 * сессии: login() уже сменил cookie. Без свежей формы токен не восстанавливаем.
 */
internal fun pendingChangeFromRefreshedForm(
    previous: PendingChange,
    refreshed: PasswordChangeForm?,
): PendingChange? {
    val form = refreshed ?: return null
    val csrf = form.csrf.trim()
    if (csrf.isEmpty()) return null
    return previous.copy(
        action = form.action,
        csrf = csrf,
        r = form.r,
        submitName = form.submitName,
        submitValue = form.submitValue,
    )
}
