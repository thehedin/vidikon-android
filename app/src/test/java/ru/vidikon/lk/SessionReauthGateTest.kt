package ru.vidikon.lk

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.vidikon.lk.data.LoginResult
import ru.vidikon.lk.data.PasswordChangeForm
import ru.vidikon.lk.data.PasswordChangeRequiredException
import ru.vidikon.lk.data.SessionExpiredException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class SessionReauthGateTest {

    private class Client(val name: String)

    @Test
    fun twoClientsAtOnceOneFailsAndTheOtherSignsIn() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val first = Client("old")
        val second = Client("new")
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val firstCalls = AtomicInteger()
        val secondCalls = AtomicInteger()

        val failing = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = first,
                    login = {
                        firstCalls.incrementAndGet()
                        firstStarted.complete(Unit)
                        releaseFirst.await()
                        LoginResult.Failure("Неверный логин или пароль")
                    },
                    onPasswordChange = { _, _ -> fail("смена пароля не ожидалась") },
                )
            }
        }
        firstStarted.await()

        val succeeding = async(Dispatchers.Default) {
            gate.reauthenticate(
                key = second,
                login = {
                    secondCalls.incrementAndGet()
                    LoginResult.Success("token-new", balance = null, accounts = emptyList())
                },
                onPasswordChange = { _, _ -> fail("смена пароля не ожидалась") },
            )
        }

        succeeding.await()
        releaseFirst.complete(Unit)
        val firstResult = failing.await()

        assertTrue(firstResult.exceptionOrNull() is SessionExpiredException)
        assertEquals(1, firstCalls.get())
        assertEquals(1, secondCalls.get())
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun wrongPasswordDoesNotExpireTheOtherClient() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val stale = Client("stale")
        val fresh = Client("fresh")
        val staleStarted = CompletableDeferred<Unit>()
        val releaseStale = CompletableDeferred<Unit>()
        var freshExpired = false

        val staleJob = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = stale,
                    login = {
                        staleStarted.complete(Unit)
                        releaseStale.await()
                        LoginResult.Failure("Неверный логин или пароль")
                    },
                    onPasswordChange = { _, _ -> },
                )
            }
        }
        staleStarted.await()

        // Новый профиль не должен получить чужой отказ как свою истёкшую сессию:
        // он выполняет собственный вход, даже пока старый клиент ещё в полёте.
        try {
            gate.reauthenticate(
                key = fresh,
                login = { LoginResult.Success("token-fresh", null, emptyList()) },
                onPasswordChange = { _, _ -> },
            )
        } catch (exception: SessionExpiredException) {
            freshExpired = true
        }

        releaseStale.complete(Unit)
        val staleResult = staleJob.await()

        assertFalse(freshExpired)
        assertTrue(staleResult.exceptionOrNull() is SessionExpiredException)
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun passwordChangeIsPropagatedWithTokenAndForm() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("same")
        val form = PasswordChangeForm(action = "/password", csrf = "csrf-1")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val seen = mutableListOf<Pair<String, PasswordChangeForm?>>()

        val leader = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = client,
                    login = {
                        calls.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        LoginResult.PasswordChangeRequired("pending-token", form)
                    },
                    onPasswordChange = { token, received ->
                        synchronized(seen) { seen += token to received }
                    },
                )
            }
        }
        started.await()
        val waiter = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = client,
                    login = {
                        calls.incrementAndGet()
                        LoginResult.Success("should-not-login", null, emptyList())
                    },
                    onPasswordChange = { token, received ->
                        synchronized(seen) { seen += token to received }
                    },
                )
            }
        }
        // Ожидающий должен встать в тот же полёт, а не начать второй вход.
        delay(50)
        release.complete(Unit)

        val leaderResult = leader.await()
        val waiterResult = waiter.await()

        assertTrue(leaderResult.exceptionOrNull() is PasswordChangeRequiredException)
        assertTrue(waiterResult.exceptionOrNull() is PasswordChangeRequiredException)
        assertEquals(1, calls.get())
        assertEquals(listOf("pending-token" to form), seen)
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun cancelledWaiterDoesNotEnterCriticalSection() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("one")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val actionCalls = AtomicInteger()
        val waiterEntered = AtomicInteger()

        val leader = async(Dispatchers.Default) {
            gate.run(client) {
                actionCalls.incrementAndGet()
                started.complete(Unit)
                release.await()
                "leader"
            }
        }
        started.await()

        val waiter = launch(Dispatchers.Default) {
            gate.run(client) {
                waiterEntered.incrementAndGet()
                "waiter"
            }
        }
        delay(50)
        waiter.cancel()
        waiter.join()
        release.complete(Unit)

        assertEquals("leader", leader.await())
        assertEquals(1, actionCalls.get())
        assertEquals(0, waiterEntered.get())
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun singleFlightInsideOneClient() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("one")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()

        val first = async(Dispatchers.Default) {
            gate.run(client) {
                calls.incrementAndGet()
                started.complete(Unit)
                release.await()
                "shared"
            }
        }
        started.await()
        val second = async(Dispatchers.Default) {
            gate.run(client) {
                calls.incrementAndGet()
                "other"
            }
        }
        delay(50)
        release.complete(Unit)

        assertEquals("shared", first.await())
        assertEquals("shared", second.await())
        assertEquals(1, calls.get())
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun networkErrorIsSharedAndDoesNotLookLikeExpiry() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("one")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        val leader = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = client,
                    login = {
                        started.complete(Unit)
                        release.await()
                        throw IOException("нет связи с кабинетом")
                    },
                    onPasswordChange = { _, _ -> },
                )
            }
        }
        started.await()
        val waiter = async(Dispatchers.Default) {
            runCatching {
                gate.reauthenticate(
                    key = client,
                    login = { LoginResult.Success("no", null, emptyList()) },
                    onPasswordChange = { _, _ -> },
                )
            }
        }
        delay(50)
        release.complete(Unit)

        val leaderError = leader.await().exceptionOrNull()
        val waiterError = waiter.await().exceptionOrNull()
        assertTrue(leaderError is IOException)
        assertTrue(waiterError is IOException)
        assertFalse(leaderError is SessionExpiredException)
        assertFalse(waiterError is SessionExpiredException)
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun cancelledLeaderLetsRemainingWaiterRetry() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("one")
        val started = CompletableDeferred<Unit>()
        val calls = AtomicInteger()

        val leader = launch(Dispatchers.Default) {
            gate.run(client) {
                calls.incrementAndGet()
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        }
        started.await()
        val waiter = async(Dispatchers.Default) {
            gate.run(client) {
                calls.incrementAndGet()
                "recovered"
            }
        }
        delay(50)
        leader.cancel()
        leader.join()

        assertEquals("recovered", waiter.await())
        assertEquals(2, calls.get())
        assertEquals(0, gate.pendingCount)
    }

    @Test
    fun finishedEntriesAreRemoved() = runBlocking {
        val gate = SessionReauthGate<Client>()
        val client = Client("one")
        assertEquals("ok", gate.run(client) { "ok" })
        assertEquals(0, gate.pendingCount)
        try {
            gate.run(client) { throw SessionExpiredException() }
            fail("ожидался отказ")
        } catch (exception: SessionExpiredException) {
            assertNull(exception.cause)
        }
        assertEquals(0, gate.pendingCount)
        try {
            gate.run(client) { throw CancellationException("stop") }
            fail("ожидалась отмена")
        } catch (exception: CancellationException) {
            assertEquals("stop", exception.message)
        }
        assertEquals(0, gate.pendingCount)
    }
}
