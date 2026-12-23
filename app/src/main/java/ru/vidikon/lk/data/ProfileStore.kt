package ru.vidikon.lk.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

sealed interface AddProfileResult {
    data class Added(val profile: Profile) : AddProfileResult
    data class AlreadyExists(val profile: Profile) : AddProfileResult
    object LimitReached : AddProfileResult
    object InvalidCredentials : AddProfileResult

    /** Не удалось записать профиль в зашифрованное хранилище. */
    object StorageError : AddProfileResult
}

/**
 * Список профилей в EncryptedSharedPreferences.
 *
 * Все операции синхронные и защищены общим lock: UI и фоновый worker могут
 * писать снимки баланса одновременно, поэтому чтение-изменение-запись нельзя
 * разрывать. Вызывать с фонового потока (Dispatchers.IO).
 */
class ProfileStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences? by lazy {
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

    /**
     * Последнее успешно прочитанное/записанное состояние. Возвращается, если
     * зашифрованное хранилище временно не читается: UI не должен внезапно
     * показывать пустой список сохранённых абонентов.
     */
    @Volatile
    private var lastKnown: ProfileState? = null

    fun state(): ProfileState = synchronized(accessLock) {
        val loaded = read()
        if (loaded != null) {
            lastKnown = loaded
            loaded
        } else {
            lastKnown ?: ProfileState()
        }
    }

    /** Чтение для изменяющих операций: null — хранилище не читается. */
    fun load(): ProfileState? = synchronized(accessLock) {
        read()?.also { lastKnown = it }
    }

    fun add(login: String, password: String): AddProfileResult = synchronized(accessLock) {
        val cleanLogin = login.trim()
        if (cleanLogin.isEmpty() || password.isEmpty()) {
            return AddProfileResult.InvalidCredentials
        }
        val current = read() ?: return AddProfileResult.StorageError
        val normalized = ProfileRules.normalizeLogin(cleanLogin)
        current.profiles.firstOrNull {
            ProfileRules.normalizeLogin(it.login) == normalized
        }?.let { existing ->
            return AddProfileResult.AlreadyExists(existing)
        }
        if (current.profiles.size >= ProfileRules.MAX_PROFILES) {
            return AddProfileResult.LimitReached
        }
        val profile = Profile(
            id = ProfileRules.newId(),
            login = cleanLogin,
            password = password,
        )
        if (!write(ProfileState(current.profiles + profile, current.activeId))) {
            return AddProfileResult.StorageError
        }
        AddProfileResult.Added(profile)
    }

    fun setActive(id: String): Boolean = synchronized(accessLock) {
        val current = read() ?: return false
        if (current.profiles.none { it.id == id }) return false
        write(current.copy(activeId = id))
    }

    fun update(id: String, transform: (Profile) -> Profile): Profile? = synchronized(accessLock) {
        val current = read() ?: return null
        val index = current.profiles.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = transform(current.profiles[index]).copy(id = id)
        val profiles = current.profiles.toMutableList().apply { this[index] = updated }
        if (!write(ProfileState(profiles, current.activeId))) return null
        updated
    }

    fun updatePassword(id: String, password: String): Profile? =
        update(id) { it.copy(password = password) }

    /**
     * Обновляет данные, которые приходят из кабинета. Пустые значения не
     * затирают уже сохранённые: кабинет может временно не отдать адрес.
     */
    fun updateSnapshot(
        id: String,
        contract: String? = null,
        address: String? = null,
        phone: String? = null,
        fio: String? = null,
        balance: String? = null,
        currency: String? = null,
    ): Profile? = update(id) { current ->
        current.copy(
            contract = contract?.takeIf { it.isNotBlank() } ?: current.contract,
            address = address?.takeIf { it.isNotBlank() } ?: current.address,
            phone = phone?.takeIf { it.isNotBlank() } ?: current.phone,
            fio = fio?.takeIf { it.isNotBlank() } ?: current.fio,
            // Пустой баланс кабинета не должен затирать последний известный.
            balance = balance?.takeIf { it.isNotBlank() } ?: current.balance,
            currency = currency?.takeIf { it.isNotBlank() } ?: current.currency,
            updatedAt = System.currentTimeMillis(),
        )
    }

