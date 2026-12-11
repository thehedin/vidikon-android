package ru.vidikon.lk.data

import android.annotation.SuppressLint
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

    private val prefs: SharedPreferences by lazy {
        EncryptedSharedPreferences.create(
            context.applicationContext,
            FILE_NAME,
            MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun load(): Pair<String, String>? {
        return try {
            val login = prefs.getString(KEY_LOGIN, null)
            val password = prefs.getString(KEY_PASSWORD, null)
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
        try {
            prefs.edit {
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

    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен: выход должен быть подтверждённым.
    fun clear(): Boolean {
        return try {
            if (prefs.edit().clear().commit()) return true
            deletePreferenceFiles(appContext, FILE_NAME)
        } catch (exception: Exception) {
            deletePreferenceFiles(appContext, FILE_NAME)
        } catch (error: LinkageError) {
            // Keystore-классы недоступны — хранилище через API не очистить.
            // Файл при этом мог остаться на диске (например, от прошлой версии
            // ОС), поэтому удаляем его и сообщаем реальный результат.
            deletePreferenceFiles(appContext, FILE_NAME)
        }
    }

    private companion object {
        const val FILE_NAME = "vidikon_credentials"
        const val KEY_LOGIN = "login"
        const val KEY_PASSWORD = "password"
    }
}
