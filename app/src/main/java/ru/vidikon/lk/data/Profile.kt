package ru.vidikon.lk.data

import java.util.Locale
import java.util.UUID

/**
 * Сохранённый абонент. Пароль нужен для автовхода и фоновой проверки,
 * поэтому весь список хранится только в зашифрованном виде.
 *
 * [id] — случайный стабильный ключ профиля. Он не содержит логина и уходит
 * в ключи уведомлений и в отложенный переход из уведомления.
 */
data class Profile(
    val id: String,
    val login: String,
    val password: String,
    val contract: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val fio: String? = null,
    val balance: String? = null,
    val currency: String? = null,
    val updatedAt: Long = 0L,
) {
    /** Пароль не должен попадать в логи даже случайно. */
    override fun toString(): String =
        "Profile(id=$id, login=$login, contract=$contract, password=<hidden>)"
}

/** Список профилей и активный из них. Хранится одной зашифрованной записью. */
data class ProfileState(
    val profiles: List<Profile> = emptyList(),
    val activeId: String? = null,
) {
    val active: Profile?
        get() = profiles.firstOrNull { it.id == activeId }
}

/** Чистые правила, которые удобно проверять без Android. */
object ProfileRules {
    const val MAX_PROFILES = 10

    fun normalizeLogin(login: String): String = login.trim().lowercase(Locale.ROOT)

    fun newId(): String = UUID.randomUUID().toString()

    /** Приводит список в согласованный вид после чтения или изменения. */
    fun sanitize(profiles: List<Profile>, activeId: String?): ProfileState {
        val seenIds = HashSet<String>()
        val seenLogins = HashSet<String>()
        val result = ArrayList<Profile>(minOf(profiles.size, MAX_PROFILES))
        for (profile in profiles) {
            val id = profile.id.trim()
            val login = profile.login.trim()
            if (id.isEmpty() || login.isEmpty() || profile.password.isEmpty()) continue
            if (!seenIds.add(id)) continue
            if (!seenLogins.add(normalizeLogin(login))) continue
            result += profile.copy(id = id, login = login)
            if (result.size >= MAX_PROFILES) break
        }
        val active = activeId?.takeIf { id -> result.any { it.id == id } }
            ?: result.firstOrNull()?.id
        return ProfileState(result, active)
    }
}