    /**
     * Удаляет профиль; если он был активным, активным становится первый оставшийся.
     * null — хранилище не читается или запись не удалась: вызывающий код не должен
     * считать профиль удалённым (иначе чистит уведомления и UI раньше времени).
     */
    fun remove(id: String): ProfileState? = synchronized(accessLock) {
        val current = read() ?: return null
        val profiles = current.profiles.filterNot { it.id == id }
        val activeId = if (current.activeId == id) null else current.activeId
        val next = ProfileRules.sanitize(profiles, activeId)
        // При сбое записи возвращаем прежнее состояние: UI не должен
        // показывать профиль удалённым, пока он остался в хранилище.
        if (!write(next)) return current
        next
    }

    /** Полное удаление профилей. true — данные точно стёрты. */
    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен, чтобы знать, сохранились ли данные.
    fun clear(): Boolean = synchronized(accessLock) {
        val store = prefs
        if (store != null) {
            val cleared = runCatching { store.edit().clear().commit() }.getOrDefault(false)
            if (cleared) {
                lastKnown = ProfileState()
                return true
            }
        }
        // Хранилище не читается/не пишется (сбой Keystore, повреждённый XML):
        // обычная очистка невозможна, а wipe не должен застревать навсегда.
        // Удаляем файл целиком вместе с его ключами, как это делает
        // SecurityStore.clear() — данные абонентов важнее сохранения отказа.
        if (deletePreferenceFiles(appContext, FILE_NAME)) {
            // До перезапуска процесса старый экземпляр хранилища не используем.
            storageReset = true
            lastKnown = ProfileState()
            return true
        }
        false
    }

    /**
     * Переносит старую одиночную пару логин/пароль в первый профиль.
     * Возвращает профиль только если запись действительно сохранилась.
     */
    fun migrateLegacy(login: String?, password: String?): Profile? {
        val cleanLogin = login?.trim().orEmpty()
        val secret = password.orEmpty()
        if (cleanLogin.isEmpty() || secret.isEmpty()) return null
        synchronized(accessLock) {
            val current = read() ?: return null
            if (current.profiles.isNotEmpty()) return null
            val profile = Profile(
                id = ProfileRules.newId(),
                login = cleanLogin,
                password = secret,
            )
            if (!write(ProfileState(listOf(profile), profile.id))) return null
            return profile
        }
    }

    /** null — хранилище не читается или данные повреждены; писать нельзя. */
    private fun read(): ProfileState? {
        // Файлы удалены аварийной очисткой: старый экземпляр хранилища отдал бы
        // уже удалённые профили, а запись воссоздала бы файл.
        if (storageReset) return null
        val store = prefs ?: return null
        val raw = try {
            store.getString(KEY_STATE, null)
        } catch (exception: Exception) {
            return null
        } catch (error: LinkageError) {
            return null
        }
        return ProfileCodec.decodeOrNull(raw)
    }

    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен, чтобы не потерять профиль при сбое записи.
    private fun write(state: ProfileState): Boolean {
        if (storageReset) return false
        val store = prefs ?: return false
        val saved = runCatching {
            store.edit()
                .putString(KEY_STATE, ProfileCodec.encode(state))
                .commit()
        }.getOrDefault(false)
        if (saved) {
            lastKnown = state
        }
        return saved
    }

    private companion object {
        /**
         * Общий на процесс lock: UI и фоновый воркер создают свои экземпляры
         * ProfileStore, и раздельные lock'и не защищали бы общий файл.
         */
        val accessLock = Any()

        /** Файлы удалены аварийной очисткой: хранилище экземпляра больше не читаем. */
        @Volatile
        var storageReset = false

        const val FILE_NAME = "vidikon_profiles"
        const val KEY_STATE = "state"
    }
}
