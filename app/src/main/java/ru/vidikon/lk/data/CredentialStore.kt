package ru.vidikon.lk.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Логин и пароль хранятся на устройстве в зашифрованном виде.
 * Ключ лежит в Android Keystore; cookie и CSRF по-прежнему только в памяти процесса.
 *
 * Это legacy-хранилище одного профиля: новые установки используют [ProfileStore],
 * а старые данные переносятся в него один раз при обновлении.
 */
class CredentialStore(context: Context) {

    private val appContext = context.applicationContext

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

    // Миграция, фоновый воркер и полный выход ходят сюда параллельно:
    // без общего lock чтение могло вернуть пару прямо посреди clear().
    fun load(): Pair<String, String>? = synchronized(accessLock) {
        // Файлы удалены аварийной очисткой: старый экземпляр хранилища отдал бы
        // уже удалённую пару, а запись воссоздала бы файл.
        val store = prefs ?: return null
        try {
            val login = store.getString(KEY_LOGIN, null)
            val password = store.getString(KEY_PASSWORD, null)
            if (login.isNullOrBlank() || password.isNullOrEmpty()) null else login to password
        } catch (exception: Exception) {
            // Читаемая пара не стирается при сбое чтения: потеря данных
            // необратима, а wipe миграции делает это явным решением.
            null
        } catch (error: LinkageError) {
            // Keystore-классы отсутствуют на старых прошивках.
            null
        }
    }

    fun save(login: String, password: String) {
        synchronized(accessLock) {
            val store = prefs ?: return
            try {
                store.edit {
                    putString(KEY_LOGIN, login.trim())
                    putString(KEY_PASSWORD, password)
                }
            } catch (exception: Exception) {
                // Хранилище недоступно (например, ключ ещё не создан после перезагрузки) —
                // вход продолжается, просто данные не сохранятся до следующего раза.
            } catch (error: LinkageError) {
                // Keystore-классы отсутствуют на старых прошивках — вход не блокируем.
            }
        }
    }

    fun clear(): Boolean = synchronized(accessLock) {
        // Удаляем файл, а не только чистим живой экземпляр: иначе старый
        // логин может вернуться из памяти EncryptedSharedPreferences.
        var deleted = false
        try {
            deleted = deleteSharedPreferenceStore(appContext, FILE_NAME)
        } finally {
            // Даже при частичном сбое живой экземпляр не должен отдать старую пару.
            resetLiveStoreAfterDelete(
                deleteSucceeded = deleted,
                invalidateCache = { prefsCache.invalidate() },
                bumpGeneration = {
                    storeGeneration++
                    seenGeneration = storeGeneration
                },
                resetMemory = {},
            )
        }
        deleted
    }

    private companion object {
        val accessLock = Any()

        /** Поколение файлов: после удаления старый экземпляр хранилища не используем. */
        @Volatile
        var storeGeneration = 0
        const val FILE_NAME = "vidikon_credentials"
        const val KEY_LOGIN = "login"
        const val KEY_PASSWORD = "password"
    }
}
