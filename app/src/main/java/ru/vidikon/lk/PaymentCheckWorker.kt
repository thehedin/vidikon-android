package ru.vidikon.lk

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.vidikon.lk.data.CredentialStore
import ru.vidikon.lk.data.LEGACY_PROFILE_ID
import ru.vidikon.lk.data.LoginResult
import ru.vidikon.lk.data.NotificationStateStore
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileStore
import ru.vidikon.lk.data.VidikonRepository
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Резервная разовая проверка «дошла ли оплата из приложения до кабинета».
 * Сейчас зачисление отслеживают опрос открытого экрана результата (раз
 * в 10 секунд) и тихая проверка при возвращении в приложение; воркер
 * остаётся запасным каналом и по расписанию не запускается.
 */
class PaymentCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Каналы могли не создаться, если воркер запустился до первого
        // открытия приложения.
        AppNotifications.createChannels(applicationContext)
        // Demo не ходит в кабинет и не ставит фоновые проверки.
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return@withContext Result.success()
        // Полный выход уже начался: кабинет и уведомления не трогаем.
        if (WipeState.isPending(applicationContext)) return@withContext Result.success()
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
            return@withContext Result.success()
        }
        // Так же, как в VidikonSyncWorker: при выключенном master не входим
        // в кабинет и не ставим повторные проверки.
        if (!NotificationStateStore(applicationContext).preferences().master) {
            return@withContext Result.success()
        }
        val step = inputData.getInt(KEY_STEP, 0)
        val stillPending = checkPendingPayments()
        if (stillPending && step + 1 < CHECK_DELAYS_MINUTES.size) {
            schedule(applicationContext, step + 1)
        }
        // Если ступени кончились, а заявка ещё висит, её закроет ступень,
        // следующая за сроком жизни (последняя ступень заходит за 72 часа),
        // либо следующая оплата того же абонента.
        Result.success()
    }

    /** Проверяет заявки всех абонентов; true — остались незакрытые. */
    private suspend fun checkPendingPayments(): Boolean {
        val profileStore = ProfileStore(applicationContext)
        val profiles = profileStore.state().profiles
        val targets = buildList {
            profiles.forEach { add(it.id to (it.login to it.password)) }
            if (profiles.isEmpty()) {
                CredentialStore(applicationContext).load()?.let { add(LEGACY_PROFILE_ID to it) }
            }
        }
        val preferences = NotificationStateStore(applicationContext).preferences()
        var stillPending = false
        for ((profileId, credentials) in targets) {
            // Выход мог начаться во время проверки предыдущего абонента.
            if (WipeState.isPending(applicationContext)) return stillPending
            val state = NotificationStateStore(applicationContext, profileId)
            val startedAt = synchronized(notificationStateLock) { state.pendingPaymentStartedAt }
            if (startedAt == 0L) continue
            val now = System.currentTimeMillis()
            if (pendingPaymentExpired(startedAt, now)) {
                // Срок истёк: шлюз, скорее всего, покинули без оплаты. Заявку
                // гасим тихо: если деньги всё же дойдут, общее уведомление
                // «новый платёж» покажет их (при включённой категории).
                synchronized(notificationStateLock) {
                    if (!WipeState.isPending(applicationContext) &&
                        state.pendingPaymentStartedAt == startedAt
                    ) {
                        state.pendingPaymentSum = null
                        state.pendingPaymentStartedAt = 0L
                    }
                }
                continue
            }
            // Абонента могли удалить после чтения списка профилей.
            if (profileId != LEGACY_PROFILE_ID &&
                profileStore.state().profiles.none { it.id == profileId }
            ) {
                continue
            }
            if (profileId == LEGACY_PROFILE_ID &&
                CredentialStore(applicationContext).load() == null
            ) {
                continue
            }
            val repository = VidikonRepository()
            try {
                when (repository.login(credentials.first, credentials.second)) {
                    is LoginResult.Success -> {
                        val payments = attemptOrNull { repository.payments() }?.items
                        if (payments == null) {
                            stillPending = true
                            continue
                        }
                        if (pendingPaymentExpired(startedAt, System.currentTimeMillis())) {
                            synchronized(notificationStateLock) {
                                if (!WipeState.isPending(applicationContext) &&
                                    state.pendingPaymentStartedAt == startedAt
                                ) {
                                    state.pendingPaymentSum = null
                                    state.pendingPaymentStartedAt = 0L
                                }
                            }
                            continue
                        }
                        val match = synchronized(notificationStateLock) {
                            if (WipeState.isPending(applicationContext)) return stillPending
                            matchPendingPayment(
                                payments = payments,
                                seenKeys = state.seenPaymentKeys,
                                startedAt = startedAt,
                                expectedSum = state.pendingPaymentSum,
                            )
                        }
                        if (match != null) {
                            // Проверка профиля и показ идут под тем же lock, что и
                            // wipe/удаление: иначе уведомление удалённого абонента
                            // могло появиться после cancelProfile.
                            val shown = synchronized(notificationStateLock) {
                                if (WipeState.isPending(applicationContext) ||
                                    (profileId != LEGACY_PROFILE_ID &&
                                        profileStore.state().profiles.none { it.id == profileId })
                                ) {
                                    return stillPending
                                }
                                // Уведомление — ответ на действие самого пользователя:
                                // категория «Новые платежи» на него не влияет.
                                if (!preferences.master) {
                                    true
                                } else {
                                    val profile = if (profileId == LEGACY_PROFILE_ID) {
                                        null
                                    } else {
                                        profileStore.state().profiles.firstOrNull { it.id == profileId }
                                    }
                                    AppNotifications.showPaymentCredited(
                                        context = applicationContext,
                                        profileId = profileId,
                                        contract = profile?.contract ?: credentials.first,
                                        address = profile?.address,
                                        amount = parseMoney(match.amount),
                                    )
                                }
                            }
                            if (!shown) {
                                stillPending = true
                                continue
                            }
                            // Снимок для списка профилей: зачисление меняет баланс.
                            if (profileId != LEGACY_PROFILE_ID) {
                                attemptOrNull { repository.dashboard() }?.let { dashboard ->
                                    profileStore.updateSnapshot(
                                        id = profileId,
                                        balance = dashboard.balance.balance,
                                        currency = dashboard.balance.currency,
                                    )
                                }
                            }
                            // Заявку гасим только после показа уведомления:
                            // падение между этими шагами не должно терять
                            // сообщение о зачислении (повтор заменит то же
                            // уведомление, а не создаст второе).
                            synchronized(notificationStateLock) {
                                if (!WipeState.isPending(applicationContext) &&
                                    state.pendingPaymentStartedAt == startedAt
                                ) {
                                    state.seenPaymentKeys = seenKeysAfterShownPayment(
                                        state.seenPaymentKeys,
                                        match,
                                        MAX_SEEN_PAYMENT_KEYS,
                                    )
                                    state.pendingPaymentSum = null
                                    state.pendingPaymentStartedAt = 0L
                                }
                            }
                        } else {
                            stillPending = true
                        }
                    }

                    is LoginResult.Failure,
                    is LoginResult.PasswordChangeRequired,
                    -> stillPending = true
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Сеть или кабинет недоступны — следующая ступень повторит.
                stillPending = true
            }
        }
        return stillPending
    }

    companion object {
        private const val WORK_NAME = "vidikon_payment_check"
        private const val KEY_STEP = "step"

        /**
         * Ступени проверки после закрытия окна оплаты: чаще всего зачисление
         * приходит в первые минуты, дальше реже. Последняя ступень заходит
         * за срок жизни заявки и закрывает её.
         */
        private val CHECK_DELAYS_MINUTES = intArrayOf(5, 15, 30, 60, 120, 240, 480, 1440, 4320)

        /** Общий lock пары start/cancel: иначе старт после отмены переживёт выход. */
        private val scheduleLock = Any()

        /** Останавливает проверку (полный выход): заявки всё равно стираются. */
        fun cancel(context: Context) {
            synchronized(scheduleLock) {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
            }
        }

        /** Запускает первую ступень (или перезапускает цепочку). */
        fun start(context: Context) {
            schedule(context, 0)
        }

        private fun schedule(context: Context, step: Int) {
            if (WipeState.isPending(context) || ru.vidikon.lk.demo.DemoMode.isEnabled) return
            val request = OneTimeWorkRequestBuilder<PaymentCheckWorker>()
                .setInitialDelay(CHECK_DELAYS_MINUTES[step].toLong(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setInputData(workDataOf(KEY_STEP to step))
                .build()
            synchronized(scheduleLock) {
                // Повторная проверка под lock: cancel мог пройти после первой.
                if (WipeState.isPending(context)) return
                if (ru.vidikon.lk.demo.DemoMode.isEnabled) return
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
            }
        }
    }
}

/**
 * Находит в истории платёж, закрывающий заявку: запись, которой ещё не было
 * в увиденных, с не отменённым статусом и датой не раньше отправки на шлюз.
 * Сумма может отличаться — на странице шлюза её можно изменить, поэтому при
 * равных днях предпочитаем совпадение суммы, а не произвольную запись.
 */
internal fun matchPendingPayment(
    payments: List<Payment>,
    seenKeys: Set<String>,
    startedAt: Long,
    expectedSum: String? = null,
): Payment? {
    val calendar = cabinetCalendar()
    calendar.timeInMillis = startedAt
    val attemptDay = calendar.get(Calendar.YEAR) * 10_000 +
        (calendar.get(Calendar.MONTH) + 1) * 100 +
        calendar.get(Calendar.DAY_OF_MONTH)
    val expectedAmount = parseMoney(expectedSum) ?: parseUserMoney(expectedSum)
    val candidates = payments
        .mapNotNull { payment -> paymentKey(payment)?.let { it to payment } }
        .distinctBy { it.first }
        .filter { (key, payment) ->
            // Нечитаемая дата не доказывает зачисление после отправки на
            // шлюз: такую запись тихо покажет общее уведомление о платеже.
            val day = paymentDayNumber(payment)
            key !in seenKeys && day != 0 && day >= attemptDay &&
                paymentIsCredited(payment.status)
        }
    val pool = if (expectedAmount == null) {
        candidates
    } else {
        val exact = candidates.filter { (_, payment) ->
            val amount = parseMoney(payment.amount) ?: parseUserMoney(payment.amount)
            amount != null && kotlin.math.abs(amount - expectedAmount) < 0.005
        }
        when {
            exact.isNotEmpty() -> exact
            // Сумму можно изменить на шлюзе: единственный новый платёж
            // закрывает заявку. Несколько чужих сумм того же дня — нет.
            candidates.size == 1 -> candidates
            else -> emptyList()
        }
    }
    return pool.minWithOrNull(
        compareBy<Pair<String, Payment>> { paymentDayNumber(it.second) }
            .thenBy { it.second.paymentId?.trim()?.toLongOrNull() ?: Long.MAX_VALUE },
    )?.second
}

/**
 * Ключ платежа, который закрыл бы открытую заявку. Пока заявка жива,
 * периодическая проверка не должна помечать этот ключ увиденным.
 */
internal fun holdPendingPaymentKey(
    payments: List<Payment>,
    seenKeys: Set<String>,
    startedAt: Long,
    expectedSum: String? = null,
    now: Long = System.currentTimeMillis(),
): String? {
    if (startedAt == 0L) return null
    if (!holdPendingPaymentActive(startedAt, now)) return null
    matchPendingPayment(payments, seenKeys, startedAt, expectedSum)
        ?.let { paymentKey(it) }
        ?.let { return it }
    // Пока статус «обработка», ключ нельзя писать в seen: иначе после
    // зачисления сопоставление уже не найдёт ту же запись.
    return pendingHoldCandidate(payments, seenKeys, startedAt, expectedSum)
        ?.let { paymentKey(it) }
}

/** Кандидат заявки, который ещё не зачислен, но уже есть в истории. */
internal fun pendingHoldCandidate(
    payments: List<Payment>,
    seenKeys: Set<String>,
    startedAt: Long,
    expectedSum: String? = null,
): Payment? {
    val calendar = cabinetCalendar()
    calendar.timeInMillis = startedAt
    val attemptDay = calendar.get(Calendar.YEAR) * 10_000 +
        (calendar.get(Calendar.MONTH) + 1) * 100 +
        calendar.get(Calendar.DAY_OF_MONTH)
    val expectedAmount = parseMoney(expectedSum) ?: parseUserMoney(expectedSum)
    val candidates = payments
        .mapNotNull { payment -> paymentKey(payment)?.let { it to payment } }
        .distinctBy { it.first }
        .filter { (key, payment) ->
            val day = paymentDayNumber(payment)
            key !in seenKeys && day != 0 && day >= attemptDay &&
                !paymentIsRejected(payment.status)
        }
    val pool = if (expectedAmount == null) {
        candidates
    } else {
        val exact = candidates.filter { (_, payment) ->
            val amount = parseMoney(payment.amount) ?: parseUserMoney(payment.amount)
            amount != null && kotlin.math.abs(amount - expectedAmount) < 0.005
        }
        when {
            exact.isNotEmpty() -> exact
            candidates.size == 1 -> candidates
            else -> emptyList()
        }
    }
    return pool.minWithOrNull(
        compareBy<Pair<String, Payment>> { paymentDayNumber(it.second) }
            .thenBy { it.second.paymentId?.trim()?.toLongOrNull() ?: Long.MAX_VALUE },
    )?.second
}

internal fun pendingPaymentExpired(startedAt: Long, now: Long, ttlMs: Long = PAYMENT_PENDING_TTL_MS): Boolean =
    startedAt != 0L && now - startedAt >= ttlMs

/** Текущая история в том же окне, что и лимит seen. */
internal fun paymentHistoryWindow(
    known: List<String>,
    limit: Int = MAX_SEEN_PAYMENT_KEYS,
): List<String> = known.distinct().take(limit)

/** Слияние seen без ключа открытой заявки. */
internal fun mergeSeenPaymentKeys(
    known: List<String>,
    seen: Set<String>,
    holdKey: String?,
    limit: Int = MAX_SEEN_PAYMENT_KEYS,
): Set<String> {
    // Кандидатов берём из того же окна, что и лимит seen: иначе ключ
    // за пределами 500 снова выглядит новым. Ключи текущей истории
    // не выкидываем, даже если старый хвост seen уже заполнен.
    val window = paymentHistoryWindow(known, limit)
    val windowSet = window.toSet()
    val keptSeen = window.filter { it in seen }
    val fresh = window.filter { it !in seen }
    val rest = seen.filter { it !in windowSet }.sorted()
    val merged = (keptSeen + fresh + rest).distinct().take(limit).toSet()
    return if (holdKey != null) merged - holdKey else merged
}

/**
 * Заявку закрывает только известный статус зачисления. Пустой статус
 * (переименованная колонка) и неизвестная формулировка заявку не закрывают.
 */
internal fun paymentIsCredited(status: String?): Boolean {
    val value = status?.trim()?.lowercase().orEmpty()
    // Пустой статус — колонка переименована или кабинет не отдал состояние.
    // Неизвестное значение не закрывает заявку: лучше подождать явный статус,
    // чем принять чужую или ещё не проведённую запись за зачисление.
    if (value.isEmpty()) return false
    if (listOf(
            "отклон", "отмен", "ошиб", "неуспеш", "не оплачен", "не зачислен",
            "не принят", "не выполнен", "не провед",
            "возврат", "отказ", "ожида", "обработ",
        ).any { value.contains(it) }
    ) {
        return false
    }
    // Закрываем заявку только по известным формулировкам кабинета.
    return listOf("принят", "выполнен", "зачисл", "провед", "оплачен").any { value.contains(it) }
}

/** Отказ кабинета: такую запись нельзя держать как кандидата заявки. */
internal fun paymentIsRejected(status: String?): Boolean {
    val value = status?.trim()?.lowercase().orEmpty()
    if (value.isEmpty()) return false
    return listOf(
        "отклон", "отмен", "ошиб", "неуспеш", "не оплачен", "не зачислен",
        "не принят", "не выполнен", "не провед",
        "возврат", "отказ",
    ).any { value.contains(it) }
}
