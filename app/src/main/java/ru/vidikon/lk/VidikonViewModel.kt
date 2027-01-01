package ru.vidikon.lk

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vidikon.lk.data.AddProfileResult
import ru.vidikon.lk.data.BalanceResponse
import ru.vidikon.lk.data.CredentialStore
import ru.vidikon.lk.data.Dashboard
import ru.vidikon.lk.data.LEGACY_PROFILE_ID
import ru.vidikon.lk.data.LoginResult
import ru.vidikon.lk.data.NotificationStateStore
import ru.vidikon.lk.data.PasswordChangeForm
import ru.vidikon.lk.data.PasswordChangeRequiredException
import ru.vidikon.lk.data.PasswordChangeResult
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.PaymentFormInfo
import ru.vidikon.lk.data.PaymentsResponse
import ru.vidikon.lk.data.Profile
import ru.vidikon.lk.data.ProfileInfo
import ru.vidikon.lk.data.ProfileInspection
import ru.vidikon.lk.data.ProfileRules
import ru.vidikon.lk.data.ProfileState
import ru.vidikon.lk.data.ProfileStore
import ru.vidikon.lk.data.InvoiceChargeRow
import ru.vidikon.lk.data.InvoiceChargesForm
import ru.vidikon.lk.data.InvoiceMonthTotals
import ru.vidikon.lk.data.PromisedPaymentInfo
import ru.vidikon.lk.data.SpendingMonth
import ru.vidikon.lk.data.spendingCurrentMonth
import ru.vidikon.lk.data.TariffChangeAccount
import ru.vidikon.lk.data.TariffChangeInfo
import ru.vidikon.lk.data.TariffOption
import ru.vidikon.lk.data.MarketAlbum
import ru.vidikon.lk.data.MarketProduct
import ru.vidikon.lk.data.AddressDb
import ru.vidikon.lk.data.CaptchaTokenProvider
import ru.vidikon.lk.data.ConnectClient
import ru.vidikon.lk.data.FormSubmitResult
import ru.vidikon.lk.data.SecurityStore
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.SessionExpiredException
import ru.vidikon.lk.data.VidikonRepository
import ru.vidikon.lk.data.VkPost
import ru.vidikon.lk.data.VoluntaryBlockForm
import ru.vidikon.lk.data.VoluntaryBlockPreview
import ru.vidikon.lk.data.VoluntaryBlockResult
import ru.vidikon.lk.demo.DemoMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun formatDate(calendar: Calendar): String = String.format(
    Locale.ROOT,
    "%04d-%02d-%02d",
    calendar.get(Calendar.YEAR),
    calendar.get(Calendar.MONTH) + 1,
    calendar.get(Calendar.DAY_OF_MONTH),
)

/**
 * Дата в формате кабинета — ДД.ММ.ГГГГ. Она же показывается пользователю и уходит
 * в POST как «Конец действия блокировки». Кабинет принимает даты в этом формате
 * (так выглядит начало блокировки и подтверждение), а не ISO из прежней версии.
 */
fun voluntaryEndDate(startDate: String, durationDays: Int): String {
    val moscow = TimeZone.getTimeZone("Europe/Moscow")
    val date = runCatching {
        SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).apply { timeZone = moscow }.parse(startDate)
    }.getOrNull() ?: return ""
    val calendar = cabinetCalendar()
    calendar.time = date
    calendar.add(Calendar.DAY_OF_MONTH, durationDays)
    return SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).apply { timeZone = moscow }.format(calendar.time)
}

fun voluntaryStartDate(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(millis))

fun voluntaryStartDateMillis(date: String): Long? =
    runCatching {
        SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(date)?.time
    }.getOrNull()

internal fun historyDefaultPeriod(calendar: Calendar = cabinetCalendar()): Pair<String, String> {
    val moscow = calendar.clone() as Calendar
    val to = formatDate(moscow)
    moscow.add(Calendar.MONTH, -3)
    return formatDate(moscow) to to
}

/** Начальный период считается один раз на оба поля (иначе расходится на границе суток). */
private val initialPeriod = historyDefaultPeriod()

/**
 * Сколько раз пробуем автоматический вход при старте/из уведомления.
 * Сеть после долгого простоя может ответить с задержкой или разовым сбоем —
 * один повтор с короткой паузой закрывает такой случай, не показывая логин.
 */
private const val AUTO_LOGIN_ATTEMPTS = 2
private const val AUTO_LOGIN_RETRY_DELAY_MS = 1_200L

/**
 * Отказ, который повтор не исправит: неверные данные, капча или отсутствие
 * места для профиля. Сетевой сбой/таймаут — transient, его повторяем.
 */
fun isDefinitiveLoginFailure(message: String?): Boolean {
    val text = message.orEmpty().lowercase(Locale.ROOT)
    return text.contains("неверный логин") ||
        text.contains("капч") ||
        text.contains("профилей")
}

/** Можно ли тихо войти по сохранённому профилю для тапа по уведомлению. */
fun shouldStartNotificationLogin(
    token: String?,
    alreadyAttempted: Boolean,
    pendingToken: String?,
    loading: Boolean,
    profileBusy: Boolean,
    profilesLoaded: Boolean,
    hasActiveProfile: Boolean,
    autoLoggingIn: Boolean = false,
    wipePending: Boolean = false,
    profilesDamaged: Boolean = false,
): Boolean = token == null &&
    !alreadyAttempted &&
    pendingToken == null &&
    !loading &&
    !profileBusy &&
    profilesLoaded &&
    hasActiveProfile &&
    !autoLoggingIn &&
    !wipePending &&
    !profilesDamaged

/**
 * Ручной вход отказал окончательно, а тихий автовход из уведомления
 * уже невозможен: deep-link больше не должен глушить onAppResumed.
 */
fun shouldClearNotificationOpenOnManualLoginRefusal(
    silent: Boolean,
    quietAutoLoginPossible: Boolean,
    terminalRefusal: Boolean,
): Boolean = !silent && terminalRefusal && !quietAutoLoginPossible

private data class LoadAllData(
    val dashboard: Dashboard,
    val payments: PaymentsResponse,
    val profile: ProfileInfo,
    val monthTotals: InvoiceMonthTotals,
)

data class UiState(
    val loading: Boolean = false,
    val message: String? = null,
    val token: String? = null,
    val balance: BalanceResponse? = null,
    val accounts: List<ServiceAccount> = emptyList(),
    val payments: List<Payment> = emptyList(),
    /** История уже приходила с кабинета: пустой список — законный ответ. */
    val paymentsLoaded: Boolean = false,
    val promisedPayments: List<Payment> = emptyList(),
    val monthPaymentsAmount: String? = null,
    val monthSpendAmount: String? = null,
    val spendingForm: InvoiceChargesForm? = null,
    val spendingRows: List<InvoiceChargeRow> = emptyList(),
    val spendingPeriod: SpendingMonth? = null,
    val spendingBusy: Boolean = false,
    val spendingMessage: String? = null,
    val spendingApplied: Boolean = false,
    val availableInternetPage: AvailableInternetPage? = null,
    val availableInternetBusy: Boolean = false,
    val availableInternetMessage: String? = null,
    val profile: ProfileInfo? = null,
    val vkPosts: List<VkPost> = emptyList(),
    /** Первая попытка загрузки новостей завершилась (успешно или с ошибкой). */
    val vkLoaded: Boolean = false,
    /** Ошибка ленты ВК (капча, сеть): пустой список сам по себе её не показывает. */
    val vkMessage: String? = null,
    val pendingToken: String? = null,
    val passwordChangeForm: PasswordChangeForm? = null,
    val periodFrom: String = initialPeriod.first,
    val periodTo: String = initialPeriod.second,
    val paymentForm: PaymentFormInfo? = null,
    /** Нативное окно оплаты открыто: шлюз показывается внутри приложения. */
    val paymentGatewayUrl: String? = null,
    /** Итог оплаты: крупный экран результата поверх вкладки «Баланс». */
    val paymentResult: PaymentResult? = null,
    /** Шлюз закрыт после попытки оплаты, экран итога ещё не показан. */
    val paymentResultPending: Boolean = false,
    val paymentSuggestedSum: String? = null,
    val promisedInfo: PromisedPaymentInfo? = null,
    val paymentBusy: Boolean = false,
    val paymentMessage: String? = null,
    /** true — paymentMessage подтверждает успешное действие; в UI он не красный. */
    val paymentMessageSuccess: Boolean = false,
    val passwordChangeBusy: Boolean = false,
    val passwordChangeMessage: String? = null,
    /** Логин и пароль текущей сессии. Нужны для проверки поля «Текущий пароль» и повторного входа после смены. */
    val sessionLogin: String? = null,
    val sessionPassword: String? = null,
    val successMessage: String? = null,
    val voluntaryForm: VoluntaryBlockForm? = null,
    val voluntaryPreview: VoluntaryBlockPreview? = null,
    val voluntaryBusy: Boolean = false,
    val voluntaryMessage: String? = null,
    val voluntaryCompleted: Boolean = false,
    val tariffAccounts: List<TariffChangeAccount> = emptyList(),
    val tariffOptions: List<TariffOption> = emptyList(),
    val tariffVgid: String? = null,
    val tariffListBusy: Boolean = false,
    val tariffListMessage: String? = null,
    val selectedTariff: TariffOption? = null,
    val tariffChangeInfo: TariffChangeInfo? = null,
    val tariffChangeBusy: Boolean = false,
    val tariffChangeMessage: String? = null,
    /** true — tariffChangeMessage подтверждает успешное действие; в UI он не красный. */
    val tariffChangeMessageSuccess: Boolean = false,
    /** null — проверка доступности ещё идёт; true/false — результат проверки. */
    val tariffAvailable: Boolean? = null,
    // Каталог тарифов из VK-маркета сообщества: подборки и товары.
    val marketAlbums: List<MarketAlbum> = emptyList(),
    val marketAlbumsBusy: Boolean = false,
    val marketAlbumsMessage: String? = null,
    val marketAlbumId: String? = null,
    val marketAlbumTitle: String? = null,
    val marketProducts: List<MarketProduct> = emptyList(),
    val marketProductsBusy: Boolean = false,
    val marketProductsMessage: String? = null,
    /** Открытая карточка товара (детальный экран). */
    val marketProduct: MarketProduct? = null,
    // --- Подключение: заявка «Стать клиентом» и «Проверка возможности подключения». ---
    val leadBusy: Boolean = false,
    /** Заявка отправлена — экран успеха. */
    val leadDone: Boolean = false,
    val leadMessage: String? = null,
    /** Улицы для проверки (action=city сайта). */
    val checkStreets: List<String> = emptyList(),
    val checkStreetsBusy: Boolean = false,
    val checkStreetsMessage: String? = null,
    /** База адресов (улица → дома) со страницы сайта. */
    val checkAddressDb: AddressDb? = null,
    val checkBusy: Boolean = false,
    /** Проверка отправлена — экран успеха. */
    val checkDone: Boolean = false,
    val checkMessage: String? = null,
    /** Сохранённые абоненты. Пароли здесь только для внутреннего использования. */
    val savedProfiles: List<Profile> = emptyList(),
    val activeProfileId: String? = null,
    val profileBusy: Boolean = false,
    val profileMessage: String? = null,
    /** Список профилей прочитан из хранилища хотя бы раз (cold start завершён). */
    val profilesLoaded: Boolean = false,
    /** Часть или вся запись абонентов повреждена: запись блокирована до решения пользователя. */
    val profilesDamaged: Boolean = false,
    /** Есть backup или rescue, к которым можно откатиться. */
    val profilesCanRollback: Boolean = false,
    /** Сырая повреждённая запись уже лежит в зашифрованном rescue. */
    val profilesCopySaved: Boolean = false,
    /** EncryptedSharedPreferences профилей не открылось: список не пустой старт, нужен повтор. */
    val profilesUnreadable: Boolean = false,
    val profileRecoveryBusy: Boolean = false,
    val profileRecoveryMessage: String? = null,
    /** Идёт автоматический вход по сохранённому профилю при старте:
     *  стартовый флоу не показываем — только брендовый сплэш. */
    val autoLoggingIn: Boolean = false,
    /** Показывать приветствие по имени: ставится синхронно с токеном при
     *  переходе «нет сессии → сессия», гасится по завершении анимации. */
    val greetingActive: Boolean = false,
    /** Приветствие после автовхода: под ним сплэш, а не экран логина. */
    val greetingFromAutoLogin: Boolean = false,
    /** Прерванный в прошлый раз выход доведён до конца: PIN мог быть снят. */
    val wipeRecovered: Boolean = false,
    /**
     * Полный выход начат, но очистка не завершена. Пока маркер WipeState на
     * диске, вход запрещён: следующий холодный старт доведёт очистку до конца
     * и стёр бы только что сохранённый профиль.
     */
    val wipePending: Boolean = false,
    /** Тап по уведомлению ещё не применён: ждём сессию и не показываем ошибки входа. */
    val notificationOpenPending: Boolean = false,
) {
    val activeProfile: Profile?
        get() = savedProfiles.firstOrNull { it.id == activeProfileId }
}

/** Итог оплаты из нативного окна: показывается крупным экраном результата. */
data class PaymentResult(
    /** Платёж найден в истории кабинета — зачислен. */
    val credited: Boolean,
    val amount: String?,
    /** Свежий баланс — только при зачислении. */
    val balance: String?,
)

class VidikonViewModel(application: Application) : AndroidViewModel(application) {
    private val profileStore = ProfileStore(application)
    private val credentialStore = CredentialStore(application)
    private val securityStore = SecurityStore(application)
    private var repository = VidikonRepository()
    private var sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var vkPostsJob: Job? = null
    private var wipeJob: Job? = null
    /** Колбэк повторного logout во время уже идущей очистки. */
    private var pendingWipeFinished: (() -> Unit)? = null
    /** Активная денежная операция: «Назад» не должен обнулять её busy. */
    private var paymentJob: Job? = null
    private var spendingJob: Job? = null
    private var availableInternetJob: Job? = null
    /** Опрос зачисления, пока открыт экран результата оплаты. */
    private var resultPollJob: Job? = null
    /** Проверка заявки с показом экрана результата. */
    private var creditCheckJob: Job? = null
    /** Тихая проверка после закрытого экрана: не делит job с показом результата. */
    private var quietCreditJob: Job? = null
    /** Экран результата уже закрывали в этом процессе: не показывать его снова. */
    private var resultDismissed = false
    /** Активная операция добровольной блокировки. */
    private var voluntaryJob: Job? = null
    private var tariffJob: Job? = null
    /** Активная загрузка каталога VK-маркета (подборки или товары). */
    private var marketJob: Job? = null
    /** Активная операция подключения (заявка / проверка адреса). */
    private var connectJob: Job? = null
    private val connectClient = ConnectClient()
    private val captchaTokens by lazy { CaptchaTokenProvider(application) }

    /** Номер последней загрузки: ответ старого периода не должен затирать новый. */
    private var loadGeneration = 0

    /**
     * Поколение сессии: инвалидирует операции на viewModelScope, которые
     * пережили смену сессии или полный выход ( их нельзя отменить через
     * sessionScope).
     */
    @Volatile
    private var sessionEpoch = 0

    /** Поколение записи снимка активного профиля: старый результат не затирает новый. */
    @Volatile
    private var snapshotVersion = 0

    /** Общий lock на запуск wipe и запись профилей. */
    private val wipeWriteLock = Any()

    private fun isWipeActive(): Boolean = WipeState.isPending(getApplication())

    private fun isCurrent(epoch: Int): Boolean = epoch == sessionEpoch && !isWipeActive()

    /** Запись профилей запрещена, пока активен или запускается wipe. */
    private inline fun <T> writeIfNotWiping(block: () -> T): T? =
        synchronized(wipeWriteLock) {
            if (isWipeActive()) null else block()
        }

    /** Сессия, которую нельзя терять при принудительной смене пароля. */
    private var sessionBackup: SessionBackup? = null

    @Volatile
    private var initialized = false
    /** Одна тихая попытка входа на каждый тап по уведомлению. */
    private var notificationLoginAttempted = false

    var uiState by mutableStateOf(UiState())
        private set

