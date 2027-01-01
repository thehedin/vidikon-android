package ru.vidikon.lk.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit

/** Категории локальных уведомлений, которые пользователь может отключить. */
data class NotificationPreferences(
    val master: Boolean = true,
    val news: Boolean = true,
    val balance: Boolean = true,
    val payments: Boolean = false,
)

/**
 * Локальное «последнее увиденное» состояние для фоновых уведомлений.
 * Здесь нет персональных данных — только ключи последних записей и время,
 * поэтому достаточно обычных SharedPreferences.
 */
class NotificationStateStore(
    context: Context,
    /** Профиль для состояния баланса/платежей; null — общее состояние (новости). */
    private val profileId: String? = null,
) {

    private val prefs = context.applicationContext.getSharedPreferences(
        FILE_NAME,
        Context.MODE_PRIVATE,
    )

    init {
        if (profileId != null) {
            // Тот же замок, что у wipe и записи seen: миграция в конструкторе
            // иначе пересекалась с очисткой и параллельным store другого абонента.
            synchronized(ru.vidikon.lk.notificationStateLock) {
                migrateLegacyState()
            }
        }
    }

    /** Ключи платежей и баланса у каждого абонента свои, новости общие. */
    private fun scoped(base: String): String =
        profileId?.let { "$base@$it" } ?: base

    /** Системный запрос показываем один раз: после отказа не дёргаем пользователя снова. */
    var batteryRequestShown: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_REQUEST_SHOWN, false)
        set(value) = prefs.edit { putBoolean(KEY_BATTERY_REQUEST_SHOWN, value) }

    /** Стартовый запрос разрешений показываем один раз при первой установке. */
    var permissionRequestShown: Boolean
        get() = prefs.getBoolean(KEY_PERMISSION_REQUEST_SHOWN, false)
        set(value) = prefs.edit { putBoolean(KEY_PERMISSION_REQUEST_SHOWN, value) }

    /** Ключ последнего показанного поста: запасной путь для ответа ВК без id. */
    var lastPostKey: String?
        get() = prefs.getString(KEY_POST, null)
        set(value) = prefs.edit { putString(KEY_POST, value) }

    /**
     * id самого свежего показанного поста. По нему находим все записи, появившиеся
     * с прошлой проверки, а не только последнюю.
     */
    var lastPostId: Int
        get() {
            val saved = prefs.getInt(KEY_POST_ID, 0)
            if (saved != 0) return saved
            // Миграция со старого формата «id|дата»: без неё после обновления
            // пришлось бы заново показывать уже увиденные посты.
            return prefs.getString(KEY_POST, null)
                ?.substringBefore('|')
                ?.toIntOrNull()
                ?: 0
        }
        set(value) = prefs.edit { putInt(KEY_POST_ID, value) }

    /**
     * Ключи уже показанных платежей. Несколько оплат подряд могут прийти между
     * проверками, поэтому храним набор, а не только последний ключ.
     */
    var seenPaymentKeys: Set<String>
        get() = prefs.getStringSet(scoped(KEY_SEEN_PAYMENTS), emptySet()) ?: emptySet()
        set(value) = prefs.edit { putStringSet(scoped(KEY_SEEN_PAYMENTS), value) }

    /** Время последней проверки платежей, чтобы не опрашивать кабинет чаще раза в 6 часов. */
    var lastPaymentCheckAt: Long
        get() = prefs.getLong(scoped(KEY_LAST_PAYMENT_CHECK), 0L)
        set(value) = prefs.edit { putLong(scoped(KEY_LAST_PAYMENT_CHECK), value) }

    /** Время последней проверки баланса, чтобы не опрашивать кабинет чаще раза в 6 часов. */
    var lastBalanceCheckAt: Long
        get() = prefs.getLong(scoped(KEY_LAST_BALANCE_CHECK), 0L)
        set(value) = prefs.edit { putLong(scoped(KEY_LAST_BALANCE_CHECK), value) }

    /** Месяц успешной проверки блокировки по балансу 1-го числа. */
    var balanceBlockNoticeCheckedCycle: String?
        get() = prefs.getString(scoped(KEY_BALANCE_BLOCK_NOTICE_CHECKED), null)
        set(value) = prefs.edit {
            if (value == null) {
                remove(scoped(KEY_BALANCE_BLOCK_NOTICE_CHECKED))
            } else {
                putString(scoped(KEY_BALANCE_BLOCK_NOTICE_CHECKED), value)
            }
        }

    /** Месяц, в котором уже ушло уведомление о блокировке по балансу. */
    var balanceBlockNoticeSentCycle: String?
        get() = prefs.getString(scoped(KEY_BALANCE_BLOCK_NOTICE_SENT), null)
        set(value) = prefs.edit {
            if (value == null) {
                remove(scoped(KEY_BALANCE_BLOCK_NOTICE_SENT))
            } else {
                putString(scoped(KEY_BALANCE_BLOCK_NOTICE_SENT), value)
            }
        }

    /** Месяц, в котором уже было показано уведомление о недостатке средств. */
    var balanceNotifiedCycle: String?
        get() = prefs.getString(scoped(KEY_BALANCE_NOTIFIED_CYCLE), null)
        set(value) = prefs.edit {
            if (value == null) {
                remove(scoped(KEY_BALANCE_NOTIFIED_CYCLE))
            } else {
                putString(scoped(KEY_BALANCE_NOTIFIED_CYCLE), value)
            }
        }
    /** Метки «месяц|услуга», чтобы предупреждение повторялось не чаще раза в месяц. */
    var notifiedInsufficient: Set<String>
        get() = prefs.getStringSet(scoped(KEY_NOTIFIED_INSUFFICIENT), emptySet())
            ?: emptySet()
        set(value) = prefs.edit { putStringSet(scoped(KEY_NOTIFIED_INSUFFICIENT), value) }

    /**
     * Зафиксирована ли уже история платежей как «увиденная». Отдельный флаг
     * нужен, потому что пустая история тоже является зафиксированным состоянием:
     * первый появившийся платёж должен вызвать уведомление.
     */
    var paymentBaselineReady: Boolean
        get() = prefs.getBoolean(scoped(KEY_PAYMENT_BASELINE_READY), false)
        set(value) = prefs.edit {
            putBoolean(scoped(KEY_PAYMENT_BASELINE_READY), value)
        }

    /**
     * Заявка на оплату, ожидающая зачисления: сумма строки формы и время
     * отправки на шлюз. Живёт до зачисления (платёж появился в истории),
     * до истечения срока или до очистки при выходе.
     */
    var pendingPaymentSum: String?
        get() = prefs.getString(scoped(KEY_PENDING_PAYMENT_SUM), null)
        set(value) = prefs.edit {
            if (value == null) {
                remove(scoped(KEY_PENDING_PAYMENT_SUM))
            } else {
                putString(scoped(KEY_PENDING_PAYMENT_SUM), value)
            }
        }

    var pendingPaymentStartedAt: Long
        get() = prefs.getLong(scoped(KEY_PENDING_PAYMENT_STARTED_AT), 0L)
        set(value) = prefs.edit { putLong(scoped(KEY_PENDING_PAYMENT_STARTED_AT), value) }

    /** Версия расписания WorkManager, чтобы не сбрасывать таймер при обычном открытии. */
    var scheduleVersion: String?
        get() = prefs.getString(KEY_SCHEDULE_VERSION, null)
        set(value) = prefs.edit {
            if (value == null) {
                remove(KEY_SCHEDULE_VERSION)
            } else {
                putString(KEY_SCHEDULE_VERSION, value)
            }
        }
    fun preferences(): NotificationPreferences = NotificationPreferences(
        master = prefs.getBoolean(PREF_MASTER, true),
        news = prefs.getBoolean(PREF_NEWS, true),
        balance = prefs.getBoolean(PREF_BALANCE, true),
        payments = prefs.getBoolean(PREF_PAYMENTS, false),
    )

    fun savePreferences(value: NotificationPreferences) {
        prefs.edit {
            putBoolean(PREF_MASTER, value.master)
            putBoolean(PREF_NEWS, value.news)
            putBoolean(PREF_BALANCE, value.balance)
            putBoolean(PREF_PAYMENTS, value.payments)
        }
    }

    /** При выходе сбрасываем baseline, пользовательские настройки уведомлений
     *  и версию расписания (следующий запуск обновит WorkManager).
     *  Системный флаг запроса оптимизации батареи сохраняем. */
    @SuppressLint("UseKtx", "ApplySharedPref") // commit нужен, чтобы выход подтвердил очистку.
    fun clear(): Boolean {
        val keys = prefs.all.keys.filter {
            it != KEY_BATTERY_REQUEST_SHOWN && it != KEY_PERMISSION_REQUEST_SHOWN
        }
        return prefs.edit().apply {
            keys.forEach { remove(it) }
        }.commit()
    }

    /** Удаление состояния одного абонента при удалении профиля. */
    fun clearProfile(profileId: String) {
        val suffix = "@$profileId"
        val keys = prefs.all.keys.filter { it.endsWith(suffix) }
        prefs.edit {
            keys.forEach { remove(it) }
        }
    }

    /**
     * Переносит старое состояние в ключи профиля (см. [legacyMigrationPlan]).
     * Однократно на процесс: параллельные store разных абонентов иначе
     * утащили бы легаси-состояние каждый к себе.
     */
    @SuppressLint("UseKtx", "ApplySharedPref") // commit: флаг миграции только после записи на диск
    @Suppress("UNCHECKED_CAST") // строковые наборы записываются тем же типом, что прочитаны
    private fun migrateLegacyState() {
        val id = profileId ?: return
        synchronized(migrationLock) {
            if (migrationDone) return
            val plan = legacyMigrationPlan(prefs.all, id, LEGACY_GLOBAL_KEYS)
            if (plan == null) {
                migrationDone = true
                return
            }
            val committed = prefs.edit().apply {
                plan.writes.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Set<*> -> putStringSet(key, value as Set<String>)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Boolean -> putBoolean(key, value)
                        else -> Unit
                    }
                }
                plan.removals.forEach { remove(it) }
            }.commit()
            // Пока commit не удался, следующий store повторит перенос.
            if (notificationMigrationDoneAfterCommit(committed)) {
                migrationDone = true
            }
        }
    }

    companion object {
        /** Легаси-миграция выполняется один раз на процесс. */
        private val migrationLock = Any()
        private var migrationDone = false

        private const val FILE_NAME = "vidikon_notification_state"
        private const val KEY_POST = "last_post"
        const val KEY_POST_ID = "last_post_id"
        const val KEY_SEEN_PAYMENTS = "seen_payments"
        const val KEY_PAYMENT_BASELINE_READY = "payment_baseline_ready"
        const val KEY_NOTIFIED_INSUFFICIENT = "notified_insufficient"
        const val KEY_LAST_PAYMENT_CHECK = "last_payment_check_at"
        const val KEY_LAST_BALANCE_CHECK = "last_balance_check_at"
        const val KEY_BALANCE_NOTIFIED_CYCLE = "balance_notified_cycle"
        const val KEY_BALANCE_BLOCK_NOTICE_CHECKED = "balance_block_notice_checked"
        const val KEY_BALANCE_BLOCK_NOTICE_SENT = "balance_block_notice_sent"
        const val KEY_SCHEDULE_VERSION = "schedule_version"
        const val KEY_BATTERY_REQUEST_SHOWN = "battery_request_shown"
        const val KEY_PERMISSION_REQUEST_SHOWN = "permission_request_shown"
        const val KEY_PENDING_PAYMENT_SUM = "pending_payment_sum"
        const val KEY_PENDING_PAYMENT_STARTED_AT = "pending_payment_started_at"
        const val PREF_MASTER = "pref_master"
        const val PREF_NEWS = "pref_news"
        const val PREF_BALANCE = "pref_balance"
        const val PREF_PAYMENTS = "pref_payments"

        /** Глобальные ключи платежей/баланса версии без профилей. */
        internal val LEGACY_GLOBAL_KEYS = setOf(
            KEY_SEEN_PAYMENTS,
            KEY_PAYMENT_BASELINE_READY,
            KEY_NOTIFIED_INSUFFICIENT,
            KEY_LAST_PAYMENT_CHECK,
            KEY_LAST_BALANCE_CHECK,
            KEY_BALANCE_NOTIFIED_CYCLE,
        )
    }
}

