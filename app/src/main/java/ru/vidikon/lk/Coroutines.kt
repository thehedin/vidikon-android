package ru.vidikon.lk

import kotlinx.coroutines.CancellationException

/**
 * Необязательный запрос: сетевой сбой или ошибка разбора не должны срывать
 * основной сценарий, но отмену корутины проглатывать нельзя — иначе работа
 * продолжится после закрытия экрана или отмены синхронизации.
 */
internal suspend fun <T> attemptOrNull(block: suspend () -> T): T? = try {
    block()
} catch (exception: CancellationException) {
    throw exception
} catch (exception: Exception) {
    null
}
