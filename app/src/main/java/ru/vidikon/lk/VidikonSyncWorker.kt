package ru.vidikon.lk

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.vidikon.lk.data.CredentialStore
import ru.vidikon.lk.data.Dashboard
import ru.vidikon.lk.data.LEGACY_PROFILE_ID
import ru.vidikon.lk.data.LoginResult
import ru.vidikon.lk.data.NotificationStateStore
import ru.vidikon.lk.data.NotificationPreferences
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.ProfileStore
import ru.vidikon.lk.data.VidikonRepository
import ru.vidikon.lk.data.VkPost
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Календарь кабинета: даты платежей и списаний московские, а не по поясу устройства. */
internal fun cabinetCalendar(): Calendar =
    Calendar.getInstance(TimeZone.getTimeZone("Europe/Moscow"))

/** Начало текущего месяца и сегодня в ISO кабинета, по московским суткам. */
internal fun cabinetMonthRange(calendar: Calendar = cabinetCalendar()): Pair<String, String> {
    val monthStartIso = String.format(
        Locale.ROOT,
        "%04d-%02d-01",
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
    )
    val todayIso = String.format(
        Locale.ROOT,
        "%04d-%02d-%02d",
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
    )
    return monthStartIso to todayIso
}

/** Ключ месяца кабинета из того же календаря, что и выборка платежей. */
internal fun cabinetMonthKey(calendar: Calendar): String = String.format(
    Locale.ROOT,
    "%04d-%02d",
    calendar.get(Calendar.YEAR),
    calendar.get(Calendar.MONTH) + 1,
)

/**
 * Раз в час входит в кабинет сохранёнными данными и сравнивает
 * новости/баланс/платежи с последним увиденным состоянием.
 */
class VidikonSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Каналы могли не создать, если воркер запустился до первого открытия
        // приложения, или пользователь удалил их в настройках Android.
        AppNotifications.createChannels(applicationContext)
        // Demo не ходит в кабинет и не ставит фоновые проверки.
        if (ru.vidikon.lk.demo.DemoMode.isEnabled) return@withContext Result.success()
        // Полный выход уже начался: не трогаем кабинет и уведомления, чтобы
        // не показать данные удаляемого абонента после очистки.
        if (WipeState.isPending(applicationContext)) return@withContext Result.success()
        val state = NotificationStateStore(applicationContext)
        val preferences = state.preferences()

        // Если уведомления отключены в системе или в приложении,
        // проверки и сетевые запросы не нужны.
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
            return@withContext Result.success()
        }
        if (!preferences.master) return@withContext Result.success()

        // Сохранённых абонентов читаем до новостей: после полного выхода
        // профилей нет, и воркер не должен показывать даже новости ВК.
        // Выход мог начаться, пока создавались каналы и читались настройки.
        if (WipeState.isPending(applicationContext)) return@withContext Result.success()
        val profileStore = ProfileStore(applicationContext)
        val profiles = profileStore.state().profiles
        // Совместимость до миграции старой одиночной записи.
        val legacy = if (profiles.isEmpty()) CredentialStore(applicationContext).load() else null
        if (profiles.isEmpty() && legacy == null) return@withContext Result.success()

        // Новости ВК публичные — проверяем их без входа в кабинет,
        // но только если пользователь не выключил эту категорию.
        if (preferences.news) {
            attemptOrNull { VidikonRepository().vkPosts() }?.let { checkPost(state, it) }
        }

        // Если уведомления о балансе/платежах отключены, вход в кабинет не нужен:
        // это экономит сеть и батарею. Новости ВК уже проверены выше.
        if (!preferences.balance && !preferences.payments) {
            return@withContext Result.success()
        }

        // Баланс и платежи проверяем по каждому сохранённому абоненту.
        if (profiles.isEmpty()) {
            val legacyCredentials = legacy ?: return@withContext Result.success()
            processProfile(
                profileId = LEGACY_PROFILE_ID,
                login = legacyCredentials.first,
                password = legacyCredentials.second,
                contract = null,
                address = null,
                preferences = preferences,
                profileStore = profileStore,
            )
            return@withContext Result.success()
        }

        profiles.forEach { profile ->
            // Выход мог начаться после проверки предыдущего абонента.
            if (WipeState.isPending(applicationContext)) return@withContext Result.success()
            // Сбой чтения состояния одного абонента не должен прерывать
            // проверку остальных.
            try {
                processProfile(
                    profileId = profile.id,
                    login = profile.login,
                    password = profile.password,
                    contract = profile.contract ?: profile.login,
                    address = profile.address,
                    preferences = preferences,
                    profileStore = profileStore,
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Следующий профиль проверим в этом же запуске.
            }
        }
        Result.success()
    }

    /**
     * Уведомление и запись состояния абонента выполняются только под общим
     * с полным выходом замком. Без него воркер успевал проверить профиль, а
     * показать уведомление или записать ключи — уже после очистки.
     */
    private inline fun publish(block: () -> Unit) {
        synchronized(notificationStateLock) {
            if (WipeState.isPending(applicationContext)) return
            block()
        }
    }

    /** Абонент ещё не удалён: обычный профиль есть в хранилище, legacy-пароль не стёрт. */
    private fun profileExists(profileId: String, profileStore: ProfileStore): Boolean =
        if (profileId != LEGACY_PROFILE_ID) {
            profileStore.state().profiles.any { it.id == profileId }
        } else {
            // Для legacy-профиля отсутствие пароля в хранилище тоже
            // означает, что абонент уже удалён (обычный выход или wipe).
            CredentialStore(applicationContext).load() != null
        }

    /**
     * Один абонент: вход, проверка баланса и платежей, снимок для списка.
     * Ошибка одного профиля не мешает остальным.
     */
    private suspend fun processProfile(
        profileId: String,
        login: String,
        password: String,
        contract: String?,
        address: String?,
        preferences: NotificationPreferences,
        profileStore: ProfileStore,
    ) {
        val state = NotificationStateStore(applicationContext, profileId)
        val now = System.currentTimeMillis()
        val calendar = cabinetCalendar()
        val currentMonthKey = String.format(
            Locale.ROOT,
            "%04d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
        )
        val balancePaused = state.balanceNotifiedCycle == currentMonthKey
        val runPayments = preferences.payments &&
            now - state.lastPaymentCheckAt >= PAYMENT_INTERVAL_MS
        // Баланс имеет смысл проверять только с 20-го числа: раньше списаний
        // по тарифу не будет, а лишние запросы нагружают кабинет.
        val runBalance = preferences.balance && !balancePaused &&
            calendar.get(Calendar.DAY_OF_MONTH) >= BALANCE_CHECK_DAY &&
            now - state.lastBalanceCheckAt >= BALANCE_INTERVAL_MS
        // 1-го числа отдельно смотрим, не заблокированы ли услуги по балансу.
        val runBlockNotice = shouldRunBalanceBlockNoticeCheck(
            dayOfMonth = calendar.get(Calendar.DAY_OF_MONTH),
            monthKey = currentMonthKey,
            checkedCycle = state.balanceBlockNoticeCheckedCycle,
            sentCycle = state.balanceBlockNoticeSentCycle,
            balanceNotificationsEnabled = preferences.balance,
        )

        // Если проверки для этого абонента не нужны — в кабинет не входим.
        if (!runPayments && !runBalance && !runBlockNotice) return
        // Профиль могли удалить, пока воркер читал список.
        if (!profileExists(profileId, profileStore)) return

        val repository = VidikonRepository()
        try {
            when (val result = repository.login(login, password)) {
                is LoginResult.Success -> {
                    val dashboard = if (runBalance || runBlockNotice) {
                        attemptOrNull { repository.dashboard() }
                    } else {
                        null
                    }
                    if (dashboard != null && profileId != LEGACY_PROFILE_ID) {
                        // Снимок для списка профилей: фоновой проверке он нужен
                        // не меньше, чем экрану «Баланс».
                        profileStore.updateSnapshot(
                            id = profileId,
                            balance = dashboard.balance.balance,
                            currency = dashboard.balance.currency,
                        )
                    }
                    // Платежи для уведомлений — общая история; для баланса —
                    // отдельная выборка текущего месяца.
                    val paymentItems = if (runPayments) {
                        attemptOrNull { repository.payments() }?.items
                    } else {
                        null
                    }
                    // Даты считаем после сети: запрос мог пересечь полночь
                    // или границу месяца.
                    val monthCalendar = cabinetCalendar()

                    // Пока шли сетевые запросы, профиль могли удалить или
                    // начать полный выход. Уведомление об удалённом абоненте
                    // показывать нельзя, даже если wipe уже завершился.
                    if (!profileExists(profileId, profileStore)) return

                    // Отметку времени ставим только при успешно полученных данных:
                    // иначе разовый сбой сети отложил бы следующую проверку на 6 часов.
                    if (runBalance) {
                        // Список услуг приходит отдельным запросом: если он не
                        // загрузился, проверку нельзя считать успешной.
                        // История платежей для этой проверки не нужна.
                        if (dashboard != null &&
                            dashboard.accounts.isNotEmpty() &&
                            parseMoney(dashboard.balance.balance) != null
                        ) {
                            publish {
                                // Профиль могли удалить после проверки выше.
                                if (profileExists(profileId, profileStore)) {
                                    checkBalance(
                                        state = state,
                                        dashboard = dashboard,
                                        profileId = profileId,
                                        contract = contract,
                                        address = address,
                                        calendar = monthCalendar,
                                    )
                                    state.lastBalanceCheckAt = System.currentTimeMillis()
                                }
                            }
                        }
                    }
                    if (runBlockNotice) {
                        if (dashboard != null && dashboard.accounts.isNotEmpty()) {
                            publish {
                                if (profileExists(profileId, profileStore)) {
                                    checkBalanceBlockNotice(
                                        state = state,
                                        dashboard = dashboard,
                                        profileId = profileId,
                                        monthKey = currentMonthKey,
                                    )
                                }
                            }
                        }
                    }
                    if (runPayments && paymentItems != null) {
                        publish {
                            if (profileExists(profileId, profileStore)) {
                                checkPayment(
                                    state = state,
                                    payments = paymentItems,
                                    profileId = profileId,
                                    contract = contract,
                                    address = address,
                                )
                                state.lastPaymentCheckAt = System.currentTimeMillis()
                            }
                        }
                    }
                }

                is LoginResult.Failure -> {
                    // Заведомо неверные данные частый повтор не исправит:
                    // откладываем следующую попытку на общий интервал.
                    if (isDefinitiveLoginFailure(result.message)) {
                        publish {
                            if (profileExists(profileId, profileStore)) {
                                postponeChecks(state, runPayments, runBalance)
                            }
                        }
                    }
                }

                is LoginResult.PasswordChangeRequired -> {
                    // Пока пароль не сменили, повтор входа бессмыслен.
                    publish {
                        if (profileExists(profileId, profileStore)) {
                            postponeChecks(state, runPayments, runBalance)
                        }
                    }
                }
            }
        } catch (exception: CancellationException) {
            // Система отменила работу (например, при выходе из приложения):
            // не выдаём это за сетевой сбой и не пишем состояние.
            throw exception
        } catch (exception: Exception) {
            // Сеть/кабинет временно недоступны — следующий цикл попробует сам.
        }
    }

    /**
     * Откладывает следующую проверку абонента на общий интервал: повторять
     * вход с заведомо неверным паролем каждый час бессмысленно.
     */
    private fun postponeChecks(state: NotificationStateStore, payments: Boolean, balance: Boolean) {
        val now = System.currentTimeMillis()
        if (payments) state.lastPaymentCheckAt = now
        if (balance) state.lastBalanceCheckAt = now
    }

    /**
     * 1-го числа: одно уведомление, только если услуги заблокированы по балансу.
     * Административная и добровольная блокировки пропускаются.
     */
    private fun checkBalanceBlockNotice(
        state: NotificationStateStore,
        dashboard: Dashboard,
        profileId: String,
        monthKey: String,
    ) {
        val plan = planBalanceBlockNotice(
            dayOfMonth = 1,
            monthKey = monthKey,
            sentCycle = state.balanceBlockNoticeSentCycle,
            balance = dashboard.balance.balance,
            accounts = dashboard.accounts,
        )
        if (plan.notify) {
            val amount = plan.amount ?: return
            if (!AppNotifications.showBalanceBlockNotice(
                    context = applicationContext,
                    profileId = profileId,
                    amount = amount,
                )
            ) {
                return
            }
            state.balanceBlockNoticeSentCycle = monthKey
        }
        if (plan.markChecked) {
            state.balanceBlockNoticeCheckedCycle = monthKey
        }
    }

    /** Есть ли хоть один абонент, для которого имеют смысл новости ВК. */
    private fun hasSubscribers(): Boolean =
        ProfileStore(applicationContext).state().profiles.isNotEmpty() ||
            CredentialStore(applicationContext).load() != null

    private fun checkPost(state: NotificationStateStore, posts: List<VkPost>) {
        // Полный выход мог завершиться после чтения профилей в doWork:
        // под замком уведомление и очистка состояния не пересекутся.
        publish {
            if (hasSubscribers()) checkPostLocked(state, posts)
        }
    }

    private fun checkPostLocked(state: NotificationStateStore, posts: List<VkPost>) {
        val newestId = posts.mapNotNull { it.id }.maxOrNull()
        // Записи без номера не видны сравнению по id и навсегда выпадали бы
        // из уведомлений: при любом «дырявом» ответе работаем целиком по
        // запасному ключу «id|дата».
        if (newestId == null || posts.any { it.id == null }) {
            checkPostByKey(state, posts)
            return
        }
        val previous = state.lastPostId
        if (previous == 0) {
            // Первый запуск или очистка: текущую ленту считаем уже увиденной.
            markPostsSeen(state, posts)
            return
        }
        // За час в выдаче может оказаться несколько новых записей: показываем
        // их одним уведомлением, а не только самую свежую.
        val fresh = freshVkPosts(posts, previous)
        if (fresh.isEmpty()) return
        // Если показать уведомление нельзя — не помечаем посты увиденными.
        if (!AppNotifications.showNews(applicationContext, newsDigestText(fresh))) return
        markPostsSeen(state, posts)
    }

    /**
     * Помечает ленту увиденной, двигая оба указателя сразу. Если обновить
     * только id, запасной путь по ключу («дырявый» ответ ВК без id) снова
     * считал бы уже показанные записи новыми — и наоборот.
     */
    private fun markPostsSeen(state: NotificationStateStore, posts: List<VkPost>) {
        posts.mapNotNull { it.id }.maxOrNull()?.let { id ->
            state.lastPostId = maxOf(id, state.lastPostId)
        }
        // Даже без id берём самую свежую запись, а не первую: первым может
        // стоять закреплённый пост, из-за которого новые не замечались.
        posts.maxByOrNull { postDateOrder(it.date) }?.let { post ->
            postKey(post)?.let { state.lastPostKey = it }
        }
    }

    /**
     * Запасной путь для ответа ВК без id: сравниваем ключ «id|дата».
     * Показываем дайджест всех новых записей: раньше в уведомлении был
     * только самый свежий пост, а помечались увиденными все, и остальные
     * новые записи терялись навсегда.
     */
    private fun checkPostByKey(state: NotificationStateStore, posts: List<VkPost>) {
        val previousKey = state.lastPostKey
        if (previousKey == null) {
            // Первый запуск или очистка: текущую ленту считаем увиденной.
            markPostsSeen(state, posts)
            return
        }
        val previousId = state.lastPostId
        val previousOrder = postDateOrder(previousKey.substringAfter('|', ""))
        val fresh = posts.filter { post ->
            val id = post.id
            val newerById = id != null && previousId != 0 && id > previousId
            val newerByDate = postDateOrder(post.date) > previousOrder
            (newerById || newerByDate) && postKey(post) != previousKey
        }
        if (fresh.isEmpty()) {
            markPostsSeen(state, posts)
            return
        }
        // Показ не удался — не помечаем, повторим в следующий раз.
        if (!AppNotifications.showNews(applicationContext, newsDigestText(fresh))) return
        markPostsSeen(state, posts)
    }

    /** Дата поста в виде числа для выбора самой свежей записи. */
    private fun postDateOrder(raw: String): Int {
        val (day, month, year) = parseCabinetDate(raw) ?: return 0
        return year * 10_000 + month * 100 + day
    }

    /**
     * Баланс в кабинете общий для договора, поэтому сравниваем его с суммой
     * абонплаты по всем услугам — так же, как это делает экран «Баланс».
     * Предупреждаем только после 20-го числа и не чаще одного раза в месяц.
     * История списаний 1-го числа не глушит проверку: она нужна перед
     * следующим списанием, поэтому сравниваем только остаток с абонплатами.
     */
    private fun checkBalance(
        state: NotificationStateStore,
        dashboard: Dashboard,
        profileId: String,
        contract: String?,
        address: String?,
        calendar: Calendar,
    ) {
        val balanceValue = parseMoney(dashboard.balance.balance) ?: return
        // Если список услуг не загрузился (сбой дополнительного запроса кабинета),
        // не считаем, что баланс в порядке, и не ставим паузу до следующего месяца.
        if (dashboard.accounts.isEmpty()) return
        val monthKey = cabinetMonthKey(calendar)
        var unparsedRent = false
        val rents = dashboard.accounts.mapNotNull { account ->
            val raw = account.rent
            if (raw.isNullOrBlank()) return@mapNotNull null // услуга без абонплаты
            val rent = parseMoney(raw)
            if (rent == null || rent <= 0) {
                // Абонплата не разобралась: эту услугу пропускаем и проверяем
                // остальные, паузу до следующего месяца не ставим.
                unparsedRent = true
                return@mapNotNull null
            }
            account to rent
        }
        if (unparsedRent && rents.isEmpty()) return
        // Часть абонплат не разобралась: сумма неполная, ложное
        // «Денег недостаточно» показывать нельзя и паузу на месяц не ставим.
        if (!shouldNotifyInsufficientFunds(unparsedRent)) return

        // Держим метки только текущего месяца.
        state.notifiedInsufficient = state.notifiedInsufficient
            .filter { it.startsWith("$monthKey|") }
            .toSet()
        if (calendar.get(Calendar.DAY_OF_MONTH) < BALANCE_CHECK_DAY) return

        // После успешного предупреждения в этом месяце баланс больше не проверяем
        // до следующего 20-го числа.
        if (state.balanceNotifiedCycle == monthKey) return

        // Нулевая абонплата: списаний не будет, повторные запросы не нужны.
        if (rents.isEmpty()) {
            state.balanceNotifiedCycle = monthKey
            return
        }

        val totalRent = rents.sumOf { it.second }
        // Списание в истории за 1-е число не означает, что денег хватит на
        // следующий месяц: до 20-го числа паузу ставим только при достаточном
        // остатке.
        if (!unparsedRent && balanceCoversRents(balanceValue, totalRent)) {
            state.balanceNotifiedCycle = monthKey
            return
        }

        val marker = "$monthKey|$BALANCE_NOTIFICATION_KEY"
        if (marker in state.notifiedInsufficient) {
            state.balanceNotifiedCycle = monthKey
            return
        }

        if (AppNotifications.showInsufficientFunds(
                context = applicationContext,
                profileId = profileId,
                contract = contract,
                address = address,
                shortfall = totalRent - balanceValue,
            )
        ) {
            state.notifiedInsufficient = state.notifiedInsufficient + marker
            state.balanceNotifiedCycle = monthKey
        }
    }

    private fun checkPayment(
        state: NotificationStateStore,
        payments: List<Payment>,
        profileId: String,
        contract: String?,
        address: String?,
    ) {
        val known = payments.mapNotNull { paymentKey(it) }
        val seen = state.seenPaymentKeys
        if (!state.paymentBaselineReady) {
            // Обновление с версии без флага: сохранённые ключи уже есть — просто
            // отмечаем baseline готовым, чтобы не потерять новые платежи.
            if (seen.isEmpty()) {
                // Первый запуск или очистка: текущую историю (в том числе пустую)
                // считаем уже увиденной. Ключ открытой заявки всё равно держим
                // вне seen, иначе сопоставление не найдёт только что пришедший платёж.
                val baseline = mergePaymentKeys(known, emptySet())
                val holdKey = pendingHoldKey(state, payments, emptySet())
                state.seenPaymentKeys = if (holdKey != null) baseline - holdKey else baseline
                state.paymentBaselineReady = true
                return
            }
            state.paymentBaselineReady = true
        }
        if (payments.isEmpty()) return

        // За время между проверками оплат могло быть несколько: показываем все новые,
        // объединяя их в одно уведомление.
        val holdKey = pendingHoldKey(state, payments, seen)
        val window = paymentHistoryWindow(known, MAX_SEEN_PAYMENT_KEYS).toSet()
        val fresh = payments
            .mapNotNull { payment -> paymentKey(payment)?.let { it to payment } }
            .distinctBy { it.first }
            .filter { (key, _) -> key in window && key !in seen && key != holdKey }
            .map { it.second }
        if (fresh.isEmpty()) {
            // Даже без общего уведомления ключ заявки нельзя записывать в seen.
            if (holdKey != null) {
                state.seenPaymentKeys = mergePaymentKeys(known, seen) - holdKey
            }
            return
        }
        // Если показать уведомление нельзя — не помечаем платежи увиденными.
        if (!AppNotifications.showPayment(
                context = applicationContext,
                profileId = profileId,
                contract = contract,
                address = address,
                text = paymentText(fresh),
            )
        ) {
            return
        }
        // Пока висит заявка на оплату из приложения, ключ её платежа нельзя
        // помечать увиденным: иначе сопоставление отфильтрует запись и
        // экран результата будет ждать до истечения срока.
        val merged = mergePaymentKeys(known, seen)
        state.seenPaymentKeys = if (holdKey != null) merged - holdKey else merged
    }

    /**
     * Ключ платежа, который закрыл бы текущую заявку. Его держим вне seen,
     * пока заявка не сопоставлена под общим замком notificationStateLock.
     */
    private fun pendingHoldKey(
        state: NotificationStateStore,
        payments: List<Payment>,
        seen: Set<String>,
    ): String? {
        return holdPendingPaymentKey(
            payments = payments,
            seenKeys = seen,
            startedAt = state.pendingPaymentStartedAt,
            expectedSum = state.pendingPaymentSum,
        )
    }

    /** Свежие ключи идут первыми: лимит 500 не должен выкинуть только что показанный платёж. */
    private fun mergePaymentKeys(known: List<String>, seen: Set<String>): Set<String> =
        mergeSeenPaymentKeys(known, seen, holdKey = null, limit = MAX_SEEN_PAYMENT_KEYS)

    /** Один платёж — сумма, несколько — одна общая сумма, чтобы не спамить. */
    private fun paymentText(payments: List<Payment>): String {
        val amounts = payments.map { parseMoney(it.amount) }
        if (amounts.all { it != null }) {
            val total = amounts.filterNotNull().sum()
            return if (payments.size == 1) {
                // Не утверждаем, что платёж уже зачислен: в истории он может быть
                // в обработке или отклонён, а сумма в любом случае полезнее статуса.
                "Новый платёж на сумму ${formatRubles(total)}"
            } else {
                val count = payments.size
                "$count ${pluralNewPayments(count)} на общую сумму ${formatRubles(total)}"
            }
        }
        if (payments.size > 1) {
            val count = payments.size
            return "Поступило $count ${pluralNewPayments(count)}"
        }
        val raw = payments.first().amount?.trim().orEmpty()
        return if (raw.isNotBlank()) {
            "Новый платёж на сумму $raw"
        } else {
            "Поступил новый платёж"
        }
    }

    private fun pluralNewPayments(count: Int): String {
        val last = count % 10
        val lastTwo = count % 100
        return when {
            last == 1 && lastTwo != 11 -> "новый платёж"
            last in 2..4 && lastTwo !in 12..14 -> "новых платежа"
            else -> "новых платежей"
        }
    }

    // Ключ только по идентичности поста: текст может меняться из-за разрешения ссылок,
    // и это не должно создавать ложные/потерю уведомлений.
    private fun postKey(post: VkPost?): String? = post?.let {
        listOf(it.id?.toString().orEmpty(), it.date).joinToString("|")
    }

    companion object {
        private const val WORK_NAME = "vidikon_periodic_sync"

        private const val PAYMENT_INTERVAL_MS = 6L * 60 * 60 * 1000
        private const val BALANCE_INTERVAL_MS = 6L * 60 * 60 * 1000

        /** Раньше этого числа месяца баланс не проверяем. */
        private const val BALANCE_CHECK_DAY = 20

        /** Одно уведомление о нехватке средств на общую абонплату по договору. */
        private const val BALANCE_NOTIFICATION_KEY = "agreement"

        /**
         * Общий замок постановки и отмены расписания. Без него schedule() из
         * только что завершённого входа мог выполниться после cancel() выхода
         * и вернуть часовую работу уже после полного выхода.
         */
        private val scheduleLock = Any()

        /** Останавливает фоновые проверки, чтобы они не сработали после выхода. */
        fun cancel(context: Context) {
            synchronized(scheduleLock) {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
            }
        }

        fun schedule(context: Context) {
            synchronized(scheduleLock) {
                scheduleLocked(context)
            }
        }

        private fun scheduleLocked(context: Context) {
            // Маркер выхода записывается до очистки: если он на диске,
            // расписание не возвращаем — его поставит следующий успешный вход.
            if (WipeState.isPending(context)) return
            if (ru.vidikon.lk.demo.DemoMode.isEnabled) return
            val request = PeriodicWorkRequestBuilder<VidikonSyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()

            // Расписание меняем только один раз при смене его версии.
            // При обычном открытии приложения таймер не сбрасываем.
            val store = NotificationStateStore(context.applicationContext)
            val scheduleVersion = "news-1h-balance-6h-v1"
            val policy = if (store.scheduleVersion == scheduleVersion) {
                ExistingPeriodicWorkPolicy.KEEP
            } else {
                ExistingPeriodicWorkPolicy.UPDATE
            }

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                policy,
                request,
            )
            // Версию сохраняем только после успешной постановки в очередь,
            // иначе сбой оставил бы старое расписание с политикой KEEP.
            store.scheduleVersion = scheduleVersion
        }
    }
}

