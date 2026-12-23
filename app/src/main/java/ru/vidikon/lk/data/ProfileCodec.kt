package ru.vidikon.lk.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Результат разбора сохранённого списка. [damaged] значит, что часть данных
 * потеряна или запись нельзя считать целой: UI обязан показать это пользователю,
 * а хранилище — не писать поверх, пока нет явного решения.
 */
data class ProfileDecode(
    val state: ProfileState,
    val damaged: Boolean,
    /** JSON нельзя разобрать целиком: битый текст, чужой корень, неизвестная версия. */
    val unreadable: Boolean = false,
    /** 0 — поля version не было (совсем старый формат). */
    val version: Int = 0,
)

/**
 * Сериализация списка профилей. Отдельный объект без Android-зависимостей,
 * чтобы формат можно было проверять обычными unit-тестами.
 *
 * Формат версионирован: при будущих изменениях старые данные должны
 * читаться или аккуратно отбрасываться, но не ронять приложение.
 */
object ProfileCodec {
    const val VERSION = 2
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

    /**
     * Уцелевшие профили без признака повреждения. Для хранилища и UI нужен
     * [decodeDetailed]: иначе частичная потеря снова станет молчаливой.
     */
    fun decode(raw: String?): ProfileState = decodeDetailed(raw).state

    /**
     * Как [decode], но отличает «данных ещё нет» от «данные повреждены»:
     * при любом повреждении, включая частичное, возвращает null. Хранилище
     * должно отказаться от записи поверх такого состояния.
     */
    fun decodeOrNull(raw: String?): ProfileState? {
        val decoded = decodeDetailed(raw)
        return if (decoded.damaged) null else decoded.state
    }

    /**
     * Разбор с сигналом о повреждении. Уцелевшие записи возвращаются даже
     * если соседние битые: список не обнуляется, но [ProfileDecode.damaged]
     * не даёт принять потерю за норму.
     */
    fun decodeDetailed(raw: String?): ProfileDecode {
        if (raw.isNullOrBlank()) {
            return ProfileDecode(ProfileState(), damaged = false, version = VERSION)
        }
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() as? JsonObject
            ?: return unreadable()
        // Запись из более новой версии приложения читать нельзя: неизвестные
        // поля потерялись бы при первой же перезаписи. Невалидная версия
        // тоже не доказывает совместимость; отсутствие поля — легаси-формат.
        val version = readVersion(root) ?: return unreadable()
        if (version > VERSION) return unreadable(version)
        val array = runCatching { root.getAsJsonArray("profiles") }.getOrNull()
            ?: return unreadable(version)
        var dropped = false
        val parsed = ArrayList<Profile>(array.size())
        for (element in array) {
            val profile = runCatching {
                val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@runCatching null
                parseProfile(obj)
            }.getOrNull()
            if (profile == null) {
                dropped = true
            } else {
                parsed += profile
            }
        }
        // Записи есть, но не распознана ни одна — данные повреждены целиком,
        // а не «пусто»: иначе экран выглядел бы как первый запуск.
        if (array.size() > 0 && parsed.isEmpty()) {
            return ProfileDecode(
                state = ProfileState(),
                damaged = true,
                unreadable = true,
                version = version,
            )
        }
        val activeId = runCatching {
            root.get("activeId")?.takeIf { !it.isJsonNull }?.asString?.trim()
        }.getOrNull()
        val sanitized = ProfileRules.sanitize(parsed, activeId)
        // Дубликат id/логина или обрезка по лимиту тоже потеря данных:
        // остальных оставляем, но молчать об этом нельзя.
        if (sanitized.profiles.size != parsed.size) dropped = true
        return ProfileDecode(
            state = sanitized,
            damaged = dropped,
            unreadable = false,
            version = version,
        )
    }

    private fun unreadable(version: Int = 0): ProfileDecode =
        ProfileDecode(
            state = ProfileState(),
            damaged = true,
            unreadable = true,
            version = version,
        )

    /** null — поле есть, но версию нельзя считать совместимой. */
    private fun readVersion(root: JsonObject): Int? {
        val versionElement = root.get("version")
        if (versionElement == null || versionElement.isJsonNull) return 0
        val version = runCatching { versionElement.asInt }.getOrNull() ?: return null
        if (version <= 0) return null
        return version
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
