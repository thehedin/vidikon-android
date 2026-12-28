package ru.vidikon.lk.data

/**
 * Кэш успешного открытия хранилища.
 *
 * Разовый сбой нельзя запоминать как «хранилища нет» до перезапуска
 * процесса: иначе экран защиты остаётся fail-closed даже после того, как
 * ключ снова доступен. Неудачную попытку не кэшируем — следующий вызов
 * (кнопка «Повторить») открывает хранилище заново. Успешный экземпляр
 * держим, чтобы не создавать MasterKey на каждое чтение.
 */
internal class EncryptedPrefsCache<T : Any>(
    private val opener: () -> T?,
) {
    @Volatile
    private var cached: T? = null

    fun get(): T? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val opened = opener()
            // Кэшируем только успех: null остаётся поводом повторить открытие.
            if (opened != null) cached = opened
            return opened
        }
    }

    /** После удаления файлов старый экземпляр больше не отдаём. */
    fun invalidate() {
        synchronized(this) {
            cached = null
        }
    }
}