    /**
     * Холодный старт: чтение профилей и автовход идут на фоновом потоке.
     * Инициализация EncryptedSharedPreferences и обращение к Keystore на
     * главном потоке дают заметный jank на слабых устройствах.
     */
    fun initialize() {
        if (initialized) return
        initialized = true
        // Demo открывает кабинет вымышленным абонентом и не трогает хранилище.
        if (DemoMode.isEnabled) {
            initializeDemo()
            return
        }
        val epoch = sessionEpoch
        viewModelScope.launch {
            val startup = withContext(Dispatchers.IO) { loadStartupState() }
            if (!isCurrent(epoch)) return@launch
            // Состояние UI меняем только на главном потоке: запись прямо из
            // IO-потока гоняла бы с изменениями из главного.
            val saved = startup.profiles
            if (saved == null) {
                uiState = uiState.copy(
                    wipePending = true,
                    message = "Не удалось полностью удалить данные. Перезапустите приложение.",
                    profilesLoaded = true,
                )
                return@launch
            }
            uiState = uiState.copy(
                savedProfiles = saved.state.profiles,
                activeProfileId = saved.state.activeId,
                profilesLoaded = true,
                profilesDamaged = saved.damaged,
                profilesCanRollback = saved.canRollback,
                profilesCopySaved = saved.copySaved,
                profilesUnreadable = !saved.readable,
                wipeRecovered = startup.wipeRecovered,
            )
            // Расписание фоновых проверок — только при наличии абонентов:
            // после полного выхода часовые проверки и новости ВК продолжаться
            // не должны. Политика KEEP не сбрасывает таймер при каждом старте.
            if (saved.state.profiles.isNotEmpty()) {
                VidikonSyncWorker.schedule(getApplication())
            }
            // Пока запись повреждена, автовход сохранил бы профиль поверх
            // битых данных или показал бы пустой список как обычный старт.
            if (saved.damaged || !saved.readable) return@launch
            val active = saved.state.active
            // Пользователь мог начать ручной вход, пока читались профили:
            // тогда автовход не должен подменять его попытку.
            if (active != null &&
                uiState.token == null &&
                uiState.pendingToken == null &&
                !uiState.loading &&
                !uiState.profileBusy
            ) {
                // Холодный старт по тапу из уведомления тоже должен быть тихим:
                // пользователь ждёт вкладку, а не экран входа с ошибкой.
                login(
                    active.login,
                    active.password,
                    auto = true,
                    silent = uiState.notificationOpenPending,
                )
            }
        }
    }

    /** Кабинет на фикстурах: без чтения хранилища, PIN и фоновых проверок. */
    private fun initializeDemo() {
        val profile = DemoMode.profile()
        uiState = uiState.copy(
            savedProfiles = listOf(profile),
            activeProfileId = profile.id,
            profilesLoaded = true,
            profilesDamaged = false,
            profilesUnreadable = false,
            wipePending = false,
        )
        login(profile.login, profile.password, auto = true, silent = true)
    }

    /** Тап по уведомлению: держим deep-link, пока не подтвердится сессия. */
    fun beginNotificationOpen() {
        notificationLoginAttempted = false
        uiState = uiState.copy(notificationOpenPending = true, message = null)
    }

    /**
     * Тихий автологин из уведомления. Одна попытка на тап: сетевой сбой не должен
     * превращаться в бесконечный цикл, а потеря сессии (loseSession) разрешает
     * следующую попытку, когда deep-link ещё не применён.
     */
    fun loginForNotification() {
        val current = uiState
        if (!shouldStartNotificationLogin(
                token = current.token,
                alreadyAttempted = notificationLoginAttempted,
                pendingToken = current.pendingToken,
                loading = current.loading,
                profileBusy = current.profileBusy,
                profilesLoaded = current.profilesLoaded,
                hasActiveProfile = current.activeProfile != null,
                autoLoggingIn = current.autoLoggingIn,
                wipePending = current.wipePending,
                profilesDamaged = current.profilesDamaged,
            )
        ) {
            return
        }
        val active = current.activeProfile ?: return
        notificationLoginAttempted = true
        login(active.login, active.password, auto = true, silent = true)
    }

    /** Deep-link применён: больше не держим запрос и не глушим ошибки. */
    fun consumeNotificationOpen() {
        notificationLoginAttempted = false
        uiState = uiState.copy(notificationOpenPending = false)
    }

    private fun quietNotificationAutoLoginPossible(): Boolean {
        val current = uiState
        return shouldStartNotificationLogin(
            token = current.token,
            alreadyAttempted = notificationLoginAttempted,
            pendingToken = current.pendingToken,
            loading = false,
            profileBusy = current.profileBusy,
            profilesLoaded = current.profilesLoaded,
            hasActiveProfile = current.activeProfile != null,
            autoLoggingIn = false,
            wipePending = current.wipePending,
            profilesDamaged = current.profilesDamaged,
        )
    }

    /** Результат холодного старта: прочитанные профили либо неснятый маркер wipe. */
    private data class StartupState(
        val profiles: ProfileInspection?,
        val wipeRecovered: Boolean = false,
    )

    /**
     * Читает сохранённые абоненты. Только фоновый поток: инициализация
     * EncryptedSharedPreferences и обращение к Keystore на главном потоке
     * дают заметный jank на слабых устройствах.
     *
     * [StartupState.profiles] null — прерванный выход не удалось довести до
     * конца и маркер WipeState остался; читать профили и автовходиться нельзя.
     */
    private fun loadStartupState(): StartupState = synchronized(wipeWriteLock) {
        if (WipeState.isPending(getApplication())) {
            // Прошлый выход прервался. Сначала доводим очистку, иначе
            // migrateLegacyProfile() воскресит удалённый профиль из
            // оставшегося legacy-пароля и выполнит автовход.
            val wiped = runCatching { clearStoredData() }.getOrDefault(false)
            // Уведомления снимаются внутри clearStoredData() до снятия маркера:
            // иначе in-flight worker мог бы показать уведомление уже
            // очищенного абонента. Маркер снимаем под тем же lock, что и
            // показ уведомлений.
            val cleared = wiped && synchronized(notificationStateLock) {
                WipeState.clear(getApplication())
            }
            if (!cleared) {
                // Маркер не снялся: следующий старт повторит очистку.
                return StartupState(profiles = null)
            }
            return StartupState(loadProfiles(), wipeRecovered = true)
        }
        StartupState(loadProfiles())
    }

    private fun loadProfiles(): ProfileInspection {
        migrateLegacyProfile()
        return profileStore.inspection()
    }

