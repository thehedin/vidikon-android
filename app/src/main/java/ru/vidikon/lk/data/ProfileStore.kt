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

    // Отказ создания не кэшируем: временный сбой Keystore не должен
    // оставлять список абонентов нечитаемым до перезапуска процесса.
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
                lastKnown = null
                seenGeneration = storeGeneration
            }
            return prefsCache.get()
        }

    /**
     * Последнее успешно прочитанное/записанное состояние. Возвращается, если
     * зашифрованное хранилище временно не читается: UI не должен внезапно
     * показывать пустой список сохранённых абонентов.
     */
    @Volatile
    private var lastKnown: ProfileState? = null

    fun inspection(): ProfileInspection = synchronized(accessLock) {
        inspectLocked()
    }

    fun state(): ProfileState = synchronized(accessLock) {
        val loaded = inspectLocked()
        if (loaded.readable) {
            lastKnown = loaded.state
            loaded.state
        } else {
            lastKnown ?: ProfileState()
        }
    }

    /** Чтение для изменяющих операций: null — хранилище не читается или повреждено. */
    fun load(): ProfileState? = synchronized(accessLock) {
        val loaded = inspectLocked()
        if (!loaded.readable || loaded.damaged) return null
        lastKnown = loaded.state
        loaded.state
    }

    fun add(login: String, password: String): AddProfileResult = synchronized(accessLock) {
        val cleanLogin = login.trim()
        if (cleanLogin.isEmpty() || password.isEmpty()) {
            return AddProfileResult.InvalidCredentials
        }
        val current = healthyOrNull() ?: return AddProfileResult.StorageError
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
        val current = healthyOrNull() ?: return false
        if (current.profiles.none { it.id == id }) return false
        write(current.copy(activeId = id))
    }

    fun update(id: String, transform: (Profile) -> Profile): Profile? = synchronized(accessLock) {
        val current = healthyOrNull() ?: return null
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
        val current = healthyOrNull() ?: return null
        val profiles = current.profiles.filterNot { it.id == id }
        val activeId = if (current.activeId == id) null else current.activeId
        val next = ProfileRules.sanitize(profiles, activeId)
        // При сбое записи возвращаем прежнее состояние: UI не должен
        // показывать профиль удалённым, пока он остался в хранилище.
        if (!write(next)) return current
        next
    }

    /** Сохранить сырую повреждённую запись в том же зашифрованном хранилище. */
    fun saveDamagedCopy(): Boolean = synchronized(accessLock) {
        vaultOrNull()?.saveCopy() == true
    }

    /**
     * Пользователь согласился продолжить с уцелевшими абонентами.
     * null — решение применить не удалось, повреждённая запись на месте.
     */
    fun continueWithoutDamaged(): ProfileInspection? = synchronized(accessLock) {
        val vault = vaultOrNull() ?: return null
        vault.continueWithoutDamaged() ?: return null
        inspectLocked().also { if (it.readable) lastKnown = it.state }
    }

    /** Сброс повреждённого списка по явному решению пользователя. */
    fun resetDamaged(): ProfileInspection? = synchronized(accessLock) {
        val vault = vaultOrNull() ?: return null
        if (!vault.resetDamaged()) return null
        // Файл целиком не удаляем: в нём остаются rescue и backup.
        // Переоткрываем EncryptedSharedPreferences, иначе старый экземпляр
        // может снова отдать повреждённые значения из памяти.
        reopenStore()
        inspectLocked().also { if (it.readable) lastKnown = it.state }
    }

    /** Откат к backup или ранее сохранённой копии. */
    fun rollbackDamaged(): ProfileInspection? = synchronized(accessLock) {
        val vault = vaultOrNull() ?: return null
        vault.rollback()?.also { if (it.readable) lastKnown = it.state }
    }

    /** Полное удаление профилей. true — данные точно стёрты. */
    fun clear(): Boolean = synchronized(accessLock) {
        // Удаляем файл, а не только чистим живой экземпляр: иначе после
        // выхода старые профили могут вернуться из памяти EncryptedSharedPreferences.
        val deleted = try {
            deleteSharedPreferenceStore(appContext, FILE_NAME)
        } catch (_: Exception) {
            false
        }
        if (deleted) {
            resetLiveStoreAfterDelete(
                deleteSucceeded = true,
                invalidateCache = { prefsCache.invalidate() },
                bumpGeneration = {
                    storeGeneration++
                    seenGeneration = storeGeneration
                },
                resetMemory = { lastKnown = null },
            )
        }
        // При частичном сбое не затираем in-memory состояние: caller получит false и сможет
        // показать ошибку, не теряя последний известный снимок для восстановления/повтора.
        deleted
    }

    /** Сбрасывает кэш и поколение, чтобы следующий доступ открыл файл заново. */
    private fun reopenStore() {
        prefsCache.invalidate()
        storeGeneration++
        seenGeneration = storeGeneration
        lastKnown = null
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
            val current = healthyOrNull() ?: return null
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

    private fun inspectLocked(): ProfileInspection {
        val vault = vaultOrNull() ?: return UNREADABLE
        return try {
            vault.inspect()
        } catch (exception: Exception) {
            UNREADABLE
        } catch (error: LinkageError) {
            UNREADABLE
        }
    }

    private fun healthyOrNull(): ProfileState? {
        val loaded = inspectLocked()
        if (!loaded.readable || loaded.damaged) return null
        lastKnown = loaded.state
        return loaded.state
    }

    private fun vaultOrNull(): ProfileVault? {
        val store = prefs ?: return null
        return ProfileVault(PrefsBlobStore(store))
    }

    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен, чтобы не потерять профиль при сбое записи.
    private fun write(state: ProfileState): Boolean {
        val vault = vaultOrNull() ?: return false
        val saved = runCatching { vault.write(state) }.getOrDefault(false)
        if (saved) {
            lastKnown = state
        }
        return saved
    }

    private class PrefsBlobStore(
        private val store: SharedPreferences,
    ) : ProfileBlobStore {
        override fun get(key: String): String? = store.getString(key, null)

        @SuppressLint("UseKtx", "ApplySharedPref")
        override fun commit(updates: Map<String, String?>): Boolean {
            val editor = store.edit()
            for ((key, value) in updates) {
                if (value == null) editor.remove(key) else editor.putString(key, value)
            }
            return editor.commit()
        }

        @SuppressLint("UseKtx", "ApplySharedPref")
        override fun clear(): Boolean = store.edit().clear().commit()
    }

    private companion object {
        /**
         * Общий на процесс lock: UI и фоновый воркер создают свои экземпляры
         * ProfileStore, и раздельные lock'и не защищали бы общий файл.
         */
        val accessLock = Any()

        /** Поколение файлов: после удаления старый экземпляр хранилища не используем. */
        @Volatile
        var storeGeneration = 0

        const val FILE_NAME = "vidikon_profiles"

        val UNREADABLE = ProfileInspection(
            state = ProfileState(),
            damaged = false,
            readable = false,
            canRollback = false,
            copySaved = false,
        )
    }
}
