package ru.vidikon.lk.data

/**
 * Снимок хранилища профилей для UI и мутаций. [raw] наружу не отдаём:
 * в нём пароли, им нельзя попасть в состояние экрана.
 */
data class ProfileInspection(
    val state: ProfileState,
    val damaged: Boolean,
    val readable: Boolean,
    val canRollback: Boolean,
    val copySaved: Boolean,
)

/**
 * Ключ-значение без Android: EncryptedSharedPreferences в приложении,
 * карта в unit-тестах. Пароли остаются только в этой реализации хранилища.
 */
internal interface ProfileBlobStore {
    fun get(key: String): String?
    fun commit(updates: Map<String, String?>): Boolean
    fun clear(): Boolean
}

/**
 * Запись списка профилей с резервной копией предыдущего состояния.
 *
 * Перед каждой перезаписью [KEY_STATE] предыдущая сырая строка кладётся
 * в [KEY_BACKUP] тем же commit. Повреждённое состояние обычной записью
 * не трогаем: выход только через явные действия пользователя.
 */
internal class ProfileVault(
    private val blobs: ProfileBlobStore,
) {
    fun inspect(): ProfileInspection {
        val raw = blobs.get(KEY_STATE)
        var decoded = ProfileCodec.decodeDetailed(raw)
        // Здоровый старый формат переписываем в текущую версию. Повторный
        // запуск увидит уже VERSION и ничего не запишет.
        if (!decoded.damaged && raw != null && decoded.version < ProfileCodec.VERSION) {
            migrateHealthy(raw, decoded.state)
            decoded = ProfileCodec.decodeDetailed(blobs.get(KEY_STATE))
        }
        return inspectionOf(decoded)
    }

    /** null — хранилище не читается или данные повреждены; писать нельзя. */
    fun loadHealthy(): ProfileState? {
        val inspection = inspect()
        if (!inspection.readable || inspection.damaged) return null
        return inspection.state
    }

    fun write(state: ProfileState): Boolean {
        val raw = blobs.get(KEY_STATE)
        if (ProfileCodec.decodeDetailed(raw).damaged) return false
        return writeReplacing(state, previousRaw = raw)
    }

    /**
     * Кладёт текущую сырую запись в [KEY_RESCUE], не меняя [KEY_STATE].
     * Повторный вызов безопасен: копия просто перезаписывается тем же текстом.
     */
    fun saveCopy(): Boolean {
        val raw = blobs.get(KEY_STATE) ?: return false
        if (!ProfileCodec.decodeDetailed(raw).damaged) return false
        // Первая спасательная копия важнее повторной: её нельзя затереть
        // уже изменённой повреждённой строкой.
        val existing = blobs.get(KEY_RESCUE)?.takeIf { it.isNotBlank() }
        if (existing != null) return true
        return blobs.commit(mapOf(KEY_RESCUE to raw))
    }

    /**
     * Явное решение пользователя: оставить уцелевших и снять блокировку записи.
     * Исходная повреждённая строка сначала копируется в rescue и backup.
     */
    fun continueWithoutDamaged(): ProfileState? {
        val raw = blobs.get(KEY_STATE) ?: return null
        val decoded = ProfileCodec.decodeDetailed(raw)
        if (!decoded.damaged) return decoded.state
        // Ноль уцелевших — не пустой валидный список: иначе повреждённый
        // main затирается, и восстановление выглядит как первый запуск.
        if (decoded.state.profiles.isEmpty()) return null
        if (!preserveRescue(raw)) return null
        if (!writeReplacing(decoded.state, previousRaw = raw)) return null
        return decoded.state
    }

    /** Явный сброс повреждённого списка. Сырая копия остаётся в rescue. */
    fun resetDamaged(): Boolean {
        val raw = blobs.get(KEY_STATE) ?: return false
        if (!ProfileCodec.decodeDetailed(raw).damaged) return false
        if (!preserveRescue(raw)) return false
        return writeReplacing(ProfileState(), previousRaw = raw)
    }

    /**
     * Возвращает сырую строку из backup, иначе из rescue. Текущее повреждённое
     * значение перед этим сохраняется в rescue, чтобы откат сам ничего не стёр.
     */
    fun rollback(): ProfileInspection? {
        val backup = blobs.get(KEY_BACKUP)?.takeIf { it.isNotBlank() }
        val rescue = blobs.get(KEY_RESCUE)?.takeIf { it.isNotBlank() }
        val candidate = listOfNotNull(backup, rescue).firstOrNull { raw ->
            ru.vidikon.lk.rollbackCandidateHealthy(raw)
        } ?: return null
        val current = blobs.get(KEY_STATE)
        val updates = linkedMapOf<String, String?>(KEY_STATE to candidate)
        if (!current.isNullOrBlank() && current != candidate) {
            updates[KEY_BACKUP] = current
            if (ProfileCodec.decodeDetailed(current).damaged && rescue == null) {
                updates[KEY_RESCUE] = current
            }
        }
        if (!blobs.commit(updates)) return null
        return inspect()
    }

    fun clear(): Boolean = blobs.clear()

    fun rawState(): String? = blobs.get(KEY_STATE)

    fun rawBackup(): String? = blobs.get(KEY_BACKUP)

    fun rawRescue(): String? = blobs.get(KEY_RESCUE)

    private fun inspectionOf(decoded: ProfileDecode): ProfileInspection {
        val backup = blobs.get(KEY_BACKUP)
        val rescue = blobs.get(KEY_RESCUE)
        return ProfileInspection(
            state = decoded.state,
            damaged = decoded.damaged,
            readable = true,
            canRollback = listOfNotNull(
                backup?.takeIf { it.isNotBlank() },
                rescue?.takeIf { it.isNotBlank() },
            ).any { ru.vidikon.lk.rollbackCandidateHealthy(it) },
            copySaved = !rescue.isNullOrBlank(),
        )
    }

    private fun migrateHealthy(raw: String, state: ProfileState): Boolean =
        blobs.commit(
            mapOf(
                KEY_BACKUP to raw,
                KEY_STATE to ProfileCodec.encode(state),
            ),
        )

    private fun preserveRescue(raw: String): Boolean {
        val existing = blobs.get(KEY_RESCUE)?.takeIf { it.isNotBlank() }
        if (existing != null) return true
        return blobs.commit(mapOf(KEY_RESCUE to raw))
    }

    private fun writeReplacing(state: ProfileState, previousRaw: String?): Boolean {
        val updates = linkedMapOf<String, String?>(
            KEY_STATE to ProfileCodec.encode(state),
        )
        if (!previousRaw.isNullOrBlank()) {
            updates[KEY_BACKUP] = previousRaw
        }
        return blobs.commit(updates)
    }

    companion object {
        const val KEY_STATE = "state"
        const val KEY_BACKUP = "state_backup"
        const val KEY_RESCUE = "state_rescue"
    }
}
