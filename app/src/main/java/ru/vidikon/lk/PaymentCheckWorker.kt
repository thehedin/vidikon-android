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
 * Разовая проверка «дошла ли оплата из приложения до кабинета».
 * Запускается после закрытия окна оплаты и повторяет проверку по лестнице
 * задержек, пока заявка не закроется: зачисление найдено, срок истёк или
 * ступени кончились. Заявку хранит NotificationStateStore абонента.
 */
class PaymentCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Каналы могли не создаться, если воркер запустился до первого
        // открытия приложения.
        AppNotifications.createChannels(applicationContext)
        // Полный выход уже начался: кабинет и уведомления не трогаем.
        if (WipeState.isPending(applicationContext)) return@withContext Result.success()
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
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
            val startedAt = state.pendingPaymentStartedAt
            if (startedAt == 0L) continue
            val now = System.currentTimeMillis()
            if (now - startedAt >= PENDING_TTL_MS) {
                // Срок истёк: шлюз, скорее всего, покинули без оплаты. Заявку
                // гасим тихо: если деньги всё же дойдут, общее уведомление
                // «новый платёж» покажет их (при включённой категории).
                synchronized(notificationStateLock) {
                    state.pendingPaymentSum = null
                    state.pendingPaymentStartedAt = 0L
                }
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
                        val match = synchronized(notificationStateLock) {
                            if (WipeState.isPending(applicationContext)) return stillPending
                            val found = matchPendingPayment(
                                payments = payments,
                                seenKeys = state.seenPaymentKeys,
                                startedAt = startedAt,
                            )
                            if (found != null) {
                                // Платёж появился в истории: помечаем его увиденным
                                // для общего движка и гасим заявку.
                                val known = payments.mapNotNull { paymentKey(it) }
                                state.seenPaymentKeys =
                                    (known + state.seenPaymentKeys).distinct()
                                        .take(MAX_PAYMENT_KEYS_LIMIT)
                                        .toSet()
                                state.pendingPaymentSum = null
                                state.pendingPaymentStartedAt = 0L
                            }
                            found
                        }
                        if (match != null) {
                            // Уведомление — ответ на действие самого пользователя:
                            // категория «Новые платежи» на него не влияет.
                            if (preferences.master) {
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
                                    amount = parseMoney(match.amount) ?: 0.0,
                                )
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

        /** Срок жизни заявки: дольше платить обычно не зачисляют. */
        private const val PENDING_TTL_MS = 72L * 60 * 60 * 1000

        /** Лимит ключей платежей — как в VidikonSyncWorker. */
        private const val MAX_PAYMENT_KEYS_LIMIT = 500

        /** Останавливает проверку (полный выход): заявки всё равно стираются. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }

        /** Запускает первую ступень (или перезапускает цепочку). */
        fun start(context: Context) {
            schedule(context, 0)
        }

        private fun schedule(context: Context, step: Int) {
            if (WipeState.isPending(context)) return
            val request = OneTimeWorkRequestBuilder<PaymentCheckWorker>()
                .setInitialDelay(CHECK_DELAYS_MINUTES[step].toLong(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setInputData(workDataOf(KEY_STEP to step))
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}

/**
 * Находит в истории платёж, закрывающий заявку: первую запись, которой ещё
 * не было в увиденных и появившуюся не раньше отправки на шлюз. Сумма может
 * отличаться — на странице шлюза её можно изменить, поэтому сопоставляем
 * «самая старая новая запись ↔ самая старая заявка».
 */
internal fun matchPendingPayment(
    payments: List<Payment>,
    seenKeys: Set<String>,
    startedAt: Long,
): Payment? {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = startedAt
    val attemptDay = calendar.get(Calendar.YEAR) * 10_000 +
        (calendar.get(Calendar.MONTH) + 1) * 100 +
        calendar.get(Calendar.DAY_OF_MONTH)
    return payments
        .mapNotNull { payment -> paymentKey(payment)?.let { it to payment } }
        .distinctBy { it.first }
        .filter { (key, payment) ->
            key !in seenKeys &&
                (paymentDayNumber(payment) == 0 || paymentDayNumber(payment) >= attemptDay)
        }
        .minByOrNull { (_, payment) ->
            val day = paymentDayNumber(payment)
            if (day == 0) Int.MAX_VALUE else day
        }?.second
}
