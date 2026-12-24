package ru.vidikon.lk.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Состояние входа по PIN. Сам PIN хранится только в виде соли и хеша. */
data class SecuritySettings(
    val enabled: Boolean = false,
    val hasPin: Boolean = false,
    val biometricEnabled: Boolean = false,
    /** Хранилище защиты повреждено/не читается: вход по PIN невозможен, нужен сброс. */
    val corrupted: Boolean = false,
)

/**
 * Вход в приложение по PIN на 4 цифры и, по желанию, по биометрии.
 *
 * PIN не хранится: сохраняются 16-байтная соль и PBKDF2-SHA256-хеш
 * (120 000 итераций). Все операции синхронные, их нужно вызывать
 * с фонового потока.
 */
class SecurityStore(context: Context) {

    private val appContext = context.applicationContext

    // Отказ создания не кэшируем: разовый сбой Keystore не должен запирать
    // защиту до перезапуска процесса. Повтор — через settings() / кнопку UI.
    private val prefsCache = EncryptedPrefsCache {
        runCatching {
            EncryptedSharedPreferences.create(
                appContext,
                FILE_NAME,
                MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrNull()
    }

    private var seenGeneration = 0

    private val prefs: SharedPreferences?
        get() {
            if (seenGeneration != storeGeneration) {
                prefsCache.invalidate()
                seenGeneration = storeGeneration
            }
            return prefsCache.get()
        }

    fun settings(): SecuritySettings = synchronized(accessLock) {
        // Demo не включает PIN и не читает чужое хранилище защиты.
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) {
            val demo = SecuritySettings()
            cachedSettings = demo
            return demo
        }
        // Файлы защиты удалены при сбросе, но созданный экземпляр хранилища
        // ещё в памяти — до перезапуска считаем защиту снятой.
        val store = prefs ?: return SecuritySettings(corrupted = true)
        // Повреждение хранилища нельзя превращать в «PIN не задан» — иначе
        // защита бесшумно отключится при читаемых профилях. Это fail-closed.
        val result = try {
            val enabledFlag = store.getBoolean(KEY_ENABLED, false)
            val salt = store.getString(KEY_SALT, null)
            val hash = store.getString(KEY_HASH, null)
            val hasPin = salt != null && hash != null
            val biometricEnabled = store.getBoolean(KEY_BIOMETRIC, false)
            val pinWasEnabled = store.getBoolean(KEY_PIN_WAS_ENABLED, false) ||
                (enabledFlag && hasPin)
            ru.vidikon.lk.resolveSecuritySettings(
                enabledFlag = enabledFlag,
                hasPin = hasPin,
                biometricEnabled = biometricEnabled,
                pinWasEnabled = pinWasEnabled,
            )
        } catch (exception: Exception) {
            SecuritySettings(corrupted = true)
        } catch (error: LinkageError) {
            SecuritySettings(corrupted = true)
        }
        cachedSettings = result
        result
    }

    /** Включает вход по PIN. Возвращает true, если запись сохранилась. */
    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен, чтобы не оставить защиту без PIN.
    fun enable(pin: String): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return false
        if (!isValidPin(pin)) return false
        val store = prefs ?: return false
        val algorithm = availableKdf() ?: return false
        resetPinFailuresLocked(store)
        val salt = newSalt()
        val hash = hashPin(pin, salt, algorithm) ?: return false
        return runCatching {
            store.edit()
                .putBoolean(KEY_ENABLED, true)
                .putBoolean(KEY_PIN_WAS_ENABLED, true)
                .putString(KEY_KDF, algorithm)
                .putString(KEY_SALT, encode(salt))
                .putString(KEY_HASH, encode(hash))
                .commit()
        }.getOrDefault(false)
    }

