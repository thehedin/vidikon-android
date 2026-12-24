package ru.vidikon.lk.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class CabinetSessionGuardsTest {

    @Test
    fun staleEpochDoesNotRestoreCookiesCacheOrPending() {
        val client = CabinetClient()
        val url = "https://cabinet.vidikon.tv/".toHttpUrl()
        val cookie = Cookie.Builder()
            .name("sid")
            .value("old-session")
            .domain("cabinet.vidikon.tv")
            .path("/")
            .build()
        val started = client.sessionEpochForTest()
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(url, listOf(cookie))
        client.unbindRequestEpochForTest()
        assertEquals(1, client.cookieCountForTest())

        client.rememberPendingForTest(
            "token",
            PendingChange("login", "/password", "csrf", "r", "yt0", "save"),
        )
        client.rememberDashboardForTest(
            started,
            Dashboard(BalanceResponse("10", "руб."), emptyList()),
        )
        assertEquals(1, client.pendingCountForTest())

        client.clearSession()
        assertEquals(0, client.cookieCountForTest())
        assertEquals(0, client.pendingCountForTest())
        assertNull(client.cachedDashboardForTest())

        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(url, listOf(cookie))
        assertTrue(client.cookieJarForTest().loadForRequest(url).isEmpty())
        client.unbindRequestEpochForTest()
        client.rememberDashboardForTest(
            started,
            Dashboard(BalanceResponse("99", "руб."), emptyList()),
        )
        assertEquals(0, client.cookieCountForTest())
        assertNull(client.cachedDashboardForTest())

        val fresh = client.sessionEpochForTest()
        client.bindRequestEpochForTest(fresh)
        client.cookieJarForTest().saveFromResponse(
            url,
            listOf(
                Cookie.Builder()
                    .name("sid")
                    .value("new-session")
                    .domain("cabinet.vidikon.tv")
                    .path("/")
                    .build(),
            ),
        )
        client.unbindRequestEpochForTest()
        assertEquals(1, client.cookieCountForTest())
    }

    @Test
    fun staleCookieClearDoesNotWipeANewerSession() {
        val client = CabinetClient()
        val url = "https://cabinet.vidikon.tv/".toHttpUrl()
        val started = client.sessionEpochForTest()
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(
            url,
            listOf(
                Cookie.Builder()
                    .name("sid")
                    .value("old-session")
                    .domain("cabinet.vidikon.tv")
                    .path("/")
                    .build(),
            ),
        )
        client.unbindRequestEpochForTest()
        client.rememberPendingForTest(
            "token",
            PendingChange("login", "/password", "csrf", "r", "yt0", "save"),
        )

        client.clearSession()
        val fresh = client.sessionEpochForTest()
        client.bindRequestEpochForTest(fresh)
        client.cookieJarForTest().saveFromResponse(
            url,
            listOf(
                Cookie.Builder()
                    .name("sid")
                    .value("new-session")
                    .domain("cabinet.vidikon.tv")
                    .path("/")
                    .build(),
            ),
        )
        client.unbindRequestEpochForTest()
        client.rememberPendingForTest(
            "fresh-token",
            PendingChange("login", "/password", "csrf-new", "r", "yt0", "save"),
        )
        assertEquals(1, client.cookieCountForTest())
        assertEquals(1, client.pendingCountForTest())

        // Устаревший вход видит чужое поколение и не должен стереть новую сессию.
        client.clearSessionCookiesForTest(started)
        assertEquals(1, client.cookieCountForTest())
        assertEquals("new-session", client.cookieJarForTest().loadForRequest(url).single().value)
        assertEquals(1, client.pendingCountForTest())

        client.clearSessionCookiesForTest(fresh)
        assertEquals(0, client.cookieCountForTest())
        assertEquals(0, client.pendingCountForTest())
    }

    @Test
    fun continueWithCurrentPasswordWaitsForLoginMutex() = runBlocking {
        val client = CabinetClient()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch {
            client.holdLoginMutexForTest {
                held.complete(Unit)
                release.await()
            }
        }
        held.await()
        assertTrue(client.loginMutexLockedForTest())

        val continued = async { client.continueWithCurrentPassword() }
        delay(150)
        // Пока mutex держит другой вход, продолжение без смены пароля не стартует.
        assertFalse(continued.isCompleted)

        continued.cancel()
        release.complete(Unit)
        holder.join()
        continued.join()
        assertFalse(client.loginMutexLockedForTest())
    }

    @Test
    fun continueWithCurrentPasswordRequiresSameEpoch() {
        assertTrue(continuePasswordEpochCurrent(started = 3, current = 3))
        assertFalse(continuePasswordEpochCurrent(started = 3, current = 4))
    }

    @Test
    fun cancelledLoginClearsCookiesOfItsOwnEpoch() {
        val client = CabinetClient()
        val url = "https://cabinet.vidikon.tv/".toHttpUrl()
        val started = client.sessionEpochForTest()
        client.bindRequestEpochForTest(started)
        client.cookieJarForTest().saveFromResponse(
            url,
            listOf(
                Cookie.Builder()
                    .name("sid")
                    .value("login-epoch")
                    .domain("cabinet.vidikon.tv")
                    .path("/")
                    .build(),
            ),
        )
        client.unbindRequestEpochForTest()
        assertEquals(1, client.cookieCountForTest())

        client.clearCookiesAfterCancelledLoginForTest(started)
        assertEquals(0, client.cookieCountForTest())

        val fresh = client.resetCookiesForFreshLoginForTest()
        client.bindRequestEpochForTest(fresh)
        client.cookieJarForTest().saveFromResponse(
            url,
            listOf(
                Cookie.Builder()
                    .name("sid")
                    .value("newer-session")
                    .domain("cabinet.vidikon.tv")
                    .path("/")
                    .build(),
            ),
        )
        client.unbindRequestEpochForTest()
        client.clearCookiesAfterCancelledLoginForTest(started)
        assertEquals(1, client.cookieCountForTest())
        assertEquals("newer-session", client.cookieJarForTest().loadForRequest(url).single().value)
    }

    @Test
    fun changePasswordWaitsForLoginMutex() = runBlocking {
        val client = CabinetClient()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch {
            client.holdLoginMutexForTest {
                held.complete(Unit)
                release.await()
            }
        }
        held.await()
        assertTrue(client.loginMutexLockedForTest())

        val password = async {
            client.changePassword("missing", "old-password", "new-password", "new-password")
        }
        delay(150)
        assertFalse(password.isCompleted)

        release.complete(Unit)
        val result = withTimeout(2_000) { password.await() }
        holder.join()
        assertTrue(result is LoginResult.Failure)
        assertEquals("Нет активной сессии смены пароля", (result as LoginResult.Failure).message)
        assertFalse(client.loginMutexLockedForTest())
    }

    @Test
    fun changePasswordInSessionWaitsForLoginMutex() = runBlocking {
        val client = CabinetClient()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch {
            client.holdLoginMutexForTest {
                held.complete(Unit)
                release.await()
            }
        }
        held.await()

        val password = async {
            client.changePasswordInSession(
                form = PasswordChangeForm(action = "/password", csrf = "csrf"),
                currentPassword = "old",
                newPassword = "short",
                confirmPassword = "short",
                loginName = "demo",
            )
        }
        delay(150)
        assertFalse(password.isCompleted)

        release.complete(Unit)
        val result = withTimeout(2_000) { password.await() }
        holder.join()
        assertTrue(result is PasswordChangeResult.Failure)
        assertEquals(
            "Пароль не должен быть меньше 6 символов",
            (result as PasswordChangeResult.Failure).message,
        )
    }

    @Test
    fun cancellingNonIdempotentPostStillReturnsBody() = runBlocking {
        val body = serveOnce(delayMs = 250, responseBody = "password-accepted")
        val http = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("http://127.0.0.1:${body.port}/password")
            .post(FormBody.Builder().add("newpass", "secret1").build())
            .build()
        val client = CabinetClient()
        var result: String? = null
        val job = launch {
            result = client.executeCallForTest(http, request, cancelOnAbort = false)
        }
        delay(40)
        job.cancel()
        job.join()
        body.thread.join(2_000)
        assertEquals("password-accepted", result)
    }

    @Test
    fun cancellingGetDropsTheCall() = runBlocking {
        val server = serveOnce(delayMs = 800, responseBody = "too-late")
        val http = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("http://127.0.0.1:${server.port}/dashboard")
            .get()
            .build()
        val client = CabinetClient()
        var result: String? = null
        var failed = false
        val job = launch {
            try {
                result = client.executeCallForTest(http, request, cancelOnAbort = true)
            } catch (_: Exception) {
                failed = true
            }
        }
        delay(40)
        job.cancel()
        job.join()
        server.thread.join(2_000)
        assertTrue(failed || result == null)
        assertTrue(result != "too-late")
    }

    private data class LocalServer(val port: Int, val thread: Thread)

    private fun serveOnce(delayMs: Long, responseBody: String): LocalServer {
        val server = ServerSocket(0)
        val thread = thread(name = "cabinet-test-http") {
            server.soTimeout = 4_000
            server.accept().use { socket ->
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                Thread.sleep(delayMs)
                val bytes = responseBody.toByteArray()
                val header = "HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(header.toByteArray())
                socket.getOutputStream().write(bytes)
                socket.getOutputStream().flush()
            }
            server.close()
        }
        return LocalServer(server.localPort, thread)
    }
}
