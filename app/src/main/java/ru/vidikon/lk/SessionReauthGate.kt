package ru.vidikon.lk

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import ru.vidikon.lk.data.LoginResult
import ru.vidikon.lk.data.PasswordChangeForm
import ru.vidikon.lk.data.PasswordChangeRequiredException
import ru.vidikon.lk.data.SessionExpiredException
import kotlin.coroutines.coroutineContext

/**
 * Single-flight повторного входа, привязанный к клиенту сессии.
 *
 * Ключ — экземпляр клиента: смена абонента создаёт новый репозиторий, поэтому
 * ожидающий нового профиля не встаёт в чужой незавершённый вход. Внутри одного
 * клиента параллельные вызовы ждут один общий результат.
 */
internal class SessionReauthGate<K : Any> {

    private val lock = Any()
    private val flights = HashMap<K, Flight>()

    /** Сколько незавершённых записей ещё лежит в карте. Для тестов очистки. */
    internal val pendingCount: Int
        get() = synchronized(lock) { flights.size }

    /**
     * Выполняет [action] один раз на ключ [key]. Параллельные вызовы с тем же
     * ключом получают тот же успех или ту же ошибку. Другой ключ идёт своим
     * полётом и не видит чужой результат.
     */
    suspend fun <T> run(key: K, action: suspend () -> T): T {
        while (true) {
            coroutineContext.ensureActive()
            val flight: Flight
            val leader: Boolean
            synchronized(lock) {
                val existing = flights[key]
                if (existing != null) {
                    existing.waiters++
                    flight = existing
                    leader = false
                } else {
                    flight = Flight()
                    flight.waiters = 1
                    flights[key] = flight
                    leader = true
                }
            }
            try {
                if (leader) {
                    try {
                        flight.complete(FlightOutcome.Value(action()))
                    } catch (cancelled: CancellationException) {
                        // Лидер отменён: ожидающие того же клиента не должны
                        // получить CancellationException и не должны считать
                        // сессию восстановленной. Снимаем запись сразу, иначе
                        // повторный заход снова увидит Abandoned и зациклится.
                        flight.complete(FlightOutcome.Abandoned)
                        synchronized(lock) {
                            if (flights[key] === flight) flights.remove(key)
                        }
                        throw cancelled
                    } catch (error: Throwable) {
                        flight.complete(FlightOutcome.Failure(error))
                    }
                }
                when (val outcome = flight.await()) {
                    FlightOutcome.Abandoned -> continue
                    is FlightOutcome.Failure -> throw outcome.error
                    is FlightOutcome.Value -> {
                        @Suppress("UNCHECKED_CAST")
                        return outcome.value as T
                    }
                }
            } finally {
                synchronized(lock) {
                    flight.waiters--
                    // Запись без участников больше не нужна: следующий вход
                    // того же клиента создаст новую, а старый ключ не копится.
                    if (flight.waiters == 0 && flights[key] === flight && flight.isDone) {
                        flights.remove(key)
                    }
                }
            }
        }
    }

    private class Flight {
        var waiters: Int = 0
        private val done = CompletableDeferred<FlightOutcome>()

        val isDone: Boolean
            get() = done.isCompleted

        fun complete(outcome: FlightOutcome) {
            done.complete(outcome)
        }

        suspend fun await(): FlightOutcome = done.await()
    }

    private sealed interface FlightOutcome {
        data class Value(val value: Any?) : FlightOutcome
        data class Failure(val error: Throwable) : FlightOutcome
        data object Abandoned : FlightOutcome
    }
}

/**
 * Повторный вход одного клиента: успех, смена пароля с токеном и формой,
 * отказ в учётных данных. Сетевой сбой [login] пробрасывается как есть,
 * чтобы сессия не закрывалась из-за отсутствия связи.
 */
internal suspend fun <K : Any> SessionReauthGate<K>.reauthenticate(
    key: K,
    login: suspend () -> LoginResult,
    onPasswordChange: (pendingToken: String, form: PasswordChangeForm?) -> Unit,
) {
    run(key) {
        when (val result = login()) {
            is LoginResult.Success -> Unit
            is LoginResult.PasswordChangeRequired -> {
                onPasswordChange(result.pendingToken, result.form)
                throw PasswordChangeRequiredException()
            }
            is LoginResult.Failure -> throw SessionExpiredException()
        }
    }
}