    /** Меняет PIN, оставляя вход по PIN включённым. */
    @SuppressLint("UseKtx", "ApplySharedPref")
    fun setPin(pin: String): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return false
        if (!isValidPin(pin)) return false
        val store = prefs ?: return false
        val algorithm = availableKdf() ?: return false
        resetPinFailuresLocked(store)
        val salt = newSalt()
        val hash = hashPin(pin, salt, algorithm) ?: return false
        return runCatching {
            store.edit()
                .putBoolean(KEY_ENABLED, true)
                .putBoolean(KEY_PIN_WAS_ENABLED, true)
                .putString(KEY_KDF, algorithm)
                .putString(KEY_SALT, encode(salt))
                .putString(KEY_HASH, encode(hash))
                .commit()
        }.getOrDefault(false)
    }

    /**
     * Выключает вход по PIN. PIN и биометрия удаляются: при повторном
     * включении пользователь задаёт новый PIN. false — запись не сохранилась,
     * и настройку нельзя считать выключенной.
     */
    @SuppressLint("UseKtx", "ApplySharedPref")
    fun disable(): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return true
        // Файлы защиты уже сброшены: выключать нечего.
        val store = prefs ?: return false
        resetPinFailuresLocked(store)
        runCatching {
            store.edit()
                .putBoolean(KEY_ENABLED, false)
                .putBoolean(KEY_PIN_WAS_ENABLED, false)
                .putBoolean(KEY_BIOMETRIC, false)
                .remove(KEY_SALT)
                .remove(KEY_HASH)
                .commit()
        }.getOrDefault(false)
    }

    /**
     * Остаток паузы после серии неверных PIN-кодов, мс. Защищает от перебора
     * 4-значного PIN без блокировки самого приложения: при паузе проверка
     * даже не запускает PBKDF2.
     */
    fun lockoutRemainingMs(): Long = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return 0L
        val store = prefs ?: return 0L
        lockoutRemainingLocked(store)
    }

    /** Проверяет PIN. false — неверный код или пауза, true — вход разрешён. */
    fun verify(pin: String): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return false
        // Пустой/неформатный PIN не может быть верным, но и расходовать
        // лимит попыток на пустое поле нельзя.
        if (!isValidPin(pin)) return false
        val store = prefs ?: return false
        if (lockoutRemainingLocked(store) > 0L) return false
        val now = System.currentTimeMillis()
        val ok = runCatching { verifyLocked(store, pin) }.getOrDefault(false)
        if (ok) resetPinFailuresLocked(store) else notePinFailureLocked(store, now)
        ok
    }

    private fun lockoutRemainingLocked(store: SharedPreferences): Long = pinLockoutRemainingMs(
        nowElapsed = SystemClock.elapsedRealtime(),
        nowWall = System.currentTimeMillis(),
        blockedUntilElapsed = store.getLong(KEY_BLOCKED_UNTIL_ELAPSED, 0L),
        blockedUntilWall = store.getLong(KEY_BLOCKED_UNTIL, 0L),
        elapsedMark = store.getLong(KEY_BLOCKED_ELAPSED_MARK, 0L),
        delayMs = store.getLong(KEY_BLOCKED_DELAY, 0L),
    )

    @SuppressLint("ApplySharedPref", "UseKtx")
    private fun resetPinFailuresLocked(store: SharedPreferences) {
        // commit: пауза должна пережить и kill процесса.
        store.edit()
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_BLOCKED_UNTIL)
            .remove(KEY_BLOCKED_UNTIL_ELAPSED)
            .remove(KEY_BLOCKED_ELAPSED_MARK)
            .remove(KEY_BLOCKED_DELAY)
            .commit()
    }

    @SuppressLint("ApplySharedPref", "UseKtx")
    private fun notePinFailureLocked(store: SharedPreferences, now: Long) {
        // Счётчик живёт в хранилище, а не в памяти: force-quit не должен
        // снимать паузу и ускорять перебор 4-значного PIN.
        val failures = store.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        // 5, 10, 15, 20+ ошибок → 30 с, 2 мин, 10 мин, 30 мин.
        val delay = when {
            failures < 5 -> 0L
            failures < 10 -> 30_000L
            failures < 15 -> 120_000L
            failures < 20 -> 600_000L
            else -> 1_800_000L
        }
        val elapsed = SystemClock.elapsedRealtime()
        store.edit()
            .putInt(KEY_FAILED_ATTEMPTS, failures)
            .putLong(KEY_BLOCKED_UNTIL, if (delay > 0) now + delay else 0L)
            .putLong(KEY_BLOCKED_UNTIL_ELAPSED, if (delay > 0) elapsed + delay else 0L)
            .putLong(KEY_BLOCKED_ELAPSED_MARK, if (delay > 0) elapsed else 0L)
            .putLong(KEY_BLOCKED_DELAY, delay)
            .commit()
    }

    private fun verifyLocked(store: SharedPreferences, pin: String): Boolean {
        val salt = store.getString(KEY_SALT, null)
        val stored = store.getString(KEY_HASH, null)
        if (salt == null || stored == null) {
            // Нет записи PIN — подтверждать нечего. Возвращать true при
            // выключенном PIN нельзя: проверка стала бы бесплатной.
            return false
        }
        val algorithm = store.getString(KEY_KDF, null) ?: DEFAULT_KDF
        val actual = hashPin(pin, decode(salt), algorithm) ?: return false
        return MessageDigest.isEqual(actual, decode(stored))
    }

    @SuppressLint("UseKtx", "ApplySharedPref")
    fun setBiometricEnabled(enabled: Boolean): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return false
        val store = prefs ?: return false
        // commit(): экран должен показать реальное состояние после перечитывания,
        // а не подтверждать запись, которая могла не сохраниться.
        return runCatching {
            store.edit().putBoolean(KEY_BIOMETRIC, enabled).commit()
        }.getOrDefault(false)
    }

    /**
     * Полное удаление настроек входа. Используется при «Забыли PIN» и выходе.
     * true — настройки точно стёрты; false — хранилище недоступно, защиту
     * нельзя считать снятой.
     */
    fun clear(): Boolean = synchronized(accessLock) {
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) {
            cachedSettings = SecuritySettings()
            return true
        }
        // Удаляем файл целиком: edit().clear() оставляет живой
        // EncryptedSharedPreferences, который может вернуть старый PIN.
        var deleted = false
        try {
            deleted = deleteSharedPreferenceStore(appContext, FILE_NAME)
        } finally {
            // Даже при частичном сбое живой экземпляр не должен отдать старый PIN.
            resetLiveStoreAfterDelete(
                deleteSucceeded = deleted,
                invalidateCache = { prefsCache.invalidate() },
                bumpGeneration = {
                    storeGeneration++
                    seenGeneration = storeGeneration
                },
                resetMemory = { cachedSettings = null },
            )
        }
        deleted
    }

    companion object {
        /**
         * Общий на процесс lock: настройки входа меняют UI и полный выход
         * через разные экземпляры SecurityStore.
         */
        private val accessLock = Any()

        /**
         * Последнее прочитанное состояние в этом процессе. Нужно, чтобы при
         * повороте экрана UI не ждал повторного чтения зашифрованного файла.
         */
        @Volatile
        private var cachedSettings: SecuritySettings? = null

        /** Поколение файлов: после удаления старый экземпляр хранилища не используем. */
        @Volatile
        private var storeGeneration: Int = 0

        fun lastKnownSettings(): SecuritySettings? = cachedSettings

        private const val FILE_NAME = "vidikon_security"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_KDF = "kdf"
        private const val KEY_SALT = "salt"
        private const val KEY_HASH = "hash"
        private const val KEY_FAILED_ATTEMPTS = "pin_failed_attempts"
        private const val KEY_BLOCKED_UNTIL = "pin_blocked_until"
        private const val KEY_BLOCKED_UNTIL_ELAPSED = "pin_blocked_until_elapsed"
        private const val KEY_BLOCKED_ELAPSED_MARK = "pin_blocked_elapsed_mark"
        private const val KEY_BLOCKED_DELAY = "pin_blocked_delay"
        private const val KEY_BIOMETRIC = "biometric"
        private const val KEY_PIN_WAS_ENABLED = "pin_was_enabled"

        private const val ITERATIONS = 120_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16

        /**
         * PBKDF2WithHmacSHA256 появился только в API 26, а minSdk проекта — 24.
         * На Android 7.x используем SHA1-вариант и запоминаем алгоритм вместе
         * с хешем, чтобы проверка PIN всегда шла тем же способом.
         */
        private const val DEFAULT_KDF = "PBKDF2WithHmacSHA256"
        private val KDF_CANDIDATES = listOf(DEFAULT_KDF, "PBKDF2WithHmacSHA1")

        fun isValidPin(pin: String): Boolean = pin.length == 4 && pin.all { it.isDigit() }

        private fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

        private fun hashPin(pin: String, salt: ByteArray, algorithm: String): ByteArray? =
            runCatching {
                val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
                try {
                    SecretKeyFactory.getInstance(algorithm)
                        .generateSecret(spec)
                        .encoded
                } finally {
                    spec.clearPassword()
                }
            }.getOrNull()

        /** Первый поддерживаемый устройством алгоритм PBKDF2. */
        private fun availableKdf(): String? = KDF_CANDIDATES.firstOrNull { algorithm ->
            runCatching { SecretKeyFactory.getInstance(algorithm) }.isSuccess
        }

        private fun encode(bytes: ByteArray): String =
            Base64.encodeToString(bytes, Base64.NO_WRAP)

        private fun decode(value: String): ByteArray =
            runCatching { Base64.decode(value, Base64.NO_WRAP) }.getOrDefault(ByteArray(0))
    }
}

/**
 * Остаток паузы PIN: в той же загрузке — elapsedRealtime, после ребута —
 * стенные часы, но не дольше исходной паузы, чтобы откат часов не растянул её.
 */
internal fun pinLockoutRemainingMs(
    nowElapsed: Long,
    nowWall: Long,
    blockedUntilElapsed: Long,
    blockedUntilWall: Long,
    elapsedMark: Long,
    delayMs: Long,
): Long {
    if (blockedUntilWall <= 0L && blockedUntilElapsed <= 0L) return 0L
    val rebooted = elapsedMark > 0L && nowElapsed < elapsedMark
    if (!rebooted && blockedUntilElapsed > 0L) {
        return (blockedUntilElapsed - nowElapsed).coerceAtLeast(0L)
    }
    val wallLeft = (blockedUntilWall - nowWall).coerceAtLeast(0L)
    return if (delayMs > 0L) wallLeft.coerceAtMost(delayMs) else wallLeft
}
