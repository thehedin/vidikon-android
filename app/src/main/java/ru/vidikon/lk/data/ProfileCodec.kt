package ru.vidikon.lk.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Сериализация списка профилей. Отдельный объект без Android-зависимостей,
 * чтобы формат можно было проверять обычными unit-тестами.
 *
 * Формат версионирован: при будущих изменениях старые данные должны
 * читаться или аккуратно отбрасываться, но не ронять приложение.
 */
object ProfileCodec {
    private const val VERSION = 1
    private val gson = Gson()

    fun encode(state: ProfileState): String {
        val safe = ProfileRules.sanitize(state.profiles, state.activeId)
        val wire = WireState(
            version = VERSION,
            activeId = safe.activeId,
            profiles = safe.profiles.map { profile ->
                WireProfile(
                    id = profile.id,
                    login = profile.login,
                    password = profile.password,
                    contract = profile.contract,
                    address = profile.address,
                    phone = profile.phone,
                    fio = profile.fio,
                    balance = profile.balance,
                    currency = profile.currency,
                    updatedAt = profile.updatedAt,
                )
            },
        )
        return gson.toJson(wire)
    }

    /** Битые или чужие данные превращаются в пустой список, а не в исключение. */
    fun decode(raw: String?): ProfileState = decodeOrNull(raw) ?: ProfileState()

    /**
     * Как [decode], но отличает «данных ещё нет» от «данные есть, но
     * повреждены»: во втором случае возвращает null. Хранилище должно
     * отказаться от записи поверх нечитаемого состояния, иначе один сбой
     * чтения затрёт реальные профили пустым списком.
     */
    fun decodeOrNull(raw: String?): ProfileState? {
        if (raw.isNullOrBlank()) return ProfileState()
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() as? JsonObject
            ?: return null
        // Запись из более новой версии приложения читать нельзя: неизвестные
        // поля потерялись бы при первой же перезаписи. Невалидная версия
        // тоже не доказывает совместимость; отсутствие поля — легаси-формат.
        val versionElement = root.get("version")
        if (versionElement != null && !versionElement.isJsonNull) {
            val version = runCatching { versionElement.asInt }.getOrNull()
            if (version == null || version <= 0 || version > VERSION) return null
        }
        // Разбираем массив поэлементно: один повреждённый профиль не должен
        // обнулять весь список сохранённых абонентов.
        val array = runCatching { root.getAsJsonArray("profiles") }.getOrNull()
            ?: return null
        val profiles = array.mapNotNull { element ->
            runCatching { parseProfile(element.asJsonObject) }.getOrNull()
        }
        // Записи есть, но не распознана ни одна — данные повреждены, а не
        // «пусто»: иначе первая же запись затёрла бы файл потерянными абонентами.
        if (array.size() > 0 && profiles.isEmpty()) return null
        val activeId = runCatching {
            root.get("activeId")?.takeIf { !it.isJsonNull }?.asString?.trim()
        }.getOrNull()
        return ProfileRules.sanitize(profiles, activeId)
    }

    private fun parseProfile(json: JsonObject): Profile? {
        val id = json.string("id").orEmpty()
        val login = json.string("login").orEmpty()
        // Пароль не тримим: пробелы могут быть его частью.
        val password = json.rawString("password").orEmpty()
        if (id.isEmpty() || login.isEmpty() || password.isEmpty()) return null
        return Profile(
            id = id,
            login = login,
            password = password,
            contract = clean(json.string("contract")),
            address = clean(json.string("address")),
            phone = clean(json.string("phone")),
            fio = clean(json.string("fio")),
            balance = clean(json.string("balance")),
            currency = clean(json.string("currency")),
            updatedAt = json.long("updatedAt") ?: 0L,
        )
    }

    private fun JsonObject.string(name: String): String? =
        rawString(name)?.trim()

    private fun JsonObject.rawString(name: String): String? =
        runCatching { get(name)?.takeIf { !it.isJsonNull }?.asString }.getOrNull()

    private fun JsonObject.long(name: String): Long? =
        runCatching { get(name)?.takeIf { !it.isJsonNull }?.asLong }.getOrNull()

    private fun clean(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    // Поля намеренно nullable: Gson не гарантирует наличие ключей в старых записях.
    private data class WireState(
        val version: Int? = null,
        val activeId: String? = null,
        val profiles: List<WireProfile?>? = null,
    )

    private data class WireProfile(
        val id: String? = null,
        val login: String? = null,
        val password: String? = null,
        val contract: String? = null,
        val address: String? = null,
        val phone: String? = null,
        val fio: String? = null,
        val balance: String? = null,
        val currency: String? = null,
        val updatedAt: Long? = null,
    )
}