/** Какие ключи миграция состояния должна записать и какие удалить. */
internal data class LegacyMigrationPlan(
    val writes: Map<String, Any>,
    val removals: Set<String>,
)

/** Идентификатор, под которым воркер хранит состояние абонента до миграции в профиль. */
internal const val LEGACY_PROFILE_ID = "legacy"

/**
 * Переносит оба старых слоя состояния одним проходом: запись воркера до
 * миграции в профиль («@legacy») и глобальное состояние версии без
 * профилей. По отдельности ранний выход одного прохода оставлял второй
 * слой на месте, и его позже забирал себе другой абонент.
 *
 * Чистая функция от снимка SharedPreferences, чтобы правила переноса можно
 * было проверить без Android.
 *
 * Возвращает null, если устаревших ключей нет.
 */
internal fun legacyMigrationPlan(
    snapshot: Map<String, Any?>,
    profileId: String,
    legacyGlobalKeys: Set<String>,
): LegacyMigrationPlan? {
    val legacySuffix = "@$LEGACY_PROFILE_ID"
    val targetSuffix = "@$profileId"
    // Базы, у которых остался хоть один устаревший источник.
    val bases = mutableSetOf<String>()
    snapshot.keys.forEach { key ->
        when {
            key.endsWith(legacySuffix) -> bases += key.removeSuffix(legacySuffix)
            !key.contains('@') && key in legacyGlobalKeys -> bases += key
        }
    }
    if (bases.isEmpty()) return null
    val writes = mutableMapOf<String, Any>()
    // Удаляются только ключи, которые действительно есть в хранилище.
    val removals = mutableSetOf<String>()
    bases.forEach { base ->
        val targetKey = "$base$targetSuffix"
        val legacyKey = "$base$legacySuffix"
        // Уже записанное состояние воркера новее любых источников.
        if (!snapshot.containsKey(targetKey)) {
            // «@legacy» писался позже глобального — он приоритетнее.
            when (val value = snapshot[legacyKey] ?: snapshot[base]) {
                is String -> writes[targetKey] = value
                is Set<*> -> writes[targetKey] = value.filterIsInstance<String>().toSet()
                is Int -> writes[targetKey] = value
                is Long -> writes[targetKey] = value
                is Boolean -> writes[targetKey] = value
                else -> Unit
            }
        }
        // Сам профиль «legacy» хранит состояние в тех же ключах «@legacy»:
        // для него это цель переноса, а не устаревший источник. Удаляются
        // только глобальные ключи, иначе воркер без профилей стирал
        // собственный baseline платежей и метки баланса при каждом запуске.
        if (legacySuffix != targetSuffix && snapshot.containsKey(legacyKey)) removals += legacyKey
        if (snapshot.containsKey(base)) removals += base
    }
    // Миграция могла свестись к нулю изменений — не пишем на диск зря.
    if (writes.isEmpty() && removals.isEmpty()) return null
    return LegacyMigrationPlan(writes, removals)
}

/** Миграцию считаем завершённой только после успешного commit. */
internal fun notificationMigrationDoneAfterCommit(committed: Boolean): Boolean = committed