    /**
     * Автовход после долгого простоя: разовый сетевой сбой или задержка ответа
     * кабинета не должны выбрасывать пользователя на экран входа. Повторяем
     * только transient-ошибки, сохраняя брендовый сплэш всё это время.
     */
    private suspend fun loginWithRetry(login: String, password: String, retry: Boolean): LoginResult {
        if (!retry) return repository.login(login, password)
        var lastFailure: LoginResult.Failure? = null
        for (attempt in 0 until AUTO_LOGIN_ATTEMPTS) {
            try {
                when (val result = repository.login(login, password)) {
                    is LoginResult.Success -> return result
                    is LoginResult.PasswordChangeRequired -> return result
                    is LoginResult.Failure -> {
                        // Неверные данные/капча повтором не лечатся.
                        if (isDefinitiveLoginFailure(result.message)) return result
                        lastFailure = result
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                lastFailure = LoginResult.Failure(
                    exception.message ?: "Не удалось подключиться к кабинету",
                )
            }
            if (attempt < AUTO_LOGIN_ATTEMPTS - 1) delay(AUTO_LOGIN_RETRY_DELAY_MS)
        }
        return lastFailure ?: LoginResult.Failure("Не удалось подключиться к кабинету")
    }

    /**
     * Вход с экрана логина: после успеха профиль сохраняется или обновляется.
     * [silent] используется при тапе по уведомлению: ошибки входа не показываются,
     * пользователь видит брендовый сплэш и затем запрошенную вкладку.
     */
    fun login(login: String, password: String, auto: Boolean = false, silent: Boolean = false) {
        // Повторный тап не должен стартовать второй вход параллельно с первым
        // или со сменой профиля: перезапуск scope отменил бы чужую операцию.
        if (uiState.loading || uiState.profileBusy) return
        if (uiState.wipePending) {
            // Незавершённый выход: новый профиль сохранился бы поверх очистки
            // и исчез при следующем старте.
            uiState = uiState.copy(
                message = if (silent) null else (
                    "Данные ещё удаляются. Дождитесь окончания удаления " +
                        "или перезапустите приложение."
                    ),
                notificationOpenPending = if (
                    shouldClearNotificationOpenOnManualLoginRefusal(
                        silent = silent,
                        quietAutoLoginPossible = false,
                        terminalRefusal = true,
                    )
                ) {
                    false
                } else {
                    uiState.notificationOpenPending
                },
            )
            return
        }
        if (uiState.profilesDamaged) {
            uiState = uiState.copy(
                message = if (silent) null else DAMAGED_PROFILES_WRITE_BLOCKED,
                notificationOpenPending = if (
                    shouldClearNotificationOpenOnManualLoginRefusal(
                        silent = silent,
                        quietAutoLoginPossible = false,
                        terminalRefusal = true,
                    )
                ) {
                    false
                } else {
                    uiState.notificationOpenPending
                },
            )
            return
        }
        // Флаг автовхода — синхронно, до launch: иначе между чтением профилей
        // и первым кадром корутины успевает отрисоваться стартовый флоу.
        val epoch = sessionEpoch
        // loading тоже синхронно: иначе повторный login() проходит проверку
        // до первого кадра корутины и стартует второй вход.
        uiState = uiState.copy(
            autoLoggingIn = auto,
            loading = true,
            message = null,
            successMessage = null,
            profileMessage = null,
        )
        sessionScope.launch {
            try {
                when (val result = loginWithRetry(login, password, retry = auto)) {
                    is LoginResult.Success -> {
                        val saved = if (DemoMode.isEnabled) {
                            val profile = DemoMode.profile()
                            ProfileState(listOf(profile), profile.id)
                        } else {
                            withContext(Dispatchers.IO) {
                                saveProfileAfterLogin(login, password, expectedEpoch = epoch)
                            }
                        }
                        if (!isCurrent(epoch)) return@launch
                        if (saved.activeFor(login) == null) {
                            // Вход выполнен, но профиль не сохранился (лимит или
                            // сбой записи). Привязывать эту сессию к старому
                            // активному профилю нельзя — отменяем вход.
                            repository.logout()
                            repository = VidikonRepository()
                            val limit = saved.profiles.size >= ProfileRules.MAX_PROFILES
                            uiState = uiState.copy(
                                loading = false,
                                autoLoggingIn = false,
                                message = if (silent) null else if (limit) {
                                    "Можно сохранить не больше " +
                                        "${ProfileRules.MAX_PROFILES} профилей. Вход не выполнен."
                                } else {
                                    "Не удалось сохранить профиль. Вход не выполнен."
                                },
                            )
                            return@launch
                        }
                        if (!applySessionSuccess(login, password, result, saved)) {
                            if (!isCurrent(epoch)) return@launch
                            uiState = uiState.copy(
                                loading = false,
                                autoLoggingIn = false,
                                message = "Не удалось сохранить профиль после входа",
                            )
                        }
                    }

                    is LoginResult.PasswordChangeRequired -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            loading = false,
                            autoLoggingIn = false,
                            sessionLogin = login,
                            sessionPassword = password,
                            pendingToken = result.pendingToken,
                            passwordChangeForm = result.form,
                            message = if (silent) null else result.form?.requirements,
                        )
                    }

                    is LoginResult.Failure -> {
                        if (!isCurrent(epoch)) return@launch
                        val quietPossible = quietNotificationAutoLoginPossible()
                        uiState = uiState.copy(
                            loading = false,
                            autoLoggingIn = false,
                            // При отказе тихого входа снимаем флаг deep-link: иначе
                            // onAppResumed остаётся заблокированным до перезапуска.
                            notificationOpenPending = when {
                                silent -> false
                                shouldClearNotificationOpenOnManualLoginRefusal(
                                    silent = false,
                                    quietAutoLoginPossible = quietPossible,
                                    terminalRefusal = isDefinitiveLoginFailure(result.message),
                                ) -> false
                                else -> uiState.notificationOpenPending
                            },
                            message = if (silent) null else result.message,
                        )
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Нет сети, таймаут или неожиданный ответ кабинета: показываем причину,
                // а не роняем приложение.
                if (!isCurrent(epoch)) return@launch
                val quietPossible = quietNotificationAutoLoginPossible()
                uiState = uiState.copy(
                    loading = false,
                    autoLoggingIn = false,
                    notificationOpenPending = when {
                        silent -> false
                        shouldClearNotificationOpenOnManualLoginRefusal(
                            silent = false,
                            quietAutoLoginPossible = quietPossible,
                            terminalRefusal = isDefinitiveLoginFailure(exception.message),
                        ) -> false
                        else -> uiState.notificationOpenPending
                    },
                    message = if (silent) null else (
                        exception.message ?: "Не удалось подключиться к кабинету"
                        ),
                )
            }
        }
    }

    /** Автовход в активный профиль выполняется из [initialize] на фоне. */

    fun changePassword(newPassword: String, confirm: String) {
        // Смена пароля — необратимое действие: повторный тап не должен отправить
        // второй запрос с тем же токеном, пока первый ещё выполняется.
        if (uiState.loading) return
        val pending = uiState.pendingToken
        // Пароль, под которым только что выполнен вход, известен приложению —
        // пользователю не нужно вводить его повторно.
        val current = uiState.sessionPassword.orEmpty()
        if (pending.isNullOrBlank() || current.isBlank()) {
            uiState = uiState.copy(message = "Нет активной сессии смены пароля")
            return
        }
        val epoch = sessionEpoch
        // Логин фиксируем до launch: к концу NonCancellable sessionLogin уже
        // может принадлежать другой сессии.
        val loginName = uiState.sessionLogin.orEmpty()
        // loading синхронно: иначе повторный тап проходит проверку до первого
        // кадра корутины и отправляет смену пароля второй раз.
        uiState = uiState.copy(loading = true, message = null)
        sessionScope.launch {
            try {
                // POST смены пароля нельзя бросать отменой: сайт уже мог принять
                // новый пароль, а профиль ещё не записан.
                when (val result = withContext(NonCancellable) {
                    repository.changePassword(pending, current, newPassword, confirm)
                }) {
                    is LoginResult.Success -> {
                        val saved = withContext(NonCancellable + Dispatchers.IO) {
                            saveProfileAfterLogin(loginName, newPassword, expectedEpoch = epoch)
                        }
                        // Проверка эпохи после NonCancellable — тоже вне отменяемой
                        // корутины: иначе cancel после POST пропускает её.
                        val epochStillCurrent = withContext(NonCancellable) { isCurrent(epoch) }
                        if (!epochStillCurrent) return@launch
                        if (!applySessionSuccess(loginName, newPassword, result, saved)) {
                            // Пароль на сайте уже новый, а профиль сохранить или
                            // сделать активным не удалось. Сессия без профиля
                            // не открывается: автовход после перезапуска всё равно
                            // не сработал бы, а снимок ушёл бы вне профиля.
                            loseSession("Пароль изменён, но не удалось сохранить профиль. Войдите снова.")
                        }
                    }

                    is LoginResult.Failure -> {
                        if (result.passwordChanged) {
                            // Пароль на сайте уже новый, но автоматический вход
                            // с ним не удался. Сохраняем новый пароль и
                            // возвращаемся на экран входа: прежнюю сессию
                            // кабинет уже разорвал. Отмена после POST не должна
                            // потерять уже записанный на сервере пароль.
                            withContext(NonCancellable + Dispatchers.IO) {
                                saveProfileAfterLogin(loginName, newPassword, expectedEpoch = epoch)
                            }
                            val epochStillCurrent = withContext(NonCancellable) { isCurrent(epoch) }
                            if (!epochStillCurrent) return@launch
                            loseSession(result.message)
                        } else {
                            val epochStillCurrent = withContext(NonCancellable) { isCurrent(epoch) }
                            if (!epochStillCurrent) return@launch
                            uiState = uiState.copy(
                                loading = false,
                                message = result.message,
                            )
                        }
                    }

                    is LoginResult.PasswordChangeRequired -> {
                        val epochStillCurrent = withContext(NonCancellable) {
                            shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())
                        }
                        if (!epochStillCurrent) return@launch
                        uiState = uiState.copy(
                            loading = false,
                            pendingToken = result.pendingToken,
                            passwordChangeForm = result.form,
                        )
                    }
                }
            } catch (exception: SessionExpiredException) {
                val epochStillCurrent = withContext(NonCancellable) {
                    shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())
                }
                if (!epochStillCurrent) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                val epochStillCurrent = withContext(NonCancellable) {
                    shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())
                }
                if (!epochStillCurrent) return@launch
                uiState = uiState.copy(
                    loading = false,
                    message = exception.message ?: "Не удалось сменить пароль",
                )
            }
        }
    }

    /**
     * Отказ от принудительной смены пароля. Если открывался другой профиль,
     * возвращаемся в прежнюю сессию. Иначе пробуем продолжить текущую сессию,
     * а если кабинет снова привёл на смену — повторно логинимся стоковым
     * паролем (как это делает сайт после закрытия страницы).
     */
    fun skipPasswordChange(login: String, password: String): Boolean {
        // Повторное нажатие до завершения обработки не должно уходить в другую
        // ветку: восстановление прежней сессии и новый вход одновременно
        // работали бы с разными сессиями. Busy не гасит deep-link.
        if (uiState.loading) return false
        // При добавлении/переключении профиля отказ от смены пароля просто
        // возвращает в прежнюю сессию: она всё это время оставалась живой.
        if (sessionBackup != null) {
            // Флаг ставим синхронно: restorePreviousSession сразу обнуляет
            // sessionBackup, и без него второй тап шёл бы в ветку нового входа.
            uiState = uiState.copy(loading = true)
            val epoch = sessionEpoch
            sessionScope.launch {
                if (sessionBackup == null) {
                    if (isCurrent(epoch)) uiState = uiState.copy(loading = false)
                    return@launch
                }
                restorePreviousSession()
            }
            return true
        }
        if (login.isBlank() || password.isBlank()) {
            uiState = uiState.copy(message = "Нет сохранённых данных для входа")
            return false
        }
        // Отказ от смены пароля завершает deep-link: иначе после входа
        // уведомление снова откроет того же абонента и снова потребует смену.
        uiState = uiState.copy(notificationOpenPending = false)
        val epoch = sessionEpoch
        // Как и при смене пароля: busy до launch, иначе второй тап стартует
        // ещё один вход со старым паролем.
        uiState = uiState.copy(loading = true, message = null)
        sessionScope.launch {
            try {
                val continued = repository.continueWithCurrentPassword()
                if (continued is LoginResult.Success) {
                    val saved = withContext(Dispatchers.IO) {
                        saveProfileAfterLogin(login, password, expectedEpoch = epoch)
                    }
                    if (!applySessionSuccess(login, password, continued, saved)) {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            loading = false,
                            message = "Не удалось сохранить профиль после входа",
                        )
                    }
                    return@launch
                }

                when (val result = repository.login(login, password)) {
                    is LoginResult.Success -> {
                        val saved = withContext(Dispatchers.IO) {
                            saveProfileAfterLogin(login, password, expectedEpoch = epoch)
                        }
                        applySessionSuccess(login, password, result, saved)
                    }

                    is LoginResult.PasswordChangeRequired -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            loading = false,
                            pendingToken = result.pendingToken,
                            passwordChangeForm = result.form,
                            sessionLogin = login,
                            sessionPassword = password,
                            message = (continued as? LoginResult.Failure)?.message
                                ?: "Кабинет снова запросил смену пароля",
                        )
                    }

                    is LoginResult.Failure -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            loading = false,
                            message = result.message,
                        )
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    loading = false,
                    message = exception.message ?: "Не удалось подключиться к кабинету",
                )
            }
        }
        return true
    }

    fun openPasswordChange() {
        if (isSessionBusy()) return
        // Busy до launch: повторный тап иначе запускает вторую загрузку формы.
        uiState = uiState.copy(
            passwordChangeBusy = true,
            passwordChangeMessage = null,
            passwordChangeForm = null,
        )
        sessionScope.launch {
            try {
                val form = readSession { repository.passwordChangeForm() }
                uiState = uiState.copy(passwordChangeBusy = false, passwordChangeForm = form)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    passwordChangeBusy = false,
                    passwordChangeMessage = exception.message ?: "Не удалось загрузить форму смены пароля",
                )
            }
        }
    }

    fun changePasswordInSession(
        current: String,
        newPassword: String,
        confirm: String,
        onChanged: (String) -> Unit,
    ) {
        // Как и в остальных изменяющих запросах, второй тап до перерисовки
        // не должен отправить форму смены пароля повторно.
        if (uiState.passwordChangeBusy) return
        val form = uiState.passwordChangeForm
        if (form == null) {
            uiState = uiState.copy(passwordChangeMessage = "Форма смены пароля ещё не загружена")
            return
        }
        val epoch = sessionEpoch
        val loginName = uiState.sessionLogin.orEmpty()
        // Busy до launch: кнопка ещё enabled, пока корутина не стартовала.
        uiState = uiState.copy(passwordChangeBusy = true, passwordChangeMessage = null)
        sessionScope.launch {
            try {
                when (
                    val result = withContext(NonCancellable) {
                        repository.changePasswordInSession(
                            form = form,
                            currentPassword = current,
                            newPassword = newPassword,
                            confirmPassword = confirm,
                            login = loginName,
                        )
                    }
                ) {
                    is PasswordChangeResult.Changed -> {
                        // Кабинет разорвал прежнюю сессию сразу после смены,
                        // поэтому клиент уже вышел и вошёл заново новым паролем.
                        // Сохраняем пароль в профиле и применяем новую сессию.
                        val saved = withContext(NonCancellable + Dispatchers.IO) {
                            saveProfileAfterLogin(loginName, newPassword, expectedEpoch = epoch)
                        }
                        val epochStillCurrent = withContext(NonCancellable) {
                            shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())
                        }
                        if (!epochStillCurrent) {
                            return@launch
                        }
                        if (!applySessionSuccess(loginName, newPassword, result.session, saved)) {
                            // Новый пароль уже действует, но профиль сохранить
                            // или сделать активным не удалось. Сессия без
                            // профиля оставила бы кабинет отвязанным от абонента.
                            loseSession("Пароль изменён, но не удалось сохранить профиль. Войдите снова.")
                            return@launch
                        }
                        // Главная сцена уже на экране и сама данные не перечитает:
                        // без этого история платежей и карточка профиля
                        // оставались бы пустыми до смены периода.
                        loadAll()
                        uiState = uiState.copy(successMessage = "Пароль успешно изменен")
                        onChanged(newPassword)
                    }

                    is PasswordChangeResult.Failure -> {
                        val epochStillCurrent = withContext(NonCancellable) {
                            shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())
                        }
                        if (!epochStillCurrent) {
                            return@launch
                        }
                        if (result.passwordChanged) {
                            // Пароль на сайте уже новый, но автоматический вход
                            // не удался. Сохраняем пароль и показываем экран
                            // входа вместо мёртвой сессии. Отмена корутины
                            // не должна потерять уже сменённый пароль.
                            withContext(NonCancellable + Dispatchers.IO) {
                                saveProfileAfterLogin(loginName, newPassword, expectedEpoch = epoch)
                            }
                            val stillCurrent = withContext(NonCancellable) { isCurrent(epoch) }
                            if (!stillCurrent) return@launch
                            loseSession(result.message)
                        } else {
                            uiState = uiState.copy(
                                passwordChangeBusy = false,
                                passwordChangeMessage = result.message,
                                // Если кабинет вернул форму заново, берём её
                                // актуальный CSRF, чтобы повторная попытка
                                // не упиралась в устаревший токен.
                                passwordChangeForm = result.form ?: uiState.passwordChangeForm,
                            )
                        }
                    }
                }
            } catch (exception: SessionExpiredException) {
                if (!shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Необрываемый POST мог завершиться уже после wipe/потери
                // сессии: не пишем сообщение и не снимаем busy чужой операции.
                if (!shouldApplyNonCancellableResult(isCurrent(epoch), isWipeActive())) return@launch
                uiState = uiState.copy(
                    passwordChangeBusy = false,
                    passwordChangeMessage = exception.message ?: "Не удалось сменить пароль",
                )
            }
        }
    }

    fun loadAll() {
        // Новости ВК не зависят от кабинета: запускаем их сразу, чтобы вкладка
        // не оставалась пустой, если запросы к кабинету временно не проходят.
        startVkPostsLoop()
        val from = uiState.periodFrom
        val to = uiState.periodTo
        val generation = ++loadGeneration
        sessionScope.launch {
            uiState = uiState.copy(loading = true, message = null)
            try {
                val data = readSession {
                    val dashboard = repository.dashboard()
                    val payments = repository.payments(from, to)
                    val profile = repository.profile()
                    val monthTotals = repository.invoiceMonthTotals()
                    LoadAllData(dashboard, payments, profile, monthTotals)
                }
                if (generation != loadGeneration) return@launch
                val (dashboard, payments, profile, monthTotals) = data
                uiState = uiState.copy(
                    loading = false,
                    balance = dashboard.balance,
                    accounts = dashboard.accounts,
                    payments = payments.items,
                    promisedPayments = payments.promised,
                    paymentsLoaded = true,
                    profile = profile,
                    monthPaymentsAmount = monthTotals.paymentsAmount,
                    monthSpendAmount = monthTotals.spendAmount,
                )
                updateActiveSnapshot(dashboard, payments, profile, generation)
            } catch (exception: SessionExpiredException) {
                if (generation == loadGeneration) {
                    loseSession("Сессия истекла. Войдите в кабинет снова.")
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (generation == loadGeneration) {
                    uiState = uiState.copy(
                        loading = false,
                        message = exception.message ?: "Не удалось загрузить данные кабинета",
                    )
                }
            }
        }
    }

    /** Меняет период истории и сразу обновляет список платежей. */
    fun setPeriod(from: String, to: String) {
        uiState = uiState.copy(periodFrom = from, periodTo = to)
        val generation = ++loadGeneration
        sessionScope.launch {
            uiState = uiState.copy(loading = true)
            try {
                val result = readSession {
                    val payments = repository.payments(from, to)
                    val monthTotals = repository.invoiceMonthTotals()
                    payments to monthTotals
                }
                if (generation != loadGeneration) return@launch
                uiState = uiState.copy(
                    loading = false,
                    payments = result.first.items,
                    promisedPayments = result.first.promised,
                    paymentsLoaded = true,
                    monthPaymentsAmount = result.second.paymentsAmount,
                    monthSpendAmount = result.second.spendAmount,
                )
            } catch (exception: SessionExpiredException) {
                if (generation == loadGeneration) {
                    loseSession("Сессия истекла. Войдите в кабинет снова.")
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (generation == loadGeneration) {
                    uiState = uiState.copy(
                        loading = false,
                        message = exception.message ?: "Не удалось загрузить историю платежей",
                    )
                }
            }
        }
    }

    fun openPaymentForm(suggestedSum: String? = null) {
        // Во время смены/добавления профиля форму открывать нельзя: она
        // загрузилась бы на ещё не сменившемся репозитории, а оплата после
        // завершения переключения ушла бы уже другому абоненту.
        if (isSessionBusy()) return
        uiState = uiState.copy(
            paymentForm = null,
            paymentSuggestedSum = suggestedSum,
            promisedInfo = null,
            paymentMessage = null,
            paymentMessageSuccess = false,
            // Загрузка формы тоже занимает paymentBusy, чтобы повторный тап
            // не запустил вторую форму и не подменил введённую сумму.
            paymentBusy = true,
        )
        sessionScope.launch {
            try {
                val form = readSession { repository.paymentForm() }
                uiState = uiState.copy(paymentForm = form, paymentBusy = false)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    paymentBusy = false,
                    paymentMessage = exception.message ?: "Не удалось загрузить форму оплаты",
                )
            }
        }.also { paymentJob = it }
    }

    fun openPromisedPayment() {
        if (isSessionBusy()) return
        uiState = uiState.copy(
            paymentForm = null,
            promisedInfo = null,
            paymentMessage = null,
            paymentMessageSuccess = false,
            paymentBusy = true,
        )
        sessionScope.launch {
            try {
                val info = readSession { repository.promisedPayment() }
                uiState = uiState.copy(promisedInfo = info, paymentBusy = false)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    paymentBusy = false,
                    paymentMessage = exception.message ?: "Не удалось загрузить обещанный платёж",
                )
            }
        }.also { paymentJob = it }
    }

    fun openSpending() {
        if (isSessionBusy() || uiState.spendingBusy) return
        uiState = uiState.copy(
            spendingForm = null,
            spendingRows = emptyList(),
            spendingPeriod = spendingCurrentMonth(),
            spendingBusy = true,
            spendingMessage = null,
            spendingApplied = false,
        )
        spendingJob = sessionScope.launch {
            try {
                val page = readSession { repository.invoiceCharges() }
                uiState = uiState.copy(
                    spendingForm = page.form,
                    spendingRows = page.rows,
                    spendingPeriod = page.form.period ?: uiState.spendingPeriod ?: spendingCurrentMonth(),
                    spendingBusy = false,
                    spendingApplied = page.rows.isNotEmpty(),
                    spendingMessage = null,
                )
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    spendingBusy = false,
                    spendingMessage = exception.message ?: "Не удалось загрузить расход средств",
                )
            }
        }
    }

    fun setSpendingPeriod(period: SpendingMonth) {
        uiState = uiState.copy(spendingPeriod = period)
    }

    fun applySpending() {
        val period = uiState.spendingPeriod ?: return
        if (uiState.spendingBusy) return
        val form = uiState.spendingForm
        uiState = uiState.copy(spendingBusy = true, spendingMessage = null)
        spendingJob = sessionScope.launch {
            try {
                val page = readSession {
                    repository.invoiceCharges(period, form?.agrmid, form?.vgid)
                }
                uiState = uiState.copy(
                    spendingForm = page.form.copy(
                        contract = page.form.contract ?: form?.contract,
                        agrmid = page.form.agrmid ?: form?.agrmid,
                        account = page.form.account ?: form?.account,
                        vgid = page.form.vgid ?: form?.vgid,
                    ),
                    spendingRows = page.rows,
                    spendingPeriod = page.form.period ?: period,
                    spendingBusy = false,
                    spendingApplied = true,
                    spendingMessage = null,
                )
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    spendingBusy = false,
                    spendingMessage = exception.message ?: "Не удалось загрузить расход средств",
                )
            }
        }
    }

    fun closeSpending() {
        if (spendingJob?.isActive == true) return
        uiState = uiState.copy(
            spendingForm = null,
            spendingRows = emptyList(),
            spendingPeriod = null,
            spendingBusy = false,
            spendingMessage = null,
            spendingApplied = false,
        )
    }

    fun openAvailableInternet() {
        if (isSessionBusy() || uiState.availableInternetBusy) return
        uiState = uiState.copy(
            availableInternetPage = null,
            availableInternetBusy = true,
            availableInternetMessage = null,
        )
        availableInternetJob = sessionScope.launch {
            try {
                val page = readSession { repository.availableInternetPage() }
                uiState = uiState.copy(
                    availableInternetPage = page,
                    availableInternetBusy = false,
                    availableInternetMessage = null,
                )
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    availableInternetBusy = false,
                    availableInternetMessage = exception.message
                        ?: "Не удалось загрузить страницу «Доступный интернет»",
                )
            }
        }
    }

    fun closeAvailableInternet() {
        // Отмена не шлёт кабинетный запрос: достаточно закрыть экран.
        // Уже ушедший GET страницы можно оборвать; подключение сюда не входит.
        if (availableInternetJob?.isActive == true && uiState.availableInternetBusy &&
            uiState.availableInternetPage != null
        ) {
            return
        }
        availableInternetJob?.cancel()
        availableInternetJob = null
        uiState = uiState.copy(
            availableInternetPage = null,
            availableInternetBusy = false,
            availableInternetMessage = null,
        )
    }

    fun connectAvailableInternet(onFinished: () -> Unit = {}) {
        if (uiState.availableInternetBusy) return
        uiState = uiState.copy(availableInternetBusy = true, availableInternetMessage = null)
        availableInternetJob = sessionScope.launch {
            try {
                // GET addSocialService, затем dashboard = account/index, как complete на сайте.
                val dashboard = readSession { repository.connectAvailableInternet() }
                uiState = uiState.copy(
                    availableInternetBusy = false,
                    availableInternetMessage = null,
                    availableInternetPage = null,
                    balance = dashboard.balance,
                    accounts = dashboard.accounts,
                )
                onFinished()
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    availableInternetBusy = false,
                    availableInternetMessage = exception.message
                        ?: "Не удалось открыть баланс после подключения",
                )
            }
        }
    }

    fun closePayment() {
        // Отправка денег уже в полёте: «Назад» не должен обнулять busy, иначе
        // экран открывается заново и платёж отправляется второй раз. Ответ
        // дождётся сама корутина: она снимет busy или откроет шлюз.
        if (paymentJob?.isActive == true) return
        uiState = uiState.copy(
            paymentForm = null,
            promisedInfo = null,
            paymentMessage = null,
            paymentMessageSuccess = false,
            paymentBusy = false,
            paymentGatewayUrl = null,
            paymentResultPending = false,
        )
    }

    fun openVoluntaryBlock() {
        if (isSessionBusy()) return
        // Форму перезапрашиваем при каждом открытии экрана: в кабинете могли
        // появиться новые блокировки, а дата начала и число доступных блокировок
        // могли измениться. Пока идёт обновление, показываем ранее загруженную.
        uiState = uiState.copy(
            voluntaryPreview = null,
            voluntaryBusy = true,
            voluntaryMessage = null,
            voluntaryCompleted = false,
        )
        sessionScope.launch {
            try {
                val form = readSession { repository.voluntaryBlockForm() }
                uiState = uiState.copy(voluntaryForm = form, voluntaryBusy = false)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    voluntaryBusy = false,
                    voluntaryMessage = exception.message ?: "Не удалось загрузить добровольную блокировку",
                )
            }
        }.also { voluntaryJob = it }
    }

    fun dismissVoluntaryPreview() {
        uiState = uiState.copy(voluntaryPreview = null)
    }

    // MARK: Смена тарифного плана

    fun checkTariffAvailability() {
        if (isSessionBusy() || uiState.tariffListBusy || uiState.tariffChangeBusy) return
        sessionScope.launch {
            try {
                readSession { repository.tariffChangeAccounts() }
                uiState = uiState.copy(tariffAvailable = true)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(tariffAvailable = false)
            }
        }
    }

    fun closeTariffScreens() {
        if (tariffJob?.isActive == true) return
        uiState = uiState.copy(
            tariffAccounts = emptyList(),
            tariffOptions = emptyList(),
            tariffVgid = null,
            tariffListMessage = null,
            selectedTariff = null,
            tariffChangeInfo = null,
            tariffChangeMessage = null,
            tariffChangeMessageSuccess = false,
            tariffAvailable = null,
        )
    }

    fun openTariffList() {
        if (isSessionBusy() || uiState.tariffListBusy) return
        uiState = uiState.copy(
            tariffListBusy = true,
            tariffListMessage = null,
        )
        sessionScope.launch {
            try {
                val accounts = readSession { repository.tariffChangeAccounts() }
                // step=1 отражает сессию: первый vgid — учётная запись активного
                // абонента (у других логинов будут свои).
                val options = readSession { repository.tariffOptions(vgid = accounts.first().vgid) }
                uiState = uiState.copy(
                    tariffAccounts = accounts,
                    tariffVgid = accounts.first().vgid,
                    tariffOptions = options,
                    tariffListBusy = false,
                )
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    tariffListBusy = false,
                    tariffListMessage = exception.message ?: "Не удалось загрузить тарифы",
                )
            }
        }.also { tariffJob = it }
    }

    /**
     * Повторное открытие формы подтверждения после смерти процесса:
     * vgid/tarid сохраняет экран, сама форма в модели уже пустая.
     */
    fun restoreTariffConfirm(vgid: String, tarid: String) {
        if (vgid.isBlank() || tarid.isBlank()) return
        if (uiState.tariffChangeInfo != null || uiState.tariffChangeBusy) return
        uiState = uiState.copy(tariffVgid = vgid)
        selectTariff(
            TariffOption(
                tarid = tarid,
                name = uiState.selectedTariff?.name.orEmpty(),
                description = "",
                fee = "",
            ),
        )
    }

    /** Повтор чтения профилей после разового сбоя EncryptedSharedPreferences. */
    fun retryUnreadableProfiles() {
        if (uiState.profileBusy || uiState.wipePending) return
        val epoch = sessionEpoch
        uiState = uiState.copy(profileBusy = true, message = null)
        viewModelScope.launch {
            val inspection = withContext(Dispatchers.IO) { profileStore.inspection() }
            if (!isCurrent(epoch)) return@launch
            applyInspection(inspection)
            uiState = uiState.copy(profileBusy = false)
            if (inspection.readable && !inspection.damaged) {
                val active = inspection.state.active
                if (active != null && uiState.token == null && uiState.pendingToken == null) {
                    login(active.login, active.password, auto = true, silent = true)
                }
            }
        }
    }

    fun selectTariff(option: TariffOption) {
        val vgid = uiState.tariffVgid
        if (isSessionBusy() || uiState.tariffChangeBusy || vgid.isNullOrEmpty()) return
        uiState = uiState.copy(
            selectedTariff = option,
            tariffChangeInfo = null,
            tariffChangeMessage = null,
            tariffChangeBusy = true,
        )
        sessionScope.launch {
            try {
                val info = readSession { repository.tariffChangeInfo(vgid = vgid, tarid = option.tarid) }
                uiState = uiState.copy(tariffChangeInfo = info, tariffChangeBusy = false)
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    tariffChangeBusy = false,
                    tariffChangeMessage = exception.message ?: "Не удалось открыть форму смены тарифа",
                )
            }
        }.also { tariffJob = it }
    }

    fun submitTariffChange(date: String) {
        val info = uiState.tariffChangeInfo
        if (isSessionBusy() || uiState.tariffChangeBusy || info == null) return
        uiState = uiState.copy(
            tariffChangeBusy = true,
            tariffChangeMessage = null,
        )
        sessionScope.launch {
            try {
                val message = readSession {
                    repository.submitTariffChange(vgid = info.vgid, tarid = info.tarid, date = date)
                }
                // Успех: сообщение показывает вкладка подтверждения (не красное).
                uiState = uiState.copy(
                    tariffChangeBusy = false,
                    tariffOptions = emptyList(),
                    tariffChangeMessage = message,
                    tariffChangeMessageSuccess = true,
                )
            } catch (exception: SessionExpiredException) {
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    tariffChangeBusy = false,
                    tariffChangeMessage = exception.message ?: "Не удалось запланировать смену тарифа",
                )
            }
        }.also { tariffJob = it }
    }

    /** Каталог «Другие доступные тарифы»: загрузка подборок из VK-маркета. */
    fun openMarketAlbums() {
        if (uiState.marketAlbumsBusy || uiState.marketProductsBusy) return
        uiState = uiState.copy(
            marketAlbumsBusy = true,
            marketAlbumsMessage = null,
        )
        sessionScope.launch {
            try {
                val albums = repository.marketAlbums()
                uiState = uiState.copy(
                    marketAlbums = albums,
                    marketAlbumsBusy = false,
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    marketAlbumsBusy = false,
                    marketAlbumsMessage = exception.message ?: "Не удалось загрузить каталог",
                )
            }
        }.also { marketJob = it }
    }

    /** Товары выбранной подборки: загрузка при открытии экрана. */
    fun openMarketAlbum(album: MarketAlbum) = loadMarketProducts(album.id, album.title)

    /** Повтор после ошибки на экране товаров: та же подборка. */
    fun retryMarketProducts() {
        val albumId = uiState.marketAlbumId ?: return
        val albumTitle = uiState.marketAlbumTitle
        loadMarketProducts(albumId, albumTitle)
    }

    private fun loadMarketProducts(albumId: String, albumTitle: String?) {
        if (uiState.marketAlbumsBusy || uiState.marketProductsBusy) return
        uiState = uiState.copy(
            marketAlbumId = albumId,
            marketAlbumTitle = albumTitle,
            marketProducts = emptyList(),
            marketProductsBusy = true,
            marketProductsMessage = null,
            marketProduct = null,
        )
        sessionScope.launch {
            try {
                val products = repository.marketProducts(albumId)
                uiState = uiState.copy(
                    marketProducts = products,
                    marketProductsBusy = false,
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    marketProductsBusy = false,
                    marketProductsMessage = exception.message ?: "Не удалось загрузить тарифы",
                )
            }
        }.also { marketJob = it }
    }

    /** Детальный экран товара: данные уже в состоянии, сеть не нужна. */
    fun openMarketProduct(product: MarketProduct) {
        uiState = uiState.copy(marketProduct = product)
    }

    /** Выход с экранов каталога: состояние сбрасываем целиком. */
    fun closeMarketScreens() {
        if (marketJob?.isActive == true) return
        uiState = uiState.copy(
            marketAlbums = emptyList(),
            marketAlbumsBusy = false,
            marketAlbumsMessage = null,
            marketAlbumId = null,
            marketAlbumTitle = null,
            marketProducts = emptyList(),
            marketProductsBusy = false,
            marketProductsMessage = null,
            marketProduct = null,
        )
    }

    // --- Подключение: заявка «Стать клиентом» и «Проверка возможности подключения». ---

    /** Вход на экран заявки: сбрасываем прошлое состояние формы. */
    fun openLeadForm() {
        uiState = uiState.copy(
            leadBusy = false,
            leadDone = false,
            leadMessage = null,
        )
    }

    /** Вход на экран проверки: адреса всегда тянутся с сайта заново. */
    fun openConnectionCheck() {
        uiState = uiState.copy(
            checkStreets = emptyList(),
            checkStreetsBusy = false,
            checkStreetsMessage = null,
            checkAddressDb = null,
            checkBusy = false,
            checkDone = false,
            checkMessage = null,
        )
        loadConnectionCheckData()
    }

    fun retryConnectionCheckData() = loadConnectionCheckData()

    private fun loadConnectionCheckData() {
        if (uiState.checkStreetsBusy) return
        uiState = uiState.copy(checkStreetsBusy = true, checkStreetsMessage = null)
        connectJob?.cancel()
        connectJob = sessionScope.launch {
            try {
                val streets = connectClient.streets()
                val db = connectClient.addressDb()
                uiState = uiState.copy(
                    checkStreets = streets,
                    checkAddressDb = db,
                    checkStreetsBusy = false,
                    checkStreetsMessage = null,
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                uiState = uiState.copy(
                    checkStreetsBusy = false,
                    checkStreetsMessage = exception.message
                        ?: "Не удалось загрузить адреса. Проверьте интернет и попробуйте ещё раз.",
                )
            }
        }
    }

    /** Отправка заявки «Оставить заявку» (Имя + Телефон). */
    fun submitLead(name: String, phone: String) {
        if (uiState.leadBusy) return
        uiState = uiState.copy(leadBusy = true, leadMessage = null)
        connectJob?.cancel()
        connectJob = sessionScope.launch {
            submitConnect(
                onSuccess = { uiState = uiState.copy(leadBusy = false, leadDone = true, leadMessage = null) },
                onError = { text -> uiState = uiState.copy(leadBusy = false, leadMessage = text) },
            ) { token ->
                connectClient.submitLead(name = name, phone = phone, captchaToken = token)
            }
        }
    }

    /** Отправка «Проверки возможности подключения». */
    fun submitConnectionCheck(street: String, building: String, flat: String, name: String, phone: String) {
        if (uiState.checkBusy) return
        uiState = uiState.copy(checkBusy = true, checkMessage = null)
        connectJob?.cancel()
        connectJob = sessionScope.launch {
            submitConnect(
                onSuccess = { uiState = uiState.copy(checkBusy = false, checkDone = true, checkMessage = null) },
                onError = { text -> uiState = uiState.copy(checkBusy = false, checkMessage = text) },
            ) { token ->
                connectClient.submitConnectionCheck(
                    street = street,
                    building = building,
                    flat = flat,
                    name = name,
                    phone = phone,
                    captchaToken = token,
                )
            }
        }
    }

    private suspend fun submitConnect(
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        send: suspend (String) -> FormSubmitResult,
    ) {
        try {
            val token = captchaTokens.token()
            if (token == null) {
                onError("Не удалось пройти проверку защиты. Попробуйте ещё раз.")
                return
            }
            val result = send(token)
            if (result.success) {
                onSuccess()
            } else {
                onError(result.message ?: "Не удалось отправить заявку. Попробуйте позже.")
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            onError(exception.message ?: "Не удалось отправить заявку. Проверьте интернет и попробуйте ещё раз.")
        }
    }

    /** Выход с экранов подключения: состояние формы и загрузка сбрасываются. */
    fun closeConnectScreens() {
        connectJob?.cancel()
        uiState = uiState.copy(
            leadBusy = false,
            leadDone = false,
            leadMessage = null,
            checkStreets = emptyList(),
            checkStreetsBusy = false,
            checkStreetsMessage = null,
            checkAddressDb = null,
            checkBusy = false,
            checkDone = false,
            checkMessage = null,
        )
    }

    fun closeVoluntaryBlock() {
        // Подтверждение блокировки уже в полёте: «Назад» не должен обнулять
        // busy, иначе подтверждение можно отправить второй раз и израсходовать
        // ещё одну доступную блокировку.
        if (voluntaryJob?.isActive == true) return
        uiState = uiState.copy(
            voluntaryForm = null,
            voluntaryPreview = null,
            voluntaryBusy = false,
            voluntaryMessage = null,
            voluntaryCompleted = false,
        )
    }

    fun submitVoluntaryBlock(startDate: String, endDate: String, duration: Int) {
        if (uiState.voluntaryBusy) return
        val form = uiState.voluntaryForm ?: return
        val epoch = sessionEpoch
        // Busy до launch: второй тап до перерисовки иначе отправит форму ещё раз.
        uiState = uiState.copy(
            voluntaryBusy = true,
            voluntaryMessage = null,
            voluntaryCompleted = false,
        )
        sessionScope.launch {
            uiState = uiState.copy(
                voluntaryBusy = true,
                voluntaryMessage = null,
                voluntaryCompleted = false,
            )
            try {
                val client = repository
                when (val result = client.submitVoluntaryBlock(form, startDate, endDate, duration)) {
                    is VoluntaryBlockResult.NeedConfirm -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(voluntaryPreview = result.preview, voluntaryBusy = false)
                    }
                    is VoluntaryBlockResult.Success -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            voluntaryBusy = false,
                            voluntaryCompleted = true,
                            voluntaryMessage = result.message,
                        )
                    }
                    is VoluntaryBlockResult.Failure -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(voluntaryBusy = false, voluntaryMessage = result.message)
                    }
                }
            } catch (exception: SessionExpiredException) {
                if (!isCurrent(epoch)) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    voluntaryBusy = false,
                    voluntaryMessage = exception.message ?: "Не удалось назначить блокировку",
                )
            }
        }.also { voluntaryJob = it }
    }

    fun confirmVoluntaryBlock() {
        // Подтверждение создаёт реальную блокировку: второй запрос мог бы
        // израсходовать ещё одну доступную блокировку.
        if (uiState.voluntaryBusy) return
        val preview = uiState.voluntaryPreview ?: return
        val epoch = sessionEpoch
        uiState = uiState.copy(voluntaryBusy = true, voluntaryMessage = null)
        sessionScope.launch {
            uiState = uiState.copy(voluntaryBusy = true, voluntaryMessage = null)
            try {
                val client = repository
                when (val result = client.confirmVoluntaryBlock(preview)) {
                    is VoluntaryBlockResult.NeedConfirm -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(voluntaryPreview = result.preview, voluntaryBusy = false)
                    }
                    is VoluntaryBlockResult.Success -> {
                        if (!isCurrent(epoch)) return@launch
                        val refreshed = attemptOrNull { repository.voluntaryBlockForm() }
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(
                            voluntaryBusy = false,
                            voluntaryPreview = null,
                            voluntaryForm = refreshed ?: uiState.voluntaryForm,
                            voluntaryCompleted = true,
                            voluntaryMessage = result.message,
                        )
                    }
                    is VoluntaryBlockResult.Failure -> {
                        if (!isCurrent(epoch)) return@launch
                        uiState = uiState.copy(voluntaryBusy = false, voluntaryMessage = result.message)
                    }
                }
            } catch (exception: SessionExpiredException) {
                if (!isCurrent(epoch)) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    voluntaryBusy = false,
                    voluntaryMessage = exception.message ?: "Не удалось подтвердить блокировку",
                )
            }
        }.also { voluntaryJob = it }
    }

    fun submitPayment(sum: String, email: String) {
        // Кнопка блокируется на время отправки, но повторный тап может прийти
        // до перерисовки: не создаём вторую платёжную сессию.
        if (uiState.paymentBusy) return
        val epoch = sessionEpoch
        val profileId = uiState.activeProfileId ?: LEGACY_PROFILE_ID
        // Busy ставим синхронно: иначе второй тап успевает стартовать
        // ещё один POST до первого кадра корутины.
        uiState = uiState.copy(
            paymentBusy = true,
            paymentMessage = null,
            paymentMessageSuccess = false,
        )
        sessionScope.launch {
            try {
                // POST и запись заявки нельзя бросать отменой: кабинет уже
                // мог создать платёжную сессию.
                val url = withContext(NonCancellable) {
                    val submitted = repository.submitPayment(sum, email)
                    if (shouldRememberPendingPayment(isWipeActive())) {
                        rememberPendingPayment(sum, profileId)
                    }
                    submitted
                }
                if (!shouldPublishPaymentGateway(isCurrent(epoch), isWipeActive())) {
                    if (isCurrent(epoch)) {
                        uiState = uiState.copy(paymentBusy = false)
                    }
                    return@launch
                }
                uiState = uiState.copy(paymentBusy = false, paymentGatewayUrl = url)
            } catch (exception: SessionExpiredException) {
                if (!isCurrent(epoch)) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    paymentBusy = false,
                    paymentMessage = exception.message ?: "Не удалось начать оплату",
                )
            }
        }.also { paymentJob = it }
    }

    private fun clearPendingPayment(profileId: String) {
        val store = NotificationStateStore(getApplication(), profileId)
        synchronized(notificationStateLock) {
            store.pendingPaymentSum = null
            store.pendingPaymentStartedAt = 0L
        }
    }

    /** Заявка ждёт зачисления: сумма и время отправки хранятся в состоянии абонента. */
    private fun rememberPendingPayment(
        sum: String,
        profileId: String = uiState.activeProfileId ?: LEGACY_PROFILE_ID,
    ) {
        if (!shouldRememberPendingPayment(isWipeActive())) return
        val store = NotificationStateStore(getApplication(), profileId)
        // Под тем же lock, что и wipe: иначе заявка могла записаться уже
        // после очистки данных и пережить полный выход.
        synchronized(notificationStateLock) {
            if (!shouldRememberPendingPayment(isWipeActive())) return
            store.pendingPaymentSum = sum.trim()
            store.pendingPaymentStartedAt = System.currentTimeMillis()
        }
        // Новая заявка — экран результата снова можно показывать.
        resultDismissed = false
        // Если приложение закроют до проверки при возвращении, догонит воркер.
        PaymentCheckWorker.start(getApplication())
    }

    /**
     * Окно оплаты закрыто (кнопкой, системной навигацией или возвратом шлюза
     * на домен кабинета): сразу проверяем историю — зачисление могло пройти
     * уже сейчас, а дальше заявку догонит PaymentCheckWorker.
     *
     * [progressed] — пользователь уходил со стартовой страницы шлюза (жал
     * «Оплатить», попадал на 3-D Secure). Если нет — оплаты, скорее всего,
     * не было: экран результата не показываем, заявку оставляем тихо (её
     * закроет тихая проверка при возвращении в приложение или срок жизни).
     */
    fun paymentWindowClosed(progressed: Boolean) {
        uiState = uiState.copy(
            paymentGatewayUrl = null,
            // Пока ждём итог, deep-link не применяем: иначе закрытие
            // экрана результата вернуло бы вкладку на «Баланс».
            paymentResultPending = progressed,
        )
        if (!progressed) {
            clearPendingPayment(uiState.activeProfileId ?: LEGACY_PROFILE_ID)
            return
        }
        checkPendingCredit()
        // Проверка даже не стартовала: итог не появится, deep-link больше не держим.
        if (creditCheckJob?.isActive != true && uiState.paymentResult == null) {
            uiState = uiState.copy(paymentResultPending = false)
        }
    }

    /**
     * Проверка заявки на зачисление. При зачислении сразу тянет свежий
     * дашборд — вкладка «Баланс» не должна показывать старое до перезапуска.
     */
    private fun checkPendingCredit() {
        // Без активной сессии проверять нечем: холодный старт сначала логинится.
        if (uiState.token == null) return
        // Две параллельные проверки могли бы опубликовать результат наперегонки.
        if (creditCheckJob?.isActive == true || quietCreditJob?.isActive == true) return
        val profileId = uiState.activeProfileId ?: LEGACY_PROFILE_ID
        val store = NotificationStateStore(getApplication(), profileId)
        val startedAt = synchronized(notificationStateLock) { store.pendingPaymentStartedAt }
        if (startedAt == 0L) return
        if (pendingPaymentExpired(startedAt, System.currentTimeMillis(), PAYMENT_PENDING_TTL_MS)) {
            // Срок истёк: не показываем «не зачислено» и не запускаем опрос.
            synchronized(notificationStateLock) {
                if (store.pendingPaymentStartedAt == startedAt) {
                    store.pendingPaymentSum = null
                    store.pendingPaymentStartedAt = 0L
                }
            }
            return
        }
        val attemptSum = store.pendingPaymentSum
        val epoch = sessionEpoch
        creditCheckJob = sessionScope.launch {
            var credited: Payment? = null
            var balanceText: String? = null
            try {
                try {
                    val payments = readSession { repository.paymentHistory() }
                    if (pendingPaymentExpired(startedAt, System.currentTimeMillis(), PAYMENT_PENDING_TTL_MS)) {
                        synchronized(notificationStateLock) {
                            if (store.pendingPaymentStartedAt == startedAt) {
                                store.pendingPaymentSum = null
                                store.pendingPaymentStartedAt = 0L
                            }
                        }
                        return@launch
                    }
                    synchronized(notificationStateLock) {
                        // Пока шёл запрос, заявку могли уже закрыть (опрос,
                        // воркер): не публикуем по ней устаревший «не зачислено».
                        if (store.pendingPaymentStartedAt != startedAt) return@launch
                        val match = matchPendingPayment(
                            payments = payments,
                            seenKeys = store.seenPaymentKeys,
                            startedAt = startedAt,
                            expectedSum = attemptSum,
                        )
                        if (match != null) {
                            credited = match
                        }
                    }
                    if (credited != null) {
                        val dashboard = readSession { repository.dashboard() }
                        // Пока шёл запрос, сессию могли сменить или закрыть.
                        // Заявку до показа результата не гасим: иначе зачисление
                        // пропадёт вместе с устаревшей сессией.
                        if (!shouldClearPendingAfterCredit(isCurrent(epoch), shown = true)) return@launch
                        synchronized(notificationStateLock) {
                            if (store.pendingPaymentStartedAt == startedAt) {
                                store.seenPaymentKeys = seenKeysAfterShownPayment(
                                    store.seenPaymentKeys,
                                    credited,
                                )
                                store.pendingPaymentSum = null
                                store.pendingPaymentStartedAt = 0L
                            }
                        }
                        balanceText = listOfNotNull(
                            dashboard.balance.balance,
                            dashboard.balance.currency,
                        ).filter { it.isNotBlank() }.joinToString(" ")
                        // Баланс в состоянии тоже обновляем: вкладка «Баланс»
                        // под результатом должна показывать свежую сумму.
                        uiState = uiState.copy(
                            balance = dashboard.balance,
                            accounts = dashboard.accounts,
                        )
                    }
                } catch (exception: SessionExpiredException) {
                    loseSession("Сессия истекла. Войдите в кабинет снова.")
                    return@launch
                } catch (exception: PasswordChangeRequiredException) {
                    // Кабинет требует смену пароля: экран уже открыт, опрос не нужен.
                    return@launch
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    // Проверка не удалась — заявка осталась, воркер догонит её сам.
                }
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    paymentResult = PaymentResult(
                        credited = credited != null,
                        amount = credited?.amount?.trim().orEmpty().ifBlank { attemptSum },
                        balance = balanceText,
                    ),
                    paymentResultPending = false,
                )
                if (credited == null) {
                    // Пока экран результата открыт — проверяем каждые 10 секунд.
                    startCreditPolling(startedAt, profileId)
                }
            } finally {
                // Итог не показали: не оставляем deep-link ждать закрытый экран.
                if (uiState.paymentResult == null && uiState.paymentResultPending) {
                    uiState = uiState.copy(paymentResultPending = false)
                }
            }
        }
    }

    /**
     * Опрос зачисления, пока открыт экран результата: платёж появился —
     * экран живо превращается в «Выполнен» с обновлённым балансом.
     * Экран закрыли — проверку останавливаем (см. dismissPaymentResult).
     */
    private fun startCreditPolling(startedAt: Long, profileId: String) {
        resultPollJob?.cancel()
        resultPollJob = sessionScope.launch {
            val store = NotificationStateStore(getApplication(), profileId)
            val profile = uiState.activeProfile
            val pollDeadline = System.currentTimeMillis() + PAYMENT_POLL_MAX_MS
            // Опрашиваем, пока открыто окно: закрытие экрана отменяет корутину.
            while (isActive && uiState.paymentResult != null) {
                delay(PAYMENT_POLL_INTERVAL_MS)
                if (!isActive || uiState.paymentResult == null) break
                // Абонента сменили, заявка просрочена или опрос исчерпал
                // отведённое время: этот цикл больше не про неё.
                if ((uiState.activeProfileId ?: LEGACY_PROFILE_ID) != profileId) break
                if (System.currentTimeMillis() - startedAt >= PAYMENT_PENDING_TTL_MS) break
                if (System.currentTimeMillis() >= pollDeadline) break
                // Смена пароля: POST-логин каждые 10 секунд бессмыслен.
                if (uiState.pendingToken != null) break
                try {
                    val payments = readSession { repository.paymentHistory() }
                    var credited: Payment? = null
                    synchronized(notificationStateLock) {
                        if (store.pendingPaymentStartedAt != startedAt) break
                        val match = matchPendingPayment(
                            payments = payments,
                            seenKeys = store.seenPaymentKeys,
                            startedAt = startedAt,
                            expectedSum = store.pendingPaymentSum,
                        )
                        if (match != null) {
                            credited = match
                        }
                    }
                    if (credited != null) {
                        val dashboard = readSession { repository.dashboard() }
                        // Абонента могли сменить, пока шёл запрос.
                        if ((uiState.activeProfileId ?: LEGACY_PROFILE_ID) != profileId) break
                        val balanceText = listOfNotNull(
                            dashboard.balance.balance,
                            dashboard.balance.currency,
                        ).filter { it.isNotBlank() }.joinToString(" ")
                        uiState = uiState.copy(
                            balance = dashboard.balance,
                            accounts = dashboard.accounts,
                            paymentResult = PaymentResult(
                                credited = true,
                                amount = credited?.amount?.trim().orEmpty(),
                                balance = balanceText,
                            ),
                        )
                        // Показ под тем же lock, что и wipe: иначе уведомление
                        // могло появиться после очистки данных абонента.
                        val master = NotificationStateStore(getApplication()).preferences().master
                        val shown = synchronized(notificationStateLock) {
                            if (WipeState.isPending(getApplication())) {
                                false
                            } else if (!master) {
                                true
                            } else {
                                AppNotifications.showPaymentCredited(
                                    context = getApplication(),
                                    profileId = profileId,
                                    contract = profile?.contract ?: profileId,
                                    address = profile?.address,
                                    amount = parseMoney(credited?.amount),
                                )
                            }
                        }
                        if (shown) {
                            synchronized(notificationStateLock) {
                                if (store.pendingPaymentStartedAt == startedAt) {
                                    store.seenPaymentKeys = seenKeysAfterShownPayment(
                                        store.seenPaymentKeys,
                                        credited,
                                    )
                                    store.pendingPaymentSum = null
                                    store.pendingPaymentStartedAt = 0L
                                }
                            }
                        }
                        break
                    }
                } catch (exception: SessionExpiredException) {
                    loseSession("Сессия истекла. Войдите в кабинет снова.")
                    break
                } catch (exception: PasswordChangeRequiredException) {
                    break
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    // Одиночный сбой сети — следующий тик повторит.
                }
            }
            resultPollJob = null
        }
    }

    /** Итоговый экран закрыт — возвращаемся на вкладку «Баланс». */
    fun dismissPaymentResult() {
        resultDismissed = true
        resultPollJob?.cancel()
        resultPollJob = null
        uiState = uiState.copy(paymentResult = null, paymentResultPending = false)
        // Фоновую проверку не отменяем: если зачисление придёт позже,
        // именно воркер покажет подтверждение.
    }

    /** Приложение вернулось на передний план: заявка могла ждать зачисления,
     *  пока процесс был закрыт, — проверяем сразу и обновляем баланс. */
    fun onAppResumed() {
        // Тап по уведомлению: сначала восстанавливаем сессию и открываем
        // запрошенную вкладку — проверка заявки на оплату может вызвать
        // потерю сессии и перезаписать навигацию.
        if (uiState.notificationOpenPending) return
        // Окно оплаты открыто: проверку выполнит его закрытие.
        if (uiState.paymentGatewayUrl != null) return
        // Экран результата уже опрашивает зачисление сам.
        if (resultPollJob?.isActive == true) return
        if (resultDismissed) {
            // Экран закрывали сами: тихая проверка без показа результата.
            quietCreditCheck()
            return
        }
        checkPendingCredit()
    }

    /**
     * Тихая проверка после закрытого экрана результата: при зачислении
     * обновляем баланс и показываем уведомление, экран не открываем заново.
     */
    private fun quietCreditCheck() {
        if (quietCreditJob?.isActive == true) return
        if (creditCheckJob?.isActive == true) return
        val profileId = uiState.activeProfileId ?: LEGACY_PROFILE_ID
        val store = NotificationStateStore(getApplication(), profileId)
        val startedAt = synchronized(notificationStateLock) { store.pendingPaymentStartedAt }
        if (startedAt == 0L || uiState.token == null) return
        val epoch = sessionEpoch
        quietCreditJob = sessionScope.launch {
            try {
                val now = System.currentTimeMillis()
                if (pendingPaymentExpired(startedAt, now, PAYMENT_PENDING_TTL_MS)) {
                    // Срок истёк: шлюз, скорее всего, покинули без оплаты.
                    if (!isCurrent(epoch)) return@launch
                    synchronized(notificationStateLock) {
                        if (store.pendingPaymentStartedAt == startedAt) {
                            store.pendingPaymentSum = null
                            store.pendingPaymentStartedAt = 0L
                        }
                    }
                    return@launch
                }
                val payments = readSession { repository.paymentHistory() }
                if (!isCurrent(epoch)) return@launch
                if (pendingPaymentExpired(startedAt, System.currentTimeMillis(), PAYMENT_PENDING_TTL_MS)) {
                    synchronized(notificationStateLock) {
                        if (store.pendingPaymentStartedAt == startedAt) {
                            store.pendingPaymentSum = null
                            store.pendingPaymentStartedAt = 0L
                        }
                    }
                    return@launch
                }
                var credited: Payment? = null
                synchronized(notificationStateLock) {
                    if (store.pendingPaymentStartedAt != startedAt) return@launch
                    credited = matchPendingPayment(
                        payments = payments,
                        seenKeys = store.seenPaymentKeys,
                        startedAt = startedAt,
                        expectedSum = store.pendingPaymentSum,
                    )
                }
                if (credited != null) {
                    val dashboard = readSession { repository.dashboard() }
                    if (!isCurrent(epoch)) return@launch
                    uiState = uiState.copy(
                        balance = dashboard.balance,
                        accounts = dashboard.accounts,
                    )
                    val profile = uiState.activeProfile
                    val master = NotificationStateStore(getApplication()).preferences().master
                    val shown = synchronized(notificationStateLock) {
                        if (WipeState.isPending(getApplication())) {
                            false
                        } else if (!master) {
                            true
                        } else {
                            AppNotifications.showPaymentCredited(
                                context = getApplication(),
                                profileId = profileId,
                                contract = profile?.contract ?: profileId,
                                address = profile?.address,
                                amount = parseMoney(credited?.amount),
                            )
                        }
                    }
                    if (shown) {
                        if (!isCurrent(epoch)) return@launch
                        synchronized(notificationStateLock) {
                            if (store.pendingPaymentStartedAt == startedAt) {
                                store.seenPaymentKeys = seenKeysAfterShownPayment(
                                    store.seenPaymentKeys,
                                    credited,
                                )
                                store.pendingPaymentSum = null
                                store.pendingPaymentStartedAt = 0L
                            }
                        }
                    }
                }
            } catch (exception: SessionExpiredException) {
                // Тихая проверка не должна ронять сессию: воркер повторит.
                if (!isCurrent(epoch)) return@launch
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Одиночный сбой — не критично.
                if (!isCurrent(epoch)) return@launch
            }
        }
    }

    fun submitPromisedPayment(sum: String) {
        // Обещанный платёж проводится сразу: повторный запрос недопустим.
        if (uiState.paymentBusy) return
        val info = uiState.promisedInfo
        if (info == null) {
            uiState = uiState.copy(paymentMessage = "Данные обещанного платежа не загружены")
            return
        }
        val epoch = sessionEpoch
        uiState = uiState.copy(
            paymentBusy = true,
            paymentMessage = null,
            paymentMessageSuccess = false,
        )
        sessionScope.launch {
            try {
                withContext(NonCancellable) {
                    repository.submitPromisedPayment(info, sum)
                }
                if (!isCurrent(epoch) || isWipeActive()) {
                    if (isCurrent(epoch)) {
                        uiState = uiState.copy(paymentBusy = false)
                    }
                    return@launch
                }
                // Платёж уже проведён: ошибка последующего обновления истории
                // не должна выглядеть как неудачная оплата и провоцировать повтор.
                uiState = uiState.copy(
                    paymentBusy = false,
                    paymentMessage = "Обещанный платеж успешно проведен",
                    paymentMessageSuccess = true,
                )
                val result = attemptOrNull {
                    repository.payments(uiState.periodFrom, uiState.periodTo)
                }
                if (!isCurrent(epoch)) return@launch
                if (result != null) {
                    uiState = uiState.copy(
                        payments = result.items,
                        promisedPayments = result.promised,
                    )
                }
            } catch (exception: SessionExpiredException) {
                if (!isCurrent(epoch)) return@launch
                loseSession("Сессия истекла. Войдите в кабинет снова.")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    paymentBusy = false,
                    paymentMessage = exception.message ?: "Не удалось провести обещанный платеж",
                )
            }
        }.also { paymentJob = it }
    }

    // ---- Профили ---------------------------------------------------------

    /** Копия сырой повреждённой записи остаётся в EncryptedSharedPreferences. */
    fun saveDamagedProfilesCopy() {
        runProfileRecovery(
            io = {
                if (!profileStore.saveDamagedCopy()) {
                    RecoveryOutcome(
                        inspection = profileStore.inspection(),
                        message = "Не удалось сохранить копию. Повреждённые данные не изменены.",
                    )
                } else {
                    RecoveryOutcome(
                        inspection = profileStore.inspection(),
                        message = "Копия сохранена в зашифрованном хранилище приложения.",
                    )
                }
            },
        )
    }

    /** Оставить уцелевших абонентов и снова разрешить запись. */
    fun continueWithoutDamagedProfiles() {
        runProfileRecovery(
            io = {
                val inspection = profileStore.continueWithoutDamaged()
                if (inspection == null) {
                    RecoveryOutcome(
                        inspection = profileStore.inspection(),
                        message = "Не удалось продолжить: повреждённые данные не изменены.",
                    )
                } else {
                    RecoveryOutcome(inspection = inspection, autoLogin = true)
                }
            },
        )
    }

    /** Сбросить повреждённый список. Сырая копия предварительно сохраняется. */
    fun resetDamagedProfiles() {
        runProfileRecovery(
            io = {
                val inspection = profileStore.resetDamaged()
                if (inspection == null) {
                    RecoveryOutcome(
                        inspection = profileStore.inspection(),
                        message = "Не удалось сбросить список. Повреждённые данные не изменены.",
                    )
                } else {
                    RecoveryOutcome(inspection = inspection)
                }
            },
        )
    }

    /** Откат к предыдущей записи или к сохранённой копии. */
    fun restoreDamagedProfiles() {
        runProfileRecovery(
            io = {
                val inspection = profileStore.rollbackDamaged()
                if (inspection == null) {
                    RecoveryOutcome(
                        inspection = profileStore.inspection(),
                        message = "Не удалось восстановить копию.",
                    )
                } else {
                    RecoveryOutcome(
                        inspection = inspection,
                        autoLogin = !inspection.damaged,
                    )
                }
            },
        )
    }

    private data class RecoveryOutcome(
        val inspection: ProfileInspection,
        val message: String? = null,
        val autoLogin: Boolean = false,
    )

    private fun runProfileRecovery(io: () -> RecoveryOutcome) {
        if (uiState.profileRecoveryBusy || uiState.wipePending) return
        val epoch = sessionEpoch
        uiState = uiState.copy(profileRecoveryBusy = true, profileRecoveryMessage = null)
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                writeIfNotWiping { io() }
            }
            // Полный выход мог сменить эпоху и очистить хранилище, пока шла
            // запись: не применяем старую инспекцию, не логинимся по старому
            // паролю и не снимаем чужой profileRecoveryBusy.
            if (!isCurrent(epoch)) return@launch
            if (outcome == null) {
                uiState = uiState.copy(profileRecoveryBusy = false)
                return@launch
            }
            applyInspection(outcome.inspection)
            uiState = uiState.copy(
                profileRecoveryBusy = false,
                profileRecoveryMessage = outcome.message,
            )
            if (outcome.autoLogin) maybeAutoLoginAfterRecovery(outcome.inspection)
        }
    }

    private fun applyInspection(inspection: ProfileInspection) {
        uiState = uiState.copy(
            savedProfiles = inspection.state.profiles,
            activeProfileId = inspection.state.activeId,
            profilesDamaged = inspection.damaged,
            profilesCanRollback = inspection.canRollback,
            profilesCopySaved = inspection.copySaved,
            profilesUnreadable = !inspection.readable,
            profilesLoaded = true,
        )
        if (inspection.state.profiles.isNotEmpty()) {
            VidikonSyncWorker.schedule(getApplication())
        }
    }

    private fun maybeAutoLoginAfterRecovery(inspection: ProfileInspection) {
        val active = inspection.state.active ?: return
        if (uiState.token != null || uiState.pendingToken != null) return
        if (uiState.loading || uiState.profileBusy) return
        login(active.login, active.password, auto = true)
    }

    /** Переключение на сохранённый профиль. Ошибка оставляет текущую сессию. */
    fun switchProfile(id: String, silent: Boolean = false): Boolean {
        if (uiState.profilesDamaged) {
            if (!silent) {
                uiState = uiState.copy(profileMessage = DAMAGED_PROFILES_WRITE_BLOCKED)
            }
            return false
        }
        if (uiState.profileBusy) return false
        if (isSessionBusy()) {
            if (!silent) {
                uiState = uiState.copy(profileMessage = "Дождитесь завершения текущей операции")
            }
            return false
        }
        // Чтение зашифрованного хранилища — только в фоне, не на главном потоке.
        val epoch = sessionEpoch
        uiState = uiState.copy(profileBusy = true, profileMessage = null)
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { profileStore.load() }
            if (!isCurrent(epoch)) return@launch
            if (state == null) {
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = if (silent) null else "Не удалось прочитать сохранённые профили",
                )
                return@launch
            }
            val target = state.profiles.firstOrNull { it.id == id }
            if (target == null) {
                uiState = uiState.copy(profileBusy = false)
                return@launch
            }
            if (target.id == state.activeId && uiState.token != null) {
                uiState = uiState.copy(profileBusy = false)
                return@launch
            }
            if (!isCurrent(epoch)) return@launch
            startProfileSession(target, silent = silent)
        }
        return true
    }

    /** Добавление профиля: вход временным клиентом, затем переключение на него. */
    fun addProfile(login: String, password: String) {
        if (uiState.profilesDamaged) {
            uiState = uiState.copy(profileMessage = DAMAGED_PROFILES_WRITE_BLOCKED)
            return
        }
        if (uiState.profileBusy) return
        if (isSessionBusy()) {
            uiState = uiState.copy(profileMessage = "Дождитесь завершения текущей операции")
            return
        }
        val cleanLogin = login.trim()
        if (cleanLogin.isEmpty() || password.isEmpty()) {
            uiState = uiState.copy(profileMessage = "Введите логин и пароль")
            return
        }
        val epoch = sessionEpoch
        uiState = uiState.copy(profileBusy = true, profileMessage = null)
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { profileStore.load() }
            if (!isCurrent(epoch)) return@launch
            if (state == null) {
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = "Не удалось прочитать сохранённые профили",
                )
                return@launch
            }
            val normalized = ProfileRules.normalizeLogin(cleanLogin)
            val existing = state.profiles.firstOrNull {
                ProfileRules.normalizeLogin(it.login) == normalized
            }
            if (existing == null && state.profiles.size >= ProfileRules.MAX_PROFILES) {
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = "Можно сохранить не больше " +
                        "${ProfileRules.MAX_PROFILES} профилей",
                )
                return@launch
            }
            if (existing != null && existing.id == state.activeId &&
                existing.password == password && uiState.token != null
            ) {
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = "Этот профиль уже открыт",
                )
                return@launch
            }
            val temporary = Profile(
                id = existing?.id ?: ProfileRules.newId(),
                login = cleanLogin,
                password = password,
            )
            if (!isCurrent(epoch)) return@launch
            startAddSession(temporary)
        }
    }

    /**
     * Удаление профиля. Удаление активного переключает на первый оставшийся,
     * а удаление последнего полностью выходит из приложения.
     */
    fun removeProfile(id: String) {
        if (uiState.profilesDamaged) {
            uiState = uiState.copy(profileMessage = DAMAGED_PROFILES_WRITE_BLOCKED)
            return
        }
        if (uiState.profileBusy) return
        if (isSessionBusy()) {
            uiState = uiState.copy(profileMessage = "Дождитесь завершения текущей операции")
            return
        }
        // profileBusy здесь же сериализует параллельные удаления: два быстрых
        // тапа не могут откатить список профилей устаревшим состоянием.
        val epoch = sessionEpoch
        uiState = uiState.copy(profileBusy = true, message = null, profileMessage = null)
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { profileStore.load() }
            // Полный выход мог сменить эпоху и стартовать другой сценарий:
            // устаревшее удаление не должно сбрасывать profileBusy.
            if (!isCurrent(epoch)) return@launch
            if (loaded == null) {
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = "Не удалось прочитать сохранённые профили",
                )
                return@launch
            }
            if (id != loaded.activeId) {
                val state = withContext(Dispatchers.IO) { writeIfNotWiping { profileStore.remove(id) } }
                if (!isCurrent(epoch)) return@launch
                if (state == null || state.profiles.any { it.id == id }) {
                    uiState = uiState.copy(
                        profileBusy = false,
                        profileMessage = "Не удалось удалить профиль",
                    )
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    synchronized(notificationStateLock) {
                        NotificationStateStore(getApplication()).clearProfile(id)
                        AppNotifications.cancelProfile(getApplication(), id)
                    }
                }
                // Полный выход мог очистить список профилей, пока шло удаление:
                // устаревшее состояние не возвращает абонентов в UI.
                if (!isCurrent(epoch)) return@launch
                uiState = uiState.copy(
                    profileBusy = false,
                    savedProfiles = state.profiles,
                    activeProfileId = state.activeId,
                )
                return@launch
            }

            // Удаляем активный профиль: старая сессия должна быть остановлена,
            // чтобы её запросы не применились к новому абоненту.
            if (!isCurrent(epoch)) return@launch
            restartSessionScope()
            val expectedEpoch = sessionEpoch
            val state = withContext(Dispatchers.IO) { writeIfNotWiping { profileStore.remove(id) } }
            if (state == null || state.profiles.any { it.id == id }) {
                // Полный выход мог сменить эпоху, пока шла запись:
                // не снимаем чужой profileBusy и не пишем своё сообщение.
                if (!isCurrent(expectedEpoch)) return@launch
                // Запись не сохранилась — профиль остался, не выходим из него.
                uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = "Не удалось удалить профиль",
                )
                return@launch
            }
            withContext(Dispatchers.IO) {
                synchronized(notificationStateLock) {
                    NotificationStateStore(getApplication()).clearProfile(id)
                    AppNotifications.cancelProfile(getApplication(), id)
                }
            }
            // Удаление идёт в viewModelScope: смена эпохи его не отменяет.
            // После полного выхода устаревший вход не должен открыть сессию
            // заново или снять чужой profileBusy.
            if (!isCurrent(expectedEpoch)) return@launch
            val next = state.active
            if (next == null) {
                finishSignOut(successMessage = "Профиль удалён")
                return@launch
            }
            when (val start = startSession(next)) {
                is SessionStart.Ready -> {
                    if (!isCurrent(expectedEpoch)) {
                        withContext(NonCancellable) { start.repository.logout() }
                        return@launch
                    }
                    if (commitNewSession(next, start.repository, start.result, expectedEpoch)) {
                        loadAll()
                    }
                }
                is SessionStart.NeedsPasswordChange ->
                    openForcedPasswordChange(next, start, backup = null, expectedEpoch = expectedEpoch)
                is SessionStart.Failed -> if (isCurrent(expectedEpoch)) loseSession(
                    "Не удалось войти в оставшийся профиль: ${start.message}",
                )
                is SessionStart.Crashed -> if (isCurrent(expectedEpoch)) loseSession(
                    "Не удалось войти в оставшийся профиль: ${start.message}",
                )
            }
        }
    }

    private fun startProfileSession(target: Profile, silent: Boolean = false) {
        // Текущая сессия остаётся живой, пока новый профиль не подтверждён:
        // при отказе от смены пароля вернёмся в неё.
        val backup = captureSessionBackup()
        restartSessionScope()
        val expectedEpoch = sessionEpoch
        sessionScope.launch {
            uiState = uiState.copy(
                profileBusy = true,
                message = null,
                profileMessage = null,
                successMessage = null,
                // Состояние смены тарифа относится к профилю: сбрасываем,
                // доступность перепроверяем после входа нового абонента.
                tariffAvailable = null,
                tariffAccounts = emptyList(),
                tariffOptions = emptyList(),
                tariffVgid = null,
                tariffListBusy = false,
                tariffListMessage = null,
                selectedTariff = null,
                tariffChangeInfo = null,
                tariffChangeBusy = false,
                tariffChangeMessage = null,
            )
            when (val start = startSession(target)) {
                is SessionStart.Ready -> {
                    if (commitNewSession(target, start.repository, start.result, expectedEpoch)) {
                        loadAll()
                    }
                }
                is SessionStart.NeedsPasswordChange ->
                    openForcedPasswordChange(target, start, backup, expectedEpoch = expectedEpoch)
                is SessionStart.Failed -> uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = if (silent) null else start.message,
                )
                is SessionStart.Crashed -> uiState = uiState.copy(
                    profileBusy = false,
                    profileMessage = if (silent) null else start.message,
                )
            }
        }
    }

    private fun startAddSession(temporary: Profile) {
        val backup = captureSessionBackup()
        restartSessionScope()
        val expectedEpoch = sessionEpoch
        sessionScope.launch {
            uiState = uiState.copy(
                profileBusy = true,
                message = null,
                profileMessage = null,
                successMessage = null,
            )
            when (val start = startSession(temporary)) {
                is SessionStart.Ready -> {
                    if (!isCurrent(expectedEpoch)) {
                        // Пока входил другой профиль, эта сессия устарела:
                        // не загружаем её данные и не снимаем чужой busy.
                        start.repository.logout()
                        return@launch
                    }
                    val saved = withContext(Dispatchers.IO) {
                        saveProfileAfterLogin(
                            temporary.login,
                            temporary.password,
                            expectedEpoch = expectedEpoch,
                        )
                    }
                    if (!isCurrent(expectedEpoch)) {
                        start.repository.logout()
                        return@launch
                    }
                    if (saved.activeFor(temporary.login) == null) {
                        // Профиль не сохранился: временный клиент не подменяет
                        // текущую сессию, иначе снимок ушёл бы чужому абоненту.
                        start.repository.logout()
                        val limit = saved.profiles.size >= ProfileRules.MAX_PROFILES
                        uiState = uiState.copy(
                            profileBusy = false,
                            profileMessage = if (limit) {
                                "Можно сохранить не больше " +
                                    "${ProfileRules.MAX_PROFILES} профилей"
                            } else {
                                "Не удалось сохранить профиль"
                            },
                        )
                        return@launch
                    }
                    adoptRepository(start.repository)
                    val applied = applySessionSuccess(
                        login = temporary.login,
                        password = temporary.password,
                        result = start.result,
                        saved = saved,
                    )
                    if (applied && isCurrent(expectedEpoch)) loadAll()
                }
                is SessionStart.NeedsPasswordChange ->
                    openForcedPasswordChange(temporary, start, backup, expectedEpoch = expectedEpoch)
                is SessionStart.Failed -> {
                    if (!isCurrent(expectedEpoch)) return@launch
                    uiState = uiState.copy(
                        profileBusy = false,
                        profileMessage = start.message,
                    )
                }
                is SessionStart.Crashed -> {
                    if (!isCurrent(expectedEpoch)) return@launch
                    uiState = uiState.copy(
                        profileBusy = false,
                        profileMessage = start.message,
                    )
                }
            }
        }
    }

    private fun captureSessionBackup(): SessionBackup? =
        if (uiState.token != null) SessionBackup(repository, uiState) else null

    /**
     * Профиль добавлен или выбран, но кабинет требует сменить пароль.
     * Временная сессия становится текущей; прежняя (если была) сохраняется,
     * чтобы отказ от смены пароля не выбрасывал пользователя на экран входа.
     */
    private suspend fun openForcedPasswordChange(
        target: Profile,
        start: SessionStart.NeedsPasswordChange,
        backup: SessionBackup?,
        expectedEpoch: Int,
    ) {
        if (!isCurrent(expectedEpoch)) {
            start.repository.logout()
            return
        }
        // Вход под этими данными уже прошёл: сохраняем профиль сразу, чтобы
        // отказ от смены пароля или сбой смены не теряли абонента. При живой
        // прежней сессии активный профиль не трогаем — он сменится после
        // смены пароля или останется прежним при отказе.
        withContext(Dispatchers.IO) {
            saveProfileAfterLogin(
                login = target.login,
                password = target.password,
                expectedEpoch = expectedEpoch,
                activate = backup == null,
            )
        }
        if (!isCurrent(expectedEpoch)) {
            start.repository.logout()
            return
        }
        val previous = repository
        val staleBackup = sessionBackup
        repository = start.repository
        if (backup != null) {
            // В цепочке переключений мог остаться старый backup — закрываем
            // его, иначе cookie прежнего абонента останутся в памяти.
            if (staleBackup !== backup) staleBackup?.repository?.logout()
            sessionBackup = backup
        } else {
            // Прежней сессии нет (например, удалён активный профиль) —
            // её клиент и старый backup больше не нужны.
            staleBackup?.repository?.logout()
            sessionBackup = null
            previous.logout()
        }
        uiState = uiState.copy(
            loading = false,
            profileBusy = false,
            token = null,
            autoLoggingIn = false,
            pendingToken = start.result.pendingToken,
            passwordChangeForm = start.result.form,
            passwordChangeMessage = null,
            sessionLogin = target.login,
            sessionPassword = target.password,
            message = start.result.form?.requirements,
            profileMessage = null,
        )
    }

    /**
     * Отказ от обязательной смены пароля при добавлении/переключении профиля.
     * Закрываем временную сессию и возвращаем прежнюю без повторного входа.
     */
    private suspend fun restorePreviousSession() {
        val backup = sessionBackup ?: return
        val epoch = sessionEpoch
        // Хранилище читаем и состояние применяем ДО перезапуска scope: сама
        // корутина принадлежит sessionScope и будет отменена перезапуском.
        val saved = try {
            withContext(Dispatchers.IO) { profileStore.state() }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            // Сбой чтения не отказ пользователя: deep-link оставляем ждать.
            if (isCurrent(epoch)) uiState = uiState.copy(loading = false)
            return
        }
        // Полный выход мог сменить эпоху и очистить хранилище, пока читалась
        // копия: не восстанавливаем старую сессию, не пишем старый backup.state
        // и не снимаем wipe/loading.
        if (!isCurrent(epoch)) return
        sessionBackup = null
        repository.logout()
        repository = backup.repository
        uiState = backup.state.copy(
            loading = false,
            profileBusy = false,
            pendingToken = null,
            passwordChangeForm = null,
            passwordChangeMessage = null,
            successMessage = null,
            message = "Вход в профиль отменён: требуется смена пароля",
            savedProfiles = saved.profiles,
            activeProfileId = saved.activeId,
            // Отказ от смены пароля — окончательный отказ от deep-link.
            notificationOpenPending = false,
        )
        restartSessionScope()
    }

    private suspend fun startSession(target: Profile): SessionStart {
        val next = VidikonRepository()
        return try {
            when (val result = next.login(target.login, target.password)) {
                is LoginResult.Success -> SessionStart.Ready(next, result)
                is LoginResult.PasswordChangeRequired -> SessionStart.NeedsPasswordChange(next, result)
                is LoginResult.Failure -> SessionStart.Failed(result.message)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            SessionStart.Crashed(exception.message ?: "Не удалось подключиться к кабинету")
        }
    }

    private suspend fun commitNewSession(
        target: Profile,
        next: VidikonRepository,
        result: LoginResult.Success,
        expectedEpoch: Int,
    ): Boolean {
        val saved = withContext(Dispatchers.IO) {
            writeIfNotWiping {
                val current = profileStore.state()
                if (current.profiles.any { it.id == target.id }) {
                    val updated = profileStore.updatePassword(target.id, target.password)
                    val active = profileStore.setActive(target.id)
                    if (updated == null || !active) {
                        return@writeIfNotWiping current.copy(activeId = null)
                    }
                    profileStore.updateSnapshot(
                        id = target.id,
                        balance = result.balance?.balance,
                        currency = result.balance?.currency,
                    )
                }
                profileStore.state()
            }
        }
        // Полный выход мог сменить эпоху и очистить хранилище, пока шла запись:
        // не открываем старую сессию и не пишем её в UI после wipe.
        if (!isCurrent(expectedEpoch)) {
            withContext(NonCancellable) { next.logout() }
            return false
        }
        val state = saved ?: run {
            // Wipe уже начался: временный клиент не должен остаться залогиненным.
            // logout нельзя бросать отменой sessionScope — иначе cookie next
            // останутся в памяти после выхода.
            withContext(NonCancellable) { next.logout() }
            // finishSignOut уже выставил loading = true: не гасим его, пока
            // очистка не закончена. profileBusy снимаем только вне wipe.
            if (shouldResetCommitUiAfterWipe(uiState.wipePending, isWipeActive())) {
                uiState = uiState.copy(
                    loading = false,
                    profileBusy = false,
                )
            } else if (shouldClearProfileBusyAfterCommit(uiState.wipePending)) {
                uiState = uiState.copy(profileBusy = false)
            }
            return false
        }
        if (state.activeFor(target.login) == null) {
            // Не подменяем текущую сессию, если активный профиль не записался.
            withContext(NonCancellable) { next.logout() }
            uiState = uiState.copy(
                profileBusy = if (shouldClearProfileBusyAfterCommit(uiState.wipePending)) {
                    false
                } else {
                    uiState.profileBusy
                },
                profileMessage = "Не удалось сохранить активный профиль",
            )
            return false
        }
        adoptRepository(next)
        return applySessionSuccess(target.login, target.password, result, state)
    }

    /** Заменяет клиент сессии, не оставляя cookie старого профиля в памяти. */
    private fun adoptRepository(next: VidikonRepository) {
        val previous = repository
        repository = next
        previous.logout()
    }

    /**
     * Применяет подтверждённую сессию. Возвращает false, если в хранилище
     * эта сессия не привязана к активному профилю: открывать кабинет в таком
     * состоянии нельзя — автовход после перезапуска не сработал бы, а снимок
     * данных ушёл бы вне профиля.
     */
    private suspend fun applySessionSuccess(
        login: String,
        password: String,
        result: LoginResult.Success,
        saved: ProfileState,
    ): Boolean {
        val active = saved.activeFor(login)
        if (isWipeActive()) return false
        if (active == null) {
            // Не оставляем экран в busy: иначе он замирает до перезапуска,
            // особенно если вызывающий проигнорировал false. Под lock от wipe
            // проверяем ещё раз, чтобы не сбросить тот самый loading.
            synchronized(wipeWriteLock) {
                if (isWipeActive()) return false
                uiState = uiState.copy(
                    loading = false,
                    profileBusy = false,
                    autoLoggingIn = false,
                )
            }
            return false
        }
        // Приветствие — только при переходе «нет сессии → сессия»; выставляем
        // синхронно с токеном, иначе кабинет успевает отрисоваться кадром ранее.
        val hadNoSession = uiState.token == null
        // Фон приветствия зависит от того, откуда пришёл вход: после автовхода
        // под ним сплэш, после ручного — экран логина. Сам autoLoggingIn при
        // успехе гасится, поэтому запоминаем его отдельно.
        val greetingFromAuto = uiState.autoLoggingIn
        val epoch = sessionEpoch
        val client = repository
        // При первом холодном входе снимок профиля ещё без ФИО: подгружаем имя
        // до показа приветствия, иначе приветствие нового пользователя без имени.
        val fio = if (shouldPrefetchGreetingFio(
                hadNoSession = hadNoSession,
                savedFio = active.fio,
                demo = DemoMode.isEnabled,
            )
        ) {
            try {
                withContext(Dispatchers.IO) { client.profile() }
                    .fio?.takeIf { it.isNotBlank() }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                null
            }
        } else {
            null
        }
        val greetingSaved = if (fio != null) {
            withContext(Dispatchers.IO) {
                writeIfNotWiping {
                    profileStore.updateSnapshot(id = active.id, fio = fio)
                    profileStore.state()
                }
            } ?: return false
        } else {
            saved
        }
        // Эпоха сменилась или начался wipe: новую сессию и снимок не публикуем.
        // busy новой операции (или wipe) не трогаем — она уже управляет экраном.
        if (!isCurrent(epoch)) return false
        // Новая сессия подтверждена — сохранённая прежняя больше не нужна.
        sessionBackup?.repository?.logout()
        sessionBackup = null
        uiState = uiState.copy(
            loading = false,
            autoLoggingIn = false,
            profileBusy = false,
            // Профили уже прочитаны: например, для перехода из уведомления
            // к абоненту после выхода и повторного входа без смерти процесса.
            profilesLoaded = true,
            token = result.token,
            greetingActive = hadNoSession && !DemoMode.isEnabled,
            greetingFromAutoLogin = hadNoSession && greetingFromAuto && !DemoMode.isEnabled,
            balance = result.balance,
            accounts = result.accounts,
            payments = emptyList(),
            promisedPayments = emptyList(),
            profile = null,
            pendingToken = null,
            passwordChangeForm = null,
            passwordChangeMessage = null,
            paymentForm = null,
            paymentGatewayUrl = null,
            paymentResult = null,
            paymentResultPending = false,
            paymentSuggestedSum = null,
            promisedInfo = null,
            monthPaymentsAmount = null,
            monthSpendAmount = null,
            spendingForm = null,
            spendingRows = emptyList(),
            spendingPeriod = null,
            spendingBusy = false,
            spendingMessage = null,
            spendingApplied = false,
            availableInternetPage = null,
            availableInternetBusy = false,
            availableInternetMessage = null,
            paymentBusy = false,
            paymentMessage = null,
            paymentMessageSuccess = false,
            voluntaryForm = null,
            voluntaryPreview = null,
            voluntaryBusy = false,
            voluntaryMessage = null,
            voluntaryCompleted = false,
            passwordChangeBusy = false,
            sessionLogin = login,
            sessionPassword = password,
            message = null,
            successMessage = null,
            profileMessage = null,
            savedProfiles = greetingSaved.profiles,
            activeProfileId = greetingSaved.activeId,
        )
        // После выхода работа могла быть отменена — возвращаем расписание.
        // Demo не ставит фоновые проверки: они пошли бы в живой кабинет.
        if (!DemoMode.isEnabled) {
            viewModelScope.launch(Dispatchers.IO) {
                VidikonSyncWorker.schedule(getApplication())
            }
        }
        return true
    }

    /** Профиль, сохранённый под этим логином и действительно активный. */
    private fun ProfileState.activeFor(login: String): Profile? {
        val normalized = ProfileRules.normalizeLogin(login)
        if (normalized.isEmpty()) return null
        val profile = profiles.firstOrNull {
            ProfileRules.normalizeLogin(it.login) == normalized
        } ?: return null
        return profile.takeIf { it.id == activeId }
    }

    /** Сохраняет успешный вход: новый профиль или обновление пароля существующего. */
    private fun saveProfileAfterLogin(
        login: String,
        password: String,
        expectedEpoch: Int,
        activate: Boolean = true,
    ): ProfileState = synchronized(wipeWriteLock) {
        // Эпоху и wipe проверяем под тем же lock, что и старт очистки:
        // иначе запись успевает пройти между проверкой и сменой activeId.
        if (!shouldWriteProfileAfterLogin(expectedEpoch, sessionEpoch, isWipeActive())) {
            return@synchronized ProfileState()
        }
        val state = profileStore.state()
        val normalized = ProfileRules.normalizeLogin(login)
        val existing = state.profiles.firstOrNull {
            ProfileRules.normalizeLogin(it.login) == normalized
        }
        val savedId: String? = if (existing != null) {
            if (profileStore.updatePassword(existing.id, password) == null) null else existing.id
        } else {
            when (val added = profileStore.add(login, password)) {
                is AddProfileResult.Added -> added.profile.id
                is AddProfileResult.AlreadyExists ->
                    if (profileStore.updatePassword(added.profile.id, password) == null) {
                        null
                    } else {
                        added.profile.id
                    }
                else -> null
            }
        }
        if (savedId == null) {
            // Записать не удалось. При activate=true сбрасываем активный:
            // сессия не должна считаться привязанной к несохранённому профилю.
            return@synchronized if (activate) state.copy(activeId = null) else state
        }
        if (activate && !profileStore.setActive(savedId)) {
            return@synchronized state.copy(activeId = null)
        }
        profileStore.state()
    }

    /** Снимок данных активного профиля для списка и уведомлений. */
    private suspend fun updateActiveSnapshot(
        dashboard: Dashboard,
        payments: PaymentsResponse,
        profile: ProfileInfo,
        loadGenerationAtStart: Int,
    ) {
        if (loadGenerationAtStart != loadGeneration) return
        // Demo не пишет снимок в EncryptedSharedPreferences.
        if (DemoMode.isEnabled) return
        val sessionLogin = uiState.sessionLogin.orEmpty()
        if (sessionLogin.isBlank()) return
        val activeId = withContext(Dispatchers.IO) {
            val active = profileStore.state().active ?: return@withContext null
            // Снимок пишем только в профиль текущей сессии: при неудачном
            // сохранении активным в хранилище мог остаться другой абонент.
            if (ProfileRules.normalizeLogin(active.login) !=
                ProfileRules.normalizeLogin(sessionLogin)
            ) {
                return@withContext null
            }
            active.id
        } ?: return
        val connectionAddress = dashboard.accounts
            .mapNotNull { it.address?.takeIf { value -> value.isNotBlank() } }
            .firstOrNull()
        val registrationAddress = listOfNotNull(
            profile.address?.takeIf { it.isNotBlank() },
            profile.addressDetail?.takeIf { it.isNotBlank() },
        ).joinToString(", ").takeIf { it.isNotBlank() }
        // Номер договора — это логин личного кабинета. Логин из vgroups
        // (например, v_172.31.250.22:23) относится к услуге доступа и не
        // должен попадать в профиль как договор.
        val contract = payments.items
            .mapNotNull { item ->
                item.contract?.takeIf { value ->
                    value.isNotBlank() && !value.startsWith("v_")
                }
            }
            .firstOrNull()
            ?: sessionLogin
        // Поколение снимка: более старая загрузка не должна затереть
        // результат новой, завершившись позже. loadGeneration отсекает
        // снимок уже устаревшей загрузки кабинета.
        val snapshotGeneration = ++snapshotVersion
        val saved = withContext(Dispatchers.IO) {
            writeIfNotWiping {
                if (snapshotGeneration != snapshotVersion) return@writeIfNotWiping null
                if (loadGenerationAtStart != loadGeneration) return@writeIfNotWiping null
                profileStore.updateSnapshot(
                    id = activeId,
                    contract = contract,
                    address = connectionAddress ?: registrationAddress,
                    phone = profile.phone,
                    fio = profile.fio,
                    balance = dashboard.balance.balance,
                    currency = dashboard.balance.currency,
                )
                profileStore.state()
            }
        } ?: return
        if (snapshotGeneration != snapshotVersion) return
        if (loadGenerationAtStart != loadGeneration) return
        if (isWipeActive()) return
        uiState = uiState.copy(
            savedProfiles = saved.profiles,
            activeProfileId = saved.activeId,
        )
    }

    /** Только чтение: при истёкшей сессии один раз молча входим и повторяем. */
    private suspend fun <T> readSession(block: suspend () -> T): T {
        // Клиент захватываем до запроса: иначе после смены абонента повтор
        // мог бы уйти уже в чужой репозиторий.
        val client = repository
        val epoch = sessionEpoch
        return try {
            block()
        } catch (exception: SessionExpiredException) {
            reauthenticate(client, epoch)
            // Пока шёл повторный вход, абонент мог смениться: повторять
            // исходный запрос уже на другом клиенте нельзя.
            if (repository !== client || sessionEpoch != epoch) {
                throw CancellationException()
            }
            block()
        }
    }

    /**
     * Повторные входы одного клиента идут одним полётом: параллельный login()
     * стёр бы cookie первого. Чужой клиент в этот полёт не входит.
     */
    private val reauthGate = SessionReauthGate<VidikonRepository>()

    /**
     * Повторный вход после истёкшей сессии. Отличаем подтверждённый отказ
     * в учётных данных от сетевого сбоя: в первом случае сессию нужно
     * завершить, во втором — показать сетевую ошибку и сохранить сессию.
     */
    private suspend fun reauthenticate(client: VidikonRepository, epoch: Int) {
        // Входим именно тайными данными текущей сессии. Активный профиль в
        // хранилище мог уже смениться (например, удалением), и повторный вход
        // под ним подменил бы абонента в открытом кабинете.
        val login = uiState.sessionLogin
        val password = uiState.sessionPassword
        if (login.isNullOrBlank() || password.isNullOrBlank()) throw SessionExpiredException()
        reauthGate.reauthenticate(
            key = client,
            login = { client.login(login, password) },
            onPasswordChange = { pendingToken, form ->
                // Учётные данные верны, но кабинет требует смену пароля.
                // Не выдаём это за истёкшую сессию и не теряем cookie.
                // Токен и форму пишем только в ту сессию, чей клиент входил:
                // иначе смена абонента открыла бы чужой экран смены пароля.
                if (repository === client && sessionEpoch == epoch) {
                    uiState = uiState.copy(
                        sessionLogin = login,
                        sessionPassword = password,
                        pendingToken = pendingToken,
                        passwordChangeForm = form,
                    )
                }
            },
        )
    }

    private fun isSessionBusy(): Boolean =
        uiState.loading || uiState.passwordChangeBusy || uiState.paymentBusy ||
            uiState.voluntaryBusy || uiState.profileBusy ||
            uiState.tariffListBusy || uiState.tariffChangeBusy ||
            uiState.spendingBusy || uiState.availableInternetBusy

    private fun restartSessionScope() {
        // Инвалидируем уже начатые загрузки, даже если они успели пережить
        // отмену корутины в момент сетевого ответа.
        loadGeneration++
        sessionEpoch++
        // Все фоновые задачи старого scope отменены и уже не снимут свои
        // busy-флаги: иначе tariff/connect/market/payment запирают UI (включая
        // «Назад») до перезапуска процесса. profileBusy не трогаем: его
        // выставляет вызывающий код для новой операции.
        listOf(paymentJob, spendingJob, availableInternetJob, resultPollJob, creditCheckJob, quietCreditJob, voluntaryJob, tariffJob, marketJob, connectJob)
            .forEach { it?.cancel() }
        paymentJob = null
        spendingJob = null
        availableInternetJob = null
        resultPollJob = null
        creditCheckJob = null
        quietCreditJob = null
        voluntaryJob = null
        tariffJob = null
        marketJob = null
        connectJob = null
        uiState = uiState.copy(
            loading = false,
            autoLoggingIn = false,
            paymentBusy = false,
            spendingBusy = false,
            availableInternetBusy = false,
            passwordChangeBusy = false,
            voluntaryBusy = false,
            tariffListBusy = false,
            tariffChangeBusy = false,
            marketAlbumsBusy = false,
            marketProductsBusy = false,
            leadBusy = false,
            checkStreetsBusy = false,
            checkBusy = false,
        )
        val previous = sessionScope
        sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        previous.cancel()
    }

    private fun migrateLegacyProfile() {
        val legacy = credentialStore.load() ?: return
        writeIfNotWiping {
            val inspection = profileStore.inspection()
            // Повреждённую запись нельзя ни дополнять legacy-профилем, ни
            // считать пустой: иначе миграция затрёт сырые данные.
            if (!inspection.readable || inspection.damaged) return@writeIfNotWiping
            if (inspection.state.profiles.isNotEmpty()) {
                credentialStore.clear()
                return@writeIfNotWiping
            }
            if (profileStore.migrateLegacy(legacy.first, legacy.second) != null) {
                credentialStore.clear()
            }
        }
    }

    private data class SessionBackup(
        val repository: VidikonRepository,
        val state: UiState,
    )

    private sealed interface SessionStart {
        data class Ready(
            val repository: VidikonRepository,
            val result: LoginResult.Success,
        ) : SessionStart

        data class NeedsPasswordChange(
            val repository: VidikonRepository,
            val result: LoginResult.PasswordChangeRequired,
        ) : SessionStart

        data class Failed(val message: String) : SessionStart
        data class Crashed(val message: String) : SessionStart
    }

    private fun startVkPostsLoop() {
        if (vkPostsJob?.isActive == true) return
        vkPostsJob = viewModelScope.launch {
            while (true) {
                try {
                    val posts = repository.vkPosts()
                    if (posts.isNotEmpty()) {
                        uiState = uiState.copy(vkPosts = posts, vkMessage = null)
                    } else if (uiState.vkPosts.isEmpty()) {
                        uiState = uiState.copy(vkMessage = null)
                    }
                } catch (exception: CancellationException) {
                    // Отмена цикла при выходе из кабинета — выходим сразу,
                    // не дожидаясь следующей итерации.
                    throw exception
                } catch (exception: Exception) {
                    // Соцсеть может временно отдавать заглушку — оставляем прошлые посты.
                    // Пустую ленту без сообщения нельзя выдавать за «новостей нет».
                    if (uiState.vkPosts.isEmpty()) {
                        uiState = uiState.copy(
                            vkMessage = exception.message ?: "Не удалось загрузить новости",
                        )
                    }
                }
                // Отличаем «ещё грузится» от «загрузилось, но пусто»: иначе
                // пустая лента навсегда показывает «загружаются…».
                uiState = uiState.copy(vkLoaded = true)
                delay(VK_REFRESH_MS)
            }
        }
    }

    /** Полный выход: удаляет все профили, пароли и состояние уведомлений. */
    fun logout(
        message: String? = null,
        successMessage: String? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        // Demo не стирает сохранённые профили: выход только закрывает вымышленную сессию.
        if (DemoMode.isEnabled) {
            repository.logout()
            repository = VidikonRepository()
            initializeDemo()
            onFinished?.invoke()
            return
        }
        viewModelScope.launch {
            finishSignOut(message, successMessage, onFinished)
        }
    }

    /** Приветствие отыграно — открываем кабинет. */
    fun dismissGreeting() {
        uiState = uiState.copy(greetingActive = false, greetingFromAutoLogin = false)
    }

    /** Экран входа после неудачного автовхода: профили и их снимки сохраняются. */
    private suspend fun loseSession(message: String? = null) {
        val epoch = sessionEpoch
        // Сначала читаем хранилище и сбрасываем состояние: перезапуск scope
        // ниже отменяет ТЕКУЩУЮ корутину (она принадлежит sessionScope), и всё,
        // что идёт после него, выполнено не будет.
        val saved = withContext(Dispatchers.IO) { profileStore.inspection() }
        // Полный выход мог сменить эпоху и очистить список профилей, пока шло
        // чтение: не возвращаем старые savedProfiles/activeProfileId и не
        // открываем экран входа поверх очистки.
        if (!isCurrent(epoch)) return
        // При тапе по уведомлению потеря сессии не должна показывать ошибку:
        // deep-link ещё жив, тихий автологин повторит вход из сохранённого профиля.
        val silent = uiState.notificationOpenPending
        if (silent) notificationLoginAttempted = false
        uiState = UiState(
            message = if (silent) null else message,
            savedProfiles = saved.state.profiles,
            activeProfileId = saved.state.activeId,
            profilesLoaded = true,
            profilesDamaged = saved.damaged,
            profilesCanRollback = saved.canRollback,
            profilesCopySaved = saved.copySaved,
            profilesUnreadable = !saved.readable,
            notificationOpenPending = silent,
            // Период истории выбирает пользователь: потеря сессии не должна
            // возвращать его к трём месяцам по умолчанию.
            periodFrom = uiState.periodFrom,
            periodTo = uiState.periodTo,
            // Выход мог начаться раньше: не открываем вход заново, пока
            // очистка не завершена.
            wipePending = uiState.wipePending,
            wipeRecovered = uiState.wipeRecovered,
        )
        sessionBackup?.repository?.logout()
        sessionBackup = null
        vkPostsJob?.cancel()
        vkPostsJob = null
        repository.logout()
        repository = VidikonRepository()
        restartSessionScope()
    }

    private suspend fun finishSignOut(
        message: String? = null,
        successMessage: String? = null,
        onFinished: (() -> Unit)? = null,
    ) {
        if (wipeJob?.isActive == true) {
            // Повторный выход во время очистки не должен запускать второй wipe
            // и второй onFinished: колбэк выполнится один раз по завершении.
            if (onFinished != null) pendingWipeFinished = onFinished
            return
        }
        // Маркер пишем ДО разрушения сессии: выход нельзя терять при уничтожении
        // ViewModel/процесса, а следующий холодный старт завершит wipe. Если
        // маркер не записался, ничего ещё не изменилось — остаёмся в кабинете
        // с сообщением об ошибке, а не с восстановленным «мёртвым» token.
        // commit() маркера — диск: уводим его с главного потока, замок оставляем.
        val marked = withContext(Dispatchers.IO) {
            synchronized(wipeWriteLock) {
                if (!WipeState.markPending(getApplication())) return@synchronized false
                sessionBackup?.repository?.logout()
                sessionBackup = null
                vkPostsJob?.cancel()
                vkPostsJob = null
                restartSessionScope()
                repository.logout()
                repository = VidikonRepository()
                true
            }
        }
        if (!marked) {
            uiState = uiState.copy(
                message = "Не удалось начать удаление данных. Попробуйте ещё раз.",
            )
            return
        }
        // Сразу отвязываем сессию от UI, но экран входа не показываем, пока
        // хранилища не очищены: иначе можно успеть войти заново во время wipe.
        // wipePending держит вход закрытым и вплоть до перезапуска, если
        // очистка не удалась и маркер остался на диске.
        uiState = uiState.copy(
            loading = true,
            wipePending = true,
            token = null,
            autoLoggingIn = false,
            greetingActive = false,
            pendingToken = null,
            passwordChangeForm = null,
            savedProfiles = emptyList(),
            activeProfileId = null,
            profilesDamaged = false,
            profilesCanRollback = false,
            profilesCopySaved = false,
            message = message,
            successMessage = successMessage,
        )
        wipeJob = viewModelScope.launch {
            val wiped = withContext(Dispatchers.IO + NonCancellable) {
                val cleared = runCatching { clearStoredData() }.getOrDefault(false)
                if (!cleared) return@withContext false
                // Уведомления снимаются внутри clearStoredData() до снятия
                // маркера, а сам маркер снимаем под тем же lock, что и показ
                // уведомлений: иначе notify мог проскочить между cancelAll и
                // снятием маркера и остаться в шторке единственным.
                synchronized(notificationStateLock) {
                    if (!WipeState.clear(getApplication())) {
                        // Маркер не снялся: следующий старт повторит очистку
                        // (данные уже пусты, повторная очистка безвредна).
                        false
                    } else {
                        true
                    }
                }
            }
            uiState = UiState(
                message = if (wiped) {
                    message
                } else {
                    "Не удалось полностью удалить данные. Перезапустите приложение."
                },
                successMessage = successMessage.takeIf { wiped },
                // Профили только что очищены (или очистка не удалась — их
                // всё равно нельзя показывать): стартовый флоу готов к работе,
                // перечитывать некому — initialize() уже отработал на старте.
                profilesLoaded = true,
                // Маркер остался на диске: вход закрыт, пока очистка не доведена
                // до конца (следующий холодный старт сделает это сам).
                wipePending = !wiped,
            )
            val finished = onFinished ?: pendingWipeFinished
            pendingWipeFinished = null
            finished?.invoke()
        }
    }

    /**
     * Полное удаление данных в безопасном порядке: сначала профили/пароли/
     * уведомления, PIN — последним. Если процесс умрёт или запись не удастся,
     * приложение останется за PIN, а не откроет кабинет без защиты.
     */
    private fun clearStoredData(): Boolean {
        // Сначала останавливаем фоновые проверки: иначе воркер может показать
        // уведомление сразу после выхода.
        VidikonSyncWorker.cancel(getApplication())
        // Цепочка проверки зачисления тоже не нужна: заявки стираются ниже.
        PaymentCheckWorker.cancel(getApplication())
        // Скрытый WebView капчи живёт весь процесс: после полного выхода
        // освобождаем и его.
        viewModelScope.launch { CaptchaTokenProvider.release() }
        // Пароли удаляем раньше профилей: при обрыве процесса не должно
        // остаться legacy-пароля, из которого migrateLegacyProfile() создаст
        // профиль заново. PIN — последним, чтобы при сбое приложение осталось
        // за блокировкой, а не открыло кабинет без защиты.
        val credentials = credentialStore.clear()
        val profiles = profileStore.clear()
        // Состояние уведомлений стираем и снимаем уведомления под общим с
        // воркером замком: пока идёт очистка, воркер не может показать
        // уведомление или записать ключи уже удалённого абонента.
        val notifications = synchronized(notificationStateLock) {
            val cleared = NotificationStateStore(getApplication()).clear()
            AppNotifications.cancelAll(getApplication())
            cleared
        }
        if (!credentials || !profiles || !notifications) return false
        if (!securityStore.clear()) return false
        // Маркер WipeState снимает вызывающий код ПОСЛЕ отмены уведомлений:
        // пока он висит, in-flight worker не покажет уведомление.
        return true
    }

    fun clearSuccessMessage() {
        if (uiState.successMessage != null) uiState = uiState.copy(successMessage = null)
    }

    /** Закрывает карточку ошибки на главном экране. */
    fun clearMessage() {
        if (uiState.message != null) uiState = uiState.copy(message = null)
    }

    /** Сбрасывает сообщение о профилях при закрытии экрана добавления. */
    fun clearProfileMessage() {
        if (uiState.profileMessage != null) uiState = uiState.copy(profileMessage = null)
    }

    override fun onCleared() {
        sessionScope.cancel()
        super.onCleared()
    }

    private companion object {
        const val VK_REFRESH_MS = 15 * 60 * 1000L
        const val DAMAGED_PROFILES_WRITE_BLOCKED =
            "Часть сохранённых абонентов повреждена. Сначала сохраните копию или выберите действие в диалоге."
    }
}

/** Интервал опроса зачисления, пока открыт экран результата оплаты. */
private const val PAYMENT_POLL_INTERVAL_MS = 10_000L

/**
 * Сколько опрашивать зачисление на открытом экране. Дальше заявку догоняют
 * фоновая проверка и возвращение в приложение: бесконечный опрос раз в 10 с
 * зря дёргал бы кабинет.
 */
private const val PAYMENT_POLL_MAX_MS = 30L * 60 * 1000