/**
 * Общий замок «показать уведомление и записать состояние абонента» и
 * «стереть состояние при полном выходе». Без него воркер успевал проверить
 * абонента, а уведомление показывал уже после очистки.
 */
internal val notificationStateLock = Any()

/**
 * Посты, появившиеся после последнего показанного. Опираемся на id, а не на
 * порядок: ВК ставит закреплённый пост первым, даже если он старый.
 * id записей одной стены растёт со временем.
 */
/** Каждое списание 1-го числа закрывает только одну услугу с той же суммой. */
internal fun rentsWereCharged(
    payments: List<Payment>,
    rents: List<Double>,
    calendar: Calendar,
): Boolean {
    val used = mutableSetOf<Int>()
    val month = calendar.get(Calendar.MONTH) + 1
    val year = calendar.get(Calendar.YEAR)
    return rents.all { rent ->
        val index = payments.indices.firstOrNull { i ->
            if (i in used) return@firstOrNull false
            val payment = payments[i]
            val date = parseCabinetDate(payment.date) ?: return@firstOrNull false
            if (date.first != 1 || date.second != month || normalizeYear(date.third) != year) {
                return@firstOrNull false
            }
            val status = payment.status.orEmpty().lowercase()
            if (listOf("зачисл", "поступ", "пополн", "возврат").any { status.contains(it) }) {
                return@firstOrNull false
            }
            val amount = parseMoney(payment.amount) ?: return@firstOrNull false
            // Одного статуса мало: пополнение 1-го числа тоже бывает «Принят».
            // Списание отличаем по отрицательной сумме или явному признаку списания.
            val looksLikeCharge = amount < 0 ||
                status.contains("списан") ||
                payment.method.orEmpty().lowercase().contains("списан")
            if (!looksLikeCharge) return@firstOrNull false
            kotlin.math.abs(kotlin.math.abs(amount) - rent) <= maxOf(1.0, rent * 0.1)
        } ?: return@all false
        used += index
        true
    }
}

