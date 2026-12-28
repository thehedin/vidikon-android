package ru.vidikon.lk.data

import java.util.concurrent.atomic.AtomicInteger

/**
 * Поколение cookie-сессии кабинета. logout/clearSession увеличивает метку;
 * вход, начатый до сброса, по завершении видит чужое поколение и не
 * оставляет только что полученную cookie новой сессии.
 */
internal class SessionEpoch {
    private val value = AtomicInteger(0)

    fun current(): Int = value.get()

    fun bump(): Int = value.incrementAndGet()

    fun isCurrent(started: Int): Boolean = value.get() == started
}