internal fun freshVkPosts(posts: List<VkPost>, lastId: Int): List<VkPost> =
    posts.filter { post -> (post.id ?: 0) > lastId }
        .sortedByDescending { it.id ?: 0 }

/**
 * Текст сводного уведомления: один пост — как раньше, несколько — заголовок
 * и по первой строке каждой записи. Полные тексты открываются во вкладке новостей.
 */
internal fun newsDigestText(posts: List<VkPost>): String {
    val ordered = posts.sortedByDescending { it.id ?: 0 }
    if (ordered.isEmpty()) return ""
    if (ordered.size == 1) return ordered.first().text.trim()

    val count = ordered.size
    val heading = "$count ${pluralRecords(count)} в сообществе «Видикон»"
    val lines = ordered.map { post ->
        val snippet = post.text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .take(NEWS_SNIPPET_LENGTH)
        "• $snippet"
    }
    return (listOf(heading) + lines).joinToString("\n")
}

private const val NEWS_SNIPPET_LENGTH = 80

private fun pluralRecords(count: Int): String {
    val last = count % 10
    val lastTwo = count % 100
    return when {
        last == 1 && lastTwo != 11 -> "новая запись"
        last in 2..4 && lastTwo !in 12..14 -> "новые записи"
        else -> "новых записей"
    }
}

/** Названия месяцев, которые кабинет пишет словами в истории платежей. */
private val RU_MONTHS = mapOf(
    "января" to 1,
    "февраля" to 2,
    "марта" to 3,
    "апреля" to 4,
    "мая" to 5,
    "июня" to 6,
    "июля" to 7,
    "августа" to 8,
    "сентября" to 9,
    "октября" to 10,
    "ноября" to 11,
    "декабря" to 12,
)

/** Дата из истории кабинета: «28 сентября 2026», «28.09.2026», «2026-09-28». */
internal fun parseCabinetDate(raw: String?): Triple<Int, Int, Int>? {
    val value = raw?.trim().orEmpty()
    // Формат ISO проверяем первым: иначе «2026-09-28» может совпасть
    // с шаблоном «26-09-28» и дать неверный год.
    // Анкоры по цифрам и проверка диапазонов: иначе «2026-9-28» читалось как
    // 26.09.2028, а «Договор 123-45-67» — как 23.45.2067 и давало ложное
    // зачисление в сопоставлении платежей.
    Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""").find(value)?.let { match ->
        val day = match.groupValues[3].toInt()
        val month = match.groupValues[2].toInt()
        if (day in 1..31 && month in 1..12) {
            return Triple(day, month, match.groupValues[1].toInt())
        }
    }
    Regex("""(?<!\d)(\d{1,2})[.\-/](\d{1,2})[.\-/](\d{2,4})(?!\d)""").find(value)?.let { match ->
        val day = match.groupValues[1].toInt()
        val month = match.groupValues[2].toInt()
        if (day in 1..31 && month in 1..12) {
            return Triple(day, month, normalizeYear(match.groupValues[3].toInt()))
        }
    }
    Regex("""(\d{1,2})\s+([А-Яа-яЁё]+)\s+(\d{2,4})""").find(value)?.let { match ->
        val month = RU_MONTHS[match.groupValues[2].lowercase(Locale.ROOT)] ?: return@let
        return Triple(
            match.groupValues[1].toInt(),
            month,
            normalizeYear(match.groupValues[3].toInt()),
        )
    }
    return null
}

/** Номер платежа уникален, поэтому статус/сумма не создают повторное уведомление. */
internal fun paymentKey(payment: Payment?): String? = payment?.let {
    val id = it.paymentId?.trim().orEmpty()
    if (id.isNotEmpty()) {
        "id:$id"
    } else {
        // Без номера статус тоже не включаем: он меняется у той же записи
        // и давал бы повторное уведомление о том же платеже.
        listOf(
            it.date.orEmpty(),
            it.amount.orEmpty(),
        ).joinToString("|")
    }
}

/**
 * День платежа одним числом (ггггммдд): история кабинета хранит даты без
 * времени, поэтому «зачисление после отправки на шлюз» проверяется по дням.
 * 0 — дату прочитать не удалось: такую запись считаем совпадающей.
 */
internal fun paymentDayNumber(payment: Payment?): Int {
    val (day, month, year) = parseCabinetDate(payment?.date) ?: return 0
    return year * 10_000 + month * 100 + day
}

internal fun normalizeYear(year: Int): Int = if (year < 100) 2000 + year else year
