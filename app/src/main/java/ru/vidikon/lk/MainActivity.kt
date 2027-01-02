package ru.vidikon.lk

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Patterns
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import ru.vidikon.lk.ui.GreetingScreen
import ru.vidikon.lk.ui.LogoLoader
import ru.vidikon.lk.ui.SplashView
import ru.vidikon.lk.ui.StartField
import ru.vidikon.lk.ui.StartFlow
import ru.vidikon.lk.ui.VidikonColorScheme
import ru.vidikon.lk.ui.greetingName
import ru.vidikon.lk.ui.pressScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import coil.compose.AsyncImage
import ru.vidikon.lk.data.BalanceResponse
import ru.vidikon.lk.data.MarketAlbum
import ru.vidikon.lk.data.MarketProduct
import ru.vidikon.lk.data.NotificationPreferences
import ru.vidikon.lk.data.NotificationStateStore
import ru.vidikon.lk.data.PasswordChangeForm
import ru.vidikon.lk.data.Payment
import ru.vidikon.lk.data.PaymentFormInfo
import ru.vidikon.lk.data.Profile
import ru.vidikon.lk.data.ProfileInfo
import ru.vidikon.lk.data.TariffOption
import ru.vidikon.lk.data.ProfileRules
import ru.vidikon.lk.data.InvoiceChargeRow
import ru.vidikon.lk.data.InvoiceChargesForm
import ru.vidikon.lk.data.PromisedPaymentInfo
import ru.vidikon.lk.data.SPENDING_MONTH_NAMES
import ru.vidikon.lk.data.SpendingMonth
import ru.vidikon.lk.data.invoiceMonthLine
import ru.vidikon.lk.data.INVOICE_PAYMENTS_LABEL
import ru.vidikon.lk.data.INVOICE_SPEND_LABEL
import ru.vidikon.lk.data.spendingMonthNext
import ru.vidikon.lk.data.spendingMonthPrev
import ru.vidikon.lk.data.SecuritySettings
import ru.vidikon.lk.data.SecurityStore
import ru.vidikon.lk.data.ServiceAccount
import ru.vidikon.lk.data.VoluntaryBlockForm
import ru.vidikon.lk.data.VoluntaryBlockPreview
import ru.vidikon.lk.demo.DemoMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Ссылки заданы в приложении: это публичные страницы, секретов здесь нет. */
private object SupportLinks {
    const val FORM_URL = "https://vidikon.tv/pismo/"
    const val TELEGRAM_URL = "https://t.me/vidikonbot_bot"
    const val MAX_URL = "https://max.ru/id6231037545_bot"
    const val PHONE = "+74912709709"
}

private const val DAY_MILLIS = 86_400_000L

/** В WebView разрешена только форма обратной связи: остальное открываем в браузере. */
private fun isSupportFormUrl(uri: Uri): Boolean =
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals("vidikon.tv", ignoreCase = true) &&
        uri.path.orEmpty().trimEnd('/').equals("/pismo", ignoreCase = true)

private fun openExternalUrl(context: Context, url: String) {
    // Ссылки приходят из внешних новостей ВК: запускаем только безопасные
    // схемы, а не произвольный intent:/file:/javascript:.
    val uri = runCatching { url.toUri() }.getOrNull() ?: return
    val scheme = uri.scheme?.lowercase() ?: return
    if (scheme !in setOf("http", "https", "tel", "mailto")) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

private fun openDialer(context: Context, phone: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, "tel:$phone".toUri())) }
}

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        // На старых Android отдельного экрана настроек уведомлений нет.
        appDetailsIntent(context)
    }
    runCatching { context.startActivity(intent) }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val manager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return manager.isIgnoringBatteryOptimizations(context.packageName)
}

/** Карточка нашего приложения в системных настройках. */
private fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData("package:${context.packageName}".toUri())

/**
 * null — показывать нечего: уже разрешено или запрос уже показывали.
 * По нажатию кнопки (once = false) запрос показываем снова даже после отказа.
 */
/*
 * Запрос нужен только ради стабильных локальных проверок кабинета на устройствах,
 * которые агрессивно усыпляют фоновую работу. Разрешение не запрашивается
 * автоматически без действия пользователя, поэтому это осознанное исключение.
 */
@SuppressLint("BatteryLife")
private fun batteryExemptionIntent(
    context: Context,
    once: Boolean,
    store: NotificationStateStore,
): Intent? {
    if (isIgnoringBatteryOptimizations(context)) {
        return if (once) null else appDetailsIntent(context)
    }
    if (once && store.batteryRequestShown) return null
    return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData("package:${context.packageName}".toUri())
}

private fun startBatteryExemption(context: Context, intent: Intent) {
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        runCatching { context.startActivity(appDetailsIntent(context)) }
    }
}

private fun requestBatteryExemptionOnce(
    context: Context,
    store: NotificationStateStore,
    onShown: () -> Unit = { store.batteryRequestShown = true },
    launch: ((Intent) -> Unit)? = null,
): Boolean {
    val intent = batteryExemptionIntent(context, once = true, store) ?: return false
    if (launch != null) {
        runCatching { launch(intent) }.onFailure { startBatteryExemption(context, intent) }
    } else {
        startBatteryExemption(context, intent)
    }
    onShown()
    return true
}

// Порядок совпадает с нижней панелью: он же задаёт направление слайда.
enum class HomeTab { Balance, Payments, Services, Notifications, Security, Support }

private object StartupPermissionGate {
    @Volatile
    var notificationLaunchInFlight: Boolean = false

    @Volatile
    var batteryLaunchInFlight: Boolean = false
}

class MainActivity : FragmentActivity() {
    /** Та же модель, что и в VidikonApp: deep-link должен видеть её состояние. */
    private val vm: VidikonViewModel by viewModels()

    /** Вкладка, открытая из уведомления; меняется и при повторном onNewIntent. */
    private val requestedTab = mutableStateOf(HomeTab.Balance)

    /**
     * Номер запроса вкладки. Без него повторный тап по уведомлению той же
     * вкладки не изменил бы состояние и не переключил экран.
     */
    private val requestedTabVersion = mutableIntStateOf(0)

    /** Профиль из уведомления: переключаемся после разблокировки. */
    private val requestedProfileId = mutableStateOf<String?>(null)
    private val profileRequestVersion = mutableIntStateOf(0)

    /** Сумма формы пополнения из уведомления о блокировке по балансу. */
    private val requestedTopUpAmount = mutableStateOf<String?>(null)
    private val topUpRequestVersion = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Флаг demo читаем только в debug: release extra не включает.
        if (BuildConfig.DEBUG) {
            DemoMode.enableFromIntent(intent)
        }
        AppNotifications.createChannels(this)
        // Расписание фоновых проверок ставит модель после чтения профилей
        // (VidikonViewModel.initialize): после полного выхода проверок быть
        // не должно, а чтение зашифрованного хранилища на главном потоке
        // здесь недопустимо.
        if (savedInstanceState == null) {
            // Обрабатываем launch-intent только при первом создании: иначе
            // поворот экрана снова применил бы старую навигацию из уведомления.
            applyNotificationIntent(intent)
        } else {
            requestedTabVersion.intValue = savedInstanceState.getInt(KEY_TAB_VERSION, 0)
            profileRequestVersion.intValue = savedInstanceState.getInt(KEY_PROFILE_VERSION, 0)
            requestedTab.value = restoreTab(savedInstanceState.getString(KEY_REQUESTED_TAB))
            requestedProfileId.value = savedInstanceState.getString(KEY_REQUESTED_PROFILE)
            requestedTopUpAmount.value = savedInstanceState.getString(KEY_REQUESTED_TOP_UP)
            topUpRequestVersion.intValue = savedInstanceState.getInt(KEY_TOP_UP_VERSION, 0)
            deepLinkConsumed = savedInstanceState.getBoolean(KEY_DEEP_LINK_CONSUMED, false)
            // После смерти процесса исходный intent снова несёт extras.
            // Повторно применяем только если deep-link ещё не был обработан.
            if (shouldReapplyLaunchDeepLink(
                    hasTabExtra = intent.hasExtra(AppNotifications.EXTRA_OPEN_TAB),
                    alreadyConsumed = deepLinkConsumed,
                )
            ) {
                applyNotificationIntent(intent)
            }
        }
        setContent {
            MaterialTheme(colorScheme = VidikonColorScheme) {
                VidikonApp(
                    vm = vm,
                    initialTab = requestedTab.value,
                    tabRequestVersion = requestedTabVersion.intValue,
                    requestedProfileId = requestedProfileId.value,
                    profileRequestVersion = profileRequestVersion.intValue,
                    requestedTopUpAmount = requestedTopUpAmount.value,
                    topUpRequestVersion = topUpRequestVersion.intValue,
                    onProfileRequestHandled = {
                        requestedProfileId.value = null
                        intent?.removeExtra(AppNotifications.EXTRA_PROFILE_ID)
                        profileRequestVersion.intValue += 1
                    },
                    onTopUpRequestHandled = {
                        requestedTopUpAmount.value = null
                        intent?.removeExtra(AppNotifications.EXTRA_OPEN_TOP_UP)
                        intent?.removeExtra(AppNotifications.EXTRA_TOP_UP_AMOUNT)
                    },
                    onTabRequestConsumed = {
                        requestedTab.value = HomeTab.Balance
                        deepLinkConsumed = true
                    },
                    // Закрытие окна оплаты возвращает пользователя на вкладку
                    // «Баланс» — там же откроется итоговый экран.
                    // Если deep-link ещё ждёт, запрошенную вкладку не затираем.
                    onPaymentClosedToBalance = {
                        if (shouldResetRequestedTabOnPaymentClose(
                                notificationOpenPending = vm.uiState.notificationOpenPending,
                                deepLinkTabApplied = requestedTab.value != HomeTab.Balance &&
                                    !deepLinkConsumed,
                            )
                        ) {
                            requestedTab.value = HomeTab.Balance
                            requestedTabVersion.intValue += 1
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (BuildConfig.DEBUG) {
            DemoMode.enableFromIntent(intent)
        }
        // A plain launcher resume must not reset the current tab and subscreen
        // back to Balance; bump versions only for a real notification deep-link.
        if (intent.hasExtra(AppNotifications.EXTRA_OPEN_TAB)) {
            applyNotificationIntent(intent)
            requestedTabVersion.intValue += 1
            profileRequestVersion.intValue += 1
            topUpRequestVersion.intValue += 1
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB_VERSION, requestedTabVersion.intValue)
        outState.putString(KEY_REQUESTED_TAB, requestedTab.value.name)
        outState.putString(KEY_REQUESTED_PROFILE, requestedProfileId.value)
        outState.putInt(KEY_PROFILE_VERSION, profileRequestVersion.intValue)
        outState.putString(KEY_REQUESTED_TOP_UP, requestedTopUpAmount.value)
        outState.putInt(KEY_TOP_UP_VERSION, topUpRequestVersion.intValue)
        outState.putBoolean(KEY_DEEP_LINK_CONSUMED, deepLinkConsumed)
    }

    /**
     * Deep-link помечаем только для тапа по уведомлению: launch-intent с
     * лаунчера extra не несёт. Иначе обычное открытие после долгого простоя
     * держит notificationOpenPending, гасит ошибки и блокирует onAppResumed —
     * неудачный автовход показывал экран входа без объяснения причины.
     */
    private fun applyNotificationIntent(intent: Intent) {
        val tabExtra = intent.getStringExtra(AppNotifications.EXTRA_OPEN_TAB)
            ?: return // обычный запуск с лаунчера — не deep-link
        val profileExtra = intent.getStringExtra(AppNotifications.EXTRA_PROFILE_ID)
        val openTopUp = intent.getBooleanExtra(AppNotifications.EXTRA_OPEN_TOP_UP, false)
        val topUpAmount = intent.getStringExtra(AppNotifications.EXTRA_TOP_UP_AMOUNT)
        // Extra одноразовый: поворот экрана не должен повторно применять
        // старую навигацию из уведомления (после смерти процесса система
        // отдаёт исходный intent заново — это нужный случай).
        intent.removeExtra(AppNotifications.EXTRA_OPEN_TAB)
        intent.removeExtra(AppNotifications.EXTRA_PROFILE_ID)
        intent.removeExtra(AppNotifications.EXTRA_OPEN_TOP_UP)
        intent.removeExtra(AppNotifications.EXTRA_TOP_UP_AMOUNT)
        requestedTab.value = AppNotifications.tabFromExtra(tabExtra)
        requestedProfileId.value = profileExtra
        requestedTopUpAmount.value = if (openTopUp) topUpAmount else null
        deepLinkConsumed = false
        vm.beginNotificationOpen()
    }

    private fun restoreTab(name: String?): HomeTab =
        runCatching { HomeTab.valueOf(name.orEmpty()) }.getOrDefault(HomeTab.Balance)

    private companion object {
        const val KEY_TAB_VERSION = "tab_request_version"
        const val KEY_REQUESTED_TAB = "requested_tab"
        const val KEY_REQUESTED_PROFILE = "requested_profile"
        const val KEY_PROFILE_VERSION = "profile_request_version"
        const val KEY_REQUESTED_TOP_UP = "requested_top_up"
        const val KEY_TOP_UP_VERSION = "top_up_request_version"
        const val KEY_DEEP_LINK_CONSUMED = "deep_link_consumed"
    }

    private var deepLinkConsumed: Boolean = false
}

/**
 * Разблокирован ли экран в текущем процессе. Поворот экрана и смена
 * конфигурации не должны требовать PIN заново, но новый процесс
 * (холодный старт) всегда начинается с заблокированного экрана.
 */
private object AppLockSession {
    var unlocked: Boolean = false
}

@Composable
fun VidikonApp(
    vm: VidikonViewModel = viewModel(),
    initialTab: HomeTab = HomeTab.Balance,
    tabRequestVersion: Int = 0,
    requestedProfileId: String? = null,
    profileRequestVersion: Int = 0,
    requestedTopUpAmount: String? = null,
    topUpRequestVersion: Int = 0,
    onProfileRequestHandled: () -> Unit = {},
    onTopUpRequestHandled: () -> Unit = {},
    onTabRequestConsumed: () -> Unit = {},
    onPaymentClosedToBalance: () -> Unit = {},
) {
    val state = vm.uiState
    val context = LocalContext.current
    val notificationStore = remember { NotificationStateStore(context.applicationContext) }
    var notificationPreferences by remember { mutableStateOf(NotificationPreferences()) }
    val securityStore = remember { SecurityStore(context.applicationContext) }
    // Последнее состояние, уже прочитанное в этом процессе: при повороте
    // не показываем пустой экран и не трогаем зашифрованное хранилище зря.
    val cachedSecurity = remember { SecurityStore.lastKnownSettings() }
    var securitySettings by remember { mutableStateOf(cachedSecurity ?: SecuritySettings()) }
    var securityLoaded by remember { mutableStateOf(cachedSecurity != null) }
    var appLocked by remember {
        mutableStateOf(
            cachedSecurity?.let {
                it.corrupted || (it.enabled && !AppLockSession.unlocked)
            } ?: false,
        )
    }
    val scope = rememberCoroutineScope()

    val protectionEnabled = securitySettings.enabled || securitySettings.corrupted
    // Система снимает снимок для Recents сразу после onPause(), до рекомпозиции:
    // флаг ставим напрямую в обработчике onPause, а не через mutableStateOf.
    var secureWindow by remember { mutableStateOf(false) }
    val hostView = LocalView.current
    DisposableEffect(hostView, secureWindow) {
        if (!hostView.isInEditMode) hostView.setSecureWindow(secureWindow)
        onDispose { }
    }

    // Возвращение на передний план: заявка на оплату могла дождаться
    // зачисления, пока процесс был закрыт, — проверяем сразу.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, protectionEnabled, hostView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    vm.onAppResumed()
                    secureWindow = protectionEnabled && !AppLockSession.unlocked
                    if (!hostView.isInEditMode) hostView.setSecureWindow(secureWindow)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (protectionEnabled) {
                        if (!hostView.isInEditMode) hostView.setSecureWindow(true)
                        secureWindow = true
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    // Уход в фон запирает сразу (если защита включена): PIN
                    // защищает не только холодный старт.
                    if (protectionEnabled) {
                        AppLockSession.unlocked = false
                        appLocked = true
                        if (!hostView.isInEditMode) hostView.setSecureWindow(true)
                        secureWindow = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Чтение настроек входа (первое обращение к Keystore) — только в фоне.
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { securityStore.settings() }
        securitySettings = loaded
        if (!securityLoaded) {
            // Контент до этого не показывался, поэтому решение о замке можно
            // принять только сейчас. Повреждённое хранилище всегда запирает.
            appLocked = loaded.corrupted || (loaded.enabled && !AppLockSession.unlocked)
            secureWindow = appLocked
            securityLoaded = true
        }
    }

    val unlockApp: () -> Unit = {
        AppLockSession.unlocked = true
        appLocked = false
        secureWindow = false
    }

    val refreshSecurity: () -> Unit = {
        scope.launch {
            val updated = withContext(Dispatchers.IO) { securityStore.settings() }
            securitySettings = updated
            if (updated.corrupted) {
                // Защиту нельзя прочитать — не оставляем приложение открытым.
                appLocked = true
                AppLockSession.unlocked = false
                secureWindow = true
            } else if (updated.enabled && !appLocked) {
                // Настройки меняют из уже открытого приложения: включение входа
                // по PIN не должно внезапно запирать экран при следующем повороте.
                AppLockSession.unlocked = true
                secureWindow = false
            }
        }
    }

    // После полного выхода замок должен исчезнуть только если хранилище
    // защиты действительно очищено. Если wipe не удался — остаёмся за PIN.
    val syncSecurityAfterWipe: () -> Unit = {
        scope.launch {
            val updated = withContext(Dispatchers.IO) { securityStore.settings() }
            securitySettings = updated
            val locked = updated.corrupted || updated.enabled
            appLocked = locked
            AppLockSession.unlocked = !locked
            secureWindow = locked
        }
    }

    // Полное удаление данных: профили, уведомления и настройки входа.
    // Порядок очистки задаёт модель (PIN — последним), здесь только UI.
    val wipeAllData: () -> Unit = {
        AppLockSession.unlocked = false
        appLocked = true
        vm.logout(onFinished = syncSecurityAfterWipe)
    }

    // Доведение wipe на холодном старте могло снять PIN: перечитываем настройки
    // защиты, иначе замок оставался бы висеть поверх уже очищенного приложения.
    LaunchedEffect(state.wipeRecovered) {
        if (state.wipeRecovered) syncSecurityAfterWipe()
    }

    // PIN запрашивается только при холодном старте: возврат из фона не запирает
    // приложение, поэтому таймер автоблокировки не нужен.

    val previousToken = remember { mutableStateOf<String?>(null) }

    // SharedPreferences на главном потоке дают jank: настройки читаем в фоне.
    // Первый запуск: сразу спрашиваем разрешение на уведомления (Android 13+),
    // затем — исключение оптимизации батареи. Флаг однократный, чтобы после отказа
    // не дергать пользователя снова.
    var startupPermissionSaveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // rememberSaveable переживает пересоздание Activity: иначе системный диалог
    // батареи открывался повторно, пока batteryRequestShown ещё не записан.
    var startupBatteryPromptPending by rememberSaveable { mutableStateOf(false) }
    var startupBatteryPromptLeft by rememberSaveable { mutableStateOf(false) }
    val requestBatteryExemption = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        startupBatteryPromptPending = false
        startupBatteryPromptLeft = false
        StartupPermissionGate.batteryLaunchInFlight = false
        scope.launch(Dispatchers.IO) { notificationStore.batteryRequestShown = true }
    }
    val requestBatteryOnce: () -> Unit = requestBatteryOnce@{
        if (startupBatteryPromptPending || startupBatteryPromptLeft) return@requestBatteryOnce
        if (StartupPermissionGate.batteryLaunchInFlight) {
            startupBatteryPromptPending = true
            return@requestBatteryOnce
        }
        requestBatteryExemptionOnce(
            context,
            notificationStore,
            onShown = {
                StartupPermissionGate.batteryLaunchInFlight = true
                startupBatteryPromptLeft = false
                startupBatteryPromptPending = true
            },
            launch = { intent -> requestBatteryExemption.launch(intent) },
        )
    }
    val requestStartupPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        // Фиксируем факт показа: callback выполняется после ответа системы,
        // поэтому повтор при следующем запуске будет только если процесс умер
        // во время самого диалога.
        notificationStore.permissionRequestShown = true
        StartupPermissionGate.notificationLaunchInFlight = false
        startupPermissionSaveJob = scope.launch(Dispatchers.IO) {
            if (granted) {
                val current = notificationStore.preferences()
                val updated = current.copy(master = true)
                notificationStore.savePreferences(updated)
                withContext(Dispatchers.Main) { notificationPreferences = updated }
            }
        }
        // Батарею спрашиваем и при отказе от уведомлений: фоновая синхронизация
        // всё равно полезна, а запрос однократный.
        requestBatteryOnce()
    }
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { notificationStore.preferences() }
        notificationPreferences = loaded
        val shouldAsk = withContext(Dispatchers.IO) {
            !notificationStore.permissionRequestShown
        }
        if (!shouldAsk) {
            // Диалог уведомлений уже был обработан, но процесс могли убить до
            // запроса батареи (пока висел системный диалог) — доспрашиваем только батарею.
            // Не дублируем, если callback уже запустил запрос в этой же пересборке.
            requestBatteryOnce()
            return@LaunchedEffect
        }
        val notificationsNeeded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        if (notificationsNeeded) {
            // Если процесс пересоздали во время системного диалога, callback
            // будет доставлен сам — не запускаем второй запрос и не трогаем батарею.
            if (!StartupPermissionGate.notificationLaunchInFlight) {
                StartupPermissionGate.notificationLaunchInFlight = true
                requestStartupPermissions.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            // Разрешение уже есть (или SDK ниже 33): спрашиваем только батарею,
            // не меняя выбор пользователя по master.
            requestBatteryOnce()
            withContext(Dispatchers.IO) { notificationStore.permissionRequestShown = true }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    if (startupBatteryPromptPending) startupBatteryPromptLeft = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (startupBatteryPromptPending && startupBatteryPromptLeft) {
                        startupBatteryPromptPending = false
                        startupBatteryPromptLeft = false
                        StartupPermissionGate.batteryLaunchInFlight = false
                        scope.launch(Dispatchers.IO) { notificationStore.batteryRequestShown = true }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

            LaunchedEffect(state.token) {
        val token = state.token
        if (previousToken.value != token) {
            val wasLoggedIn = previousToken.value != null
            // После смены/выхода: предыдущая абонента уведомления больше не
            // актуальны. Но холодный старт от deep-link уже ведёт через onNewIntent
            // в этот же поток, и применяем вкладку только после токена.
            if (wasLoggedIn && token == null && !state.notificationOpenPending) {
                onTabRequestConsumed()
            }
            // Настройки меняются в авторизованной части; после выхода/смены абонента
            // перечитываем. Первый вход (null -> token) тоже перечитывает, потому что
            // logout стирает prefs и экран не должен показывать старые переключатели.
            // Свежее стартовое согласие не теряем: ждём сохранение и читаем из store.
            startupPermissionSaveJob?.join()
            notificationPreferences = withContext(Dispatchers.IO) {
                NotificationStateStore(context.applicationContext).preferences()
            }
            previousToken.value = token
        }
    }

    // Приветствие после входа теперь живёт в состоянии модели
    // (greetingActive): флаг ставится синхронно с токеном, поэтому кабинет
    // не успевает отрисоваться до приветствия — раньше мелькал баланс.

    // Системное разрешение спрашиваем только по действию пользователя на экране
    // уведомлений, а не на холодном старте: иначе отказ менял бы настройки
    // приложения без явного запроса.

    LaunchedEffect(Unit) {
        vm.initialize()
    }

    // Тап по уведомлению: если сессии нет, восстанавливаем её тихо из
    // сохранённого профиля. Вкладку применит HomeScreen только после токена.
    LaunchedEffect(
        tabRequestVersion,
        appLocked,
        state.token,
        state.pendingToken,
        state.profilesLoaded,
        state.loading,
        state.profileBusy,
        state.notificationOpenPending,
        state.autoLoggingIn,
        state.wipePending,
        state.profilesDamaged,
    ) {
        if (!state.notificationOpenPending || appLocked) return@LaunchedEffect
        if (state.pendingToken != null || !state.profilesLoaded) return@LaunchedEffect
        if (state.loading || state.profileBusy) return@LaunchedEffect
        if (state.autoLoggingIn || state.wipePending || state.profilesDamaged) return@LaunchedEffect
        if (state.token == null) vm.loginForNotification()
    }

    // Переход из уведомления к нужному абоненту. Пока приложение за замком
    // или идёт обязательная смена пароля — ждём. После обработки запрос
    // сбрасывается, чтобы повторная разблокировка не переключила профиль снова.
    // Переключение принято, но ещё выполняется: запрос помечаем обработанным
    // только по завершении попытки, а не в момент запуска.
    var profileSwitchAccepted by remember { mutableStateOf(false) }
    LaunchedEffect(
        requestedProfileId,
        profileRequestVersion,
        appLocked,
        state.token,
        state.pendingToken,
        state.profilesLoaded,
        state.loading,
        state.profileBusy,
        state.passwordChangeBusy,
        state.paymentBusy,
        state.voluntaryBusy,
        state.tariffListBusy,
        state.tariffChangeBusy,
        state.activeProfileId,
        state.paymentGatewayUrl,
        state.paymentResult,
        state.paymentResultPending,
    ) {
        val id = requestedProfileId ?: run {
            profileSwitchAccepted = false
            return@LaunchedEffect
        }
        if (appLocked) return@LaunchedEffect
        if (shouldDeferNotificationNavigation(
                state.paymentBusy,
                state.paymentGatewayUrl != null,
                state.paymentResult != null || state.paymentResultPending,
            )
        ) {
            return@LaunchedEffect
        }
        if (state.pendingToken != null) return@LaunchedEffect
        // На холодном старте профили ещё читаются в фоне: до первого ответа
        // хранилища «профиль не найден» — не факт, что он удалён.
        if (!vm.uiState.profilesLoaded) return@LaunchedEffect
        if (vm.uiState.profileBusy) return@LaunchedEffect
        if (profileSwitchAccepted) {
            profileSwitchAccepted = false
            // Успех — только если нужный абонент уже активен или его больше нет.
            // Если старт переключения не состоялся, deep-link не гасим.
            if (state.activeProfileId == id || state.savedProfiles.none { it.id == id }) {
                onProfileRequestHandled()
            }
            return@LaunchedEffect
        }
        val current = vm.uiState
        val needsLogin = current.token == null || id != current.activeProfileId
        if (!needsLogin) {
            onProfileRequestHandled()
            return@LaunchedEffect
        }
        if (current.savedProfiles.none { it.id == id }) {
            // Профиль удалён — запрос больше не актуален.
            onProfileRequestHandled()
            return@LaunchedEffect
        }
        // Ошибки смены абонента из уведомления не показываем: пользователь
        // ждёт нужную вкладку. Отказ по busy не потребляем — эффект
        // перезапустится, когда флаг снимется.
        if (vm.switchProfile(id, silent = true)) profileSwitchAccepted = true
    }

    // Синяя шапка кабинета видна только без замка, итога оплаты и шлюза:
    // на светлых оверлеях светлые иконки статус-бара пропали бы.
    val lockVisible = appLocked && (securitySettings.enabled || securitySettings.corrupted)
    val greetingOnScreen = greetingVisible(
        greetingActive = state.greetingActive,
        lockVisible = lockVisible,
    )
    // После раскрытия круга приветствие уже закрывает весь экран: под ним
    // можно держать кабинет, чтобы уход вверх открывал главную, а не логин
    // с номером договора.
    var greetingCovered by remember { mutableStateOf(false) }
    LaunchedEffect(greetingOnScreen) {
        if (!greetingOnScreen) greetingCovered = false
    }
    val cabinetHeaderVisible = securityLoaded &&
        state.pendingToken == null &&
        state.token != null &&
        !state.greetingActive &&
        !lockVisible &&
        state.paymentResult == null &&
        state.paymentGatewayUrl == null
    CabinetStatusBarAppearance(active = cabinetHeaderVisible)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize().lockHidesUnderlyingUi(lockVisible)) {
            if (!securityLoaded) {
                // Настройки замка ещё читаются в фоне: не показываем ни вход,
                // ни данные, иначе при включённой защите контент мелькнёт
                // до появления замка.
                Box(modifier = Modifier.fillMaxSize())
            } else {
            when {
                // Требование смены пароля важнее уже открытой сессии: оно может
                // прийти при фоновом повторном входе (reauthenticate), когда
                // token ещё не сброшен. Иначе экран смены не показывается и
                // кабинет бесконечно отвечает ошибкой.
                state.pendingToken != null -> ForceChangePasswordScreen(
                    padding = padding,
                    vm = vm,
                    onSkip = {
                        // При ручном входе пароль ещё не сохранён, но он есть
                        // в состоянии сессии — берём его оттуда.
                        // Busy и пустые данные не отказ: deep-link не гасим.
                        if (vm.skipPasswordChange(
                                vm.uiState.sessionLogin.orEmpty(),
                                vm.uiState.sessionPassword.orEmpty(),
                            )
                        ) {
                            // Отказ от смены пароля завершает запрос из уведомления:
                            // иначе после возврата сессии снова переключим абонента.
                            onProfileRequestHandled()
                            onTopUpRequestHandled()
                            onTabRequestConsumed()
                        }
                    },
                )
                // Приветствие не стартует под PIN: иначе анимация досрочно
                // вызовет dismissGreeting, и после разблокировки имя не покажется.
                state.token != null -> {
                    // Пока круг раскрывается, под приветствием остаётся фон
                    // предыдущего экрана: логин при ручном входе, сплэш при
                    // автовходе. После покрытия всего экрана фон меняется на
                    // кабинет — иначе 600 мс выхода показывают логин с договором.
                    val underlay = greetingUnderlay(
                        greetingFromAutoLogin = state.greetingFromAutoLogin,
                        greetingCovered = greetingCovered && greetingOnScreen,
                    )
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (!greetingOnScreen || underlay == GreetingUnderlay.HOME) {
                            HomeScreen(
                                padding = padding,
                                vm = vm,
                                initialTab = initialTab,
                                tabRequestVersion = tabRequestVersion,
                                requestedProfileId = requestedProfileId,
                                requestedTopUpAmount = requestedTopUpAmount,
                                topUpRequestVersion = topUpRequestVersion,
                                onTopUpRequestHandled = onTopUpRequestHandled,
                                onTabRequestConsumed = onTabRequestConsumed,
                                notificationPreferences = notificationPreferences,
                                onNotificationPreferencesChange = { updated ->
                                    notificationPreferences = updated
                                    notificationStore.savePreferences(updated)
                                },
                                // Пароль сохраняет модель профиля; здесь нужно только
                                // закрыть экран после успешной смены.
                                onPasswordChanged = { },
                                securityStore = securityStore,
                                securitySettings = securitySettings,
                                onSecurityChanged = refreshSecurity,
                                onWipeAll = wipeAllData,
                                appLocked = lockVisible,
                            )
                        } else if (underlay == GreetingUnderlay.SPLASH) {
                            SplashView()
                        } else {
                            LoginScreen(
                                padding = PaddingValues(0.dp),
                                vm = vm,
                                initialLogin = vm.uiState.sessionLogin.orEmpty(),
                                onLogin = { _, _ -> },
                            )
                        }
                        if (greetingOnScreen) {
                            GreetingScreen(
                                name = greetingName(vm.uiState.activeProfile?.fio),
                                onCovered = { greetingCovered = true },
                                onFinished = {
                                    greetingCovered = false
                                    vm.dismissGreeting()
                                },
                            )
                        }
                    }
                }
                // Автовход по сохранённому профилю или ещё читающиеся профили:
                // стартовый флоу не показываем — брендовый сплэш (иначе экран
                // с «Войти» мелькает на холодном старте до готовности сессии).
                // Системный спиннер в этот момент скрыт (см. оверлей ниже).
                state.autoLoggingIn || !state.profilesLoaded -> SplashView()
                state.profilesUnreadable -> ProfileStorageRetryScreen(
                    onRetry = { vm.retryUnreadableProfiles() },
                )
                else -> StartFlow(
                    vm = vm,
                    onLogin = { login, password ->
                        vm.login(login, password)
                    },
                )
            }

            // Системный спиннер не нужен, пока автовход показывает брендовый
            // сплэш: два лоадера поверх друг друга выглядели бы дублированием.
            val splashActive = state.autoLoggingIn && state.token == null
            // Пока приветствие на экране, кабинет уже может грузиться под ним:
            // системный спиннер не должен перекрывать сцену с именем.
            if ((state.loading || state.profileBusy) && !splashActive && !greetingOnScreen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        // Пока идёт загрузка или смена профиля, касания не
                        // должны доходить до кнопок под оверлеем: операция
                        // ушла бы на ещё не сменившийся репозиторий.
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            // Нативное окно оплаты — поверх всего: шлюз внутри приложения,
            // ввод карты остаётся на HTTPS-странице шлюза. Закрытие окна
            // возвращает на вкладку «Баланс» и показывает итог — но только
            // если пользователь дошёл дальше страницы ввода карты.
            state.paymentGatewayUrl?.let { url ->
                PaymentGatewayScreen(
                    url = url,
                    onClose = { progressed ->
                        vm.paymentWindowClosed(progressed)
                        onPaymentClosedToBalance()
                    },
                )
            }

            // Итог оплаты: крупный статус и свежий баланс при зачислении.
            state.paymentResult?.let { result ->
                PaymentResultScreen(
                    result = result,
                    onClose = {
                        val pendingDeepLink = vm.uiState.notificationOpenPending
                        vm.dismissPaymentResult()
                        if (paymentResultCloseSwitchesToBalance() &&
                            shouldResetRequestedTabOnPaymentClose(pendingDeepLink)
                        ) {
                            onPaymentClosedToBalance()
                        }
                    },
                )
            }

            }

            }

            if (lockVisible) {
                AppLockScreen(
                    store = securityStore,
                    settings = securitySettings,
                    onUnlocked = { unlockApp() },
                    onWipe = wipeAllData,
                    onRetry = {
                        scope.launch {
                            val loaded = withContext(Dispatchers.IO) { securityStore.settings() }
                            securitySettings = loaded
                            // Fail-closed: пока хранилище не читается, замок остаётся.
                            appLocked = loaded.corrupted ||
                                (loaded.enabled && !AppLockSession.unlocked)
                            if (!loaded.corrupted && !loaded.enabled) {
                                AppLockSession.unlocked = true
                                appLocked = false
                            }
                        }
                    },
                )
            }

            // Диалог поверх стартового флоу: повреждённый список нельзя
            // показывать как обычный пустой экран первого запуска.
            if (securityLoaded &&
                !appLocked &&
                state.profilesLoaded &&
                state.profilesDamaged &&
                !state.wipePending
            ) {
                ProfileDamageDialog(vm = vm)
            }
        }
    }
}

@Composable
private fun ProfileStorageRetryScreen(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Не удалось прочитать сохранённых абонентов",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Зашифрованное хранилище временно недоступно. Данные не стёрты.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text("Повторить")
        }
    }
}

@Composable
private fun ProfileDamageDialog(vm: VidikonViewModel) {
    val state = vm.uiState
    var confirmReset by remember { mutableStateOf(false) }
    val survivors = state.savedProfiles.size
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.profiles_damaged_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.profiles_damaged_banner))
                Text(stringResource(R.string.profiles_damaged_text))
                Text(
                    if (survivors > 0) {
                        stringResource(R.string.profiles_damaged_survivors, survivors)
                    } else {
                        stringResource(R.string.profiles_damaged_none)
                    },
                )
                if (state.profilesCopySaved) {
                    Text(stringResource(R.string.profiles_damaged_copy_saved))
                }
                state.profileRecoveryMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (confirmReset) {
                    Text(stringResource(R.string.profiles_damaged_reset_confirm))
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(
                    onClick = { vm.saveDamagedProfilesCopy() },
                    enabled = !state.profileRecoveryBusy,
                ) {
                    Text(stringResource(R.string.profiles_damaged_save_copy))
                }
                TextButton(
                    onClick = { vm.continueWithoutDamagedProfiles() },
                    enabled = !state.profileRecoveryBusy,
                ) {
                    Text(stringResource(R.string.profiles_damaged_continue))
                }
                if (state.profilesCanRollback) {
                    TextButton(
                        onClick = { vm.restoreDamagedProfiles() },
                        enabled = !state.profileRecoveryBusy,
                    ) {
                        Text(stringResource(R.string.profiles_damaged_restore))
                    }
                }
                TextButton(
                    onClick = {
                        if (confirmReset) {
                            confirmReset = false
                            vm.resetDamagedProfiles()
                        } else {
                            confirmReset = true
                        }
                    },
                    enabled = !state.profileRecoveryBusy,
                ) {
                    Text(stringResource(R.string.profiles_damaged_reset))
                }
            }
        },
    )
}

@Composable
fun LoginScreen(
    padding: PaddingValues,
    vm: VidikonViewModel,
    initialLogin: String,
    onLogin: (String, String) -> Unit,
) {
    var login by remember { mutableStateOf(initialLogin) }
    var password by remember { mutableStateOf("") }
    val savedProfiles = vm.uiState.savedProfiles
    val context = LocalContext.current

    // Профили читаются в фоне после первого кадра: подставляем логин,
    // когда он появился, но не затираем уже введённый пользователем текст.
    LaunchedEffect(initialLogin) {
        if (login.isBlank()) login = initialLogin
    }

    Column(
        modifier = Modifier
            .padding(padding)
            .fillMaxSize()
            .background(colorResource(R.color.start_background))
            .imePadding()
            // При открытой клавиатуре и крупном шрифте форма должна
            // прокручиваться, иначе кнопка «Войти» уходит за экран.
            .verticalScroll(rememberScrollState()),
    ) {
        // Синий брендированный хедер: логотип и заголовок «Вход».
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colorResource(R.color.vidikon_blue_dark),
                            colorResource(R.color.vidikon_blue_dark),
                            colorResource(R.color.vidikon_blue_light),
                        ),
                    ),
                )
                .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 26.dp, bottom = 42.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.start_logo),
                    contentDescription = "Видикон",
                    modifier = Modifier.width(160.dp),
                    contentScale = ContentScale.FillWidth,
                )
                Text(
                    text = stringResource(R.string.login_screen_title),
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        // Карточка формы наплывает на скруглённый низ хедера.
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .offset(y = (-20).dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                StartField(
                    label = stringResource(R.string.login_hint),
                    value = login,
                    onValueChange = { login = it },
                )
                StartField(
                    label = stringResource(R.string.password_hint),
                    value = password,
                    onValueChange = { password = it },
                    isPassword = true,
                )
                // Пока не завершён прерванный выход, вход закрыт: новый профиль
                // был бы стёрт при следующем старте, когда очистка доведётся
                // до конца. По референсу кнопка на время загрузки сжимается
                // в круг с фигурами логотипа.
                val busy = vm.uiState.loading
                val configuration = LocalConfiguration.current
                val fullButtonWidth = (configuration.screenWidthDp - 72).dp
                val buttonWidth by animateDpAsState(
                    targetValue = if (busy) 52.dp else fullButtonWidth,
                    animationSpec = tween(250),
                    label = "loginButtonWidth",
                )
                val loginInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = { onLogin(login, password) },
                    enabled = !busy && !vm.uiState.wipePending &&
                        login.isNotBlank() && password.isNotBlank(),
                    interactionSource = loginInteraction,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.vidikon_blue),
                        contentColor = Color.White,
                        disabledContainerColor = if (busy) {
                            colorResource(R.color.vidikon_blue)
                        } else {
                            colorResource(R.color.vidikon_button_disabled)
                        },
                        disabledContentColor = Color.White,
                    ),
                    modifier = Modifier
                        .pressScale(loginInteraction)
                        .width(buttonWidth)
                        .height(52.dp),
                ) {
                    if (busy) {
                        LogoLoader(size = 30.dp)
                    } else {
                        Text(
                            text = stringResource(R.string.login_button),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                val forgotPhone = stringResource(R.string.forgot_password_phone)
                TextButton(
                    onClick = { openDialer(context, forgotPhone) },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = stringResource(R.string.forgot_password),
                        color = colorResource(R.color.vidikon_blue),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val successMessage = vm.uiState.successMessage
            if (successMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = successMessage,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            val message = vm.uiState.message
            if (message != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            if (vm.uiState.profilesDamaged) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.profiles_damaged_banner),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            if (savedProfiles.isNotEmpty()) {
                // Профили остаются после неудачного автовхода: сеть могла
                // пропасть, а пароли и снимки сохранены. Тап подставляет данные
                // в форму — пользователь сам решает, когда нажать «Войти».
                Text(
                    text = stringResource(R.string.saved_profiles_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    LazyColumn(modifier = Modifier.heightIn(max = 168.dp)) {
                        items(savedProfiles, key = { it.id }) { profile ->
                            SavedProfileRow(
                                profile = profile,
                                active = profile.id == vm.uiState.activeProfileId,
                                onClick = {
                                    login = profile.login
                                    password = profile.password
                                },
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SavedProfileRow(
    profile: Profile,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profile.contract?.takeIf { it.isNotBlank() } ?: profile.login,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = profile.address?.takeIf { it.isNotBlank() } ?: profile.login,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (active) {
                Text(
                    text = "Активный",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "Выбрать",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun ForceChangePasswordScreen(
    padding: PaddingValues,
    vm: VidikonViewModel,
    onSkip: () -> Unit,
) {
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .padding(padding)
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.change_password_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        val requirements = vm.uiState.passwordChangeForm?.requirements
        if (requirements != null) {
            Text(text = requirements, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = newPassword,
            onValueChange = {
                newPassword = it
                localError = null
            },
            label = { Text(stringResource(R.string.new_password_hint)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = confirm,
            onValueChange = {
                confirm = it
                localError = null
            },
            label = { Text(stringResource(R.string.confirm_password_hint)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                localError = when {
                    newPassword.length < 6 -> "Пароль не должен быть меньше 6 символов"
                    newPassword != confirm -> "Пароли не совпадают"
                    else -> null
                }
                if (localError == null) vm.changePassword(newPassword, confirm)
            },
            enabled = !vm.uiState.loading && newPassword.isNotBlank() && confirm.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.change_password_button))
        }
        Button(
            onClick = onSkip,
            enabled = !vm.uiState.loading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Не менять пароль")
        }
        val error = localError ?: vm.uiState.message
        if (error != null) {
            Text(text = error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun PasswordChangeContent(
    form: PasswordChangeForm?,
    busy: Boolean,
    message: String?,
    currentSessionPassword: String,
    onSubmit: (String, String, String) -> Unit,
    onRetry: () -> Unit = {},
) {
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var currentError by remember { mutableStateOf<String?>(null) }
    var newPasswordError by remember { mutableStateOf<String?>(null) }
    var confirmError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (busy && form == null) {
            CircularProgressIndicator()
        }
        OutlinedTextField(
            value = current,
            onValueChange = {
                current = it
                currentError = null
            },
            label = { Text("Текущий пароль") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = currentError != null,
            supportingText = currentError?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = newPassword,
            onValueChange = {
                newPassword = it
                newPasswordError = null
            },
            label = { Text("Новый пароль") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = newPasswordError != null,
            supportingText = newPasswordError?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = confirm,
            onValueChange = {
                confirm = it
                confirmError = null
            },
            label = { Text("Подтверждение пароля") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = confirmError != null,
            supportingText = confirmError?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                currentError = null
                newPasswordError = null
                confirmError = null
                when {
                    newPassword.length < 6 ->
                        newPasswordError = "Пароль не должен быть меньше 6 символов"

                    newPassword != confirm -> confirmError = "Пароли не совпадают"
                    current != currentSessionPassword -> currentError = "Неверный пароль"
                    else -> onSubmit(current, newPassword, confirm)
                }
            },
            enabled = !busy && form != null &&
                current.isNotBlank() && newPassword.isNotBlank() && confirm.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Сменить")
        }
        message?.let {
            Text(text = it, color = MaterialTheme.colorScheme.error)
        }
        // Форма не загрузилась: без неё смена пароля невозможна, поэтому
        // предлагаем повторить загрузку, а не оставляем поля «мёртвыми».
        if (form == null && !busy && message != null) {
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TariffChangeContent(
    state: UiState,
    onCheckAvailability: () -> Unit,
    onOpenTariffList: () -> Unit,
    onOpenTariffCatalog: () -> Unit,
) {
    val context = LocalContext.current
    val textStyle = MaterialTheme.typography.labelLarge

    // Доступность смены тарифа спрашиваем у кабинета при каждом открытии:
    // у части аккаунтов step=1 не возвращает учётных записей.
    LaunchedEffect(Unit) { onCheckAvailability() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // При крупном шрифте/маленьком экране кнопка «звоните» внизу
            // уезжала за пределы экрана: как остальные подэкраны, прокручиваем.
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Если Вы решили изменить тариф, но не знаете какой выбрать — воспользуйтесь ",
                style = textStyle,
            )
            Button(
                onClick = onOpenTariffCatalog,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(text = "подбором тарифов", style = textStyle)
            }
        }
        // Одна пустая строка для воздушности между блоками.
        Text(text = "", style = textStyle)
        Text(
            text = "Смена тарифного плана осуществляется только при наличии технической возможности",
            style = textStyle,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "Чтобы оставить заявку ", style = textStyle)
            Button(
                onClick = { openDialer(context, SupportLinks.PHONE) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(text = "звоните", style = textStyle)
            }
            // «Изменить» в одной строке с «звоните»: на узких экранах строка
            // аккуратно переносится (FlowRow), без отдельной висящей кнопки.
            if (state.tariffAvailable == true) {
                Text(text = "или", style = textStyle)
                Button(
                    onClick = onOpenTariffList,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(text = "измените", style = textStyle)
                }
            }
        }
    }
}

private enum class HomeSubScreen {
    PAY, PROMISED, SPENDING, HISTORY, PASSWORD, TARIFF, TARIFF_LIST, TARIFF_CONFIRM, NOTIFICATION_SETTINGS, VOLUNTARY, ADD_PROFILE,
    MARKET_ALBUMS, MARKET_PRODUCTS, MARKET_PRODUCT, AVAILABLE_INTERNET,
}

/** Экран «Тарифы, доступные для смены» (step=2 сайта). */
@Composable
fun TariffListContent(
    state: UiState,
    onSelect: (TariffOption) -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.tariffListBusy && state.tariffOptions.isEmpty()) {
            Text(text = "Загружаем тарифы…", style = MaterialTheme.typography.bodyMedium)
            CircularProgressIndicator()
        }
        state.tariffListMessage?.let { message ->
            Text(text = message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
        // Без LazyColumn: внешний verticalScroll не дружит с вложенным
        // ленивым списком (краш на измерении), а тарифов всегда немного.
        state.tariffOptions.forEach { option ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(text = option.name, style = MaterialTheme.typography.titleMedium)
                    if (option.description.isNotBlank()) {
                        Text(text = option.description, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(text = option.fee, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onSelect(option) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Выбрать")
                    }
                }
            }
        }
    }
}

/** Экран подтверждения смены тарифа (step=3 сайта). */
@Composable
fun TariffConfirmContent(
    state: UiState,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val info = state.tariffChangeInfo
    var date by rememberSaveable { mutableStateOf("") }
    var dateInitialized by rememberSaveable { mutableStateOf(false) }
    // Форма приходит после первой композиции: дату по умолчанию ставим,
    // когда она появилась, и не перетираем выбор пользователя.
    LaunchedEffect(info?.defaultDate) {
        val suggested = info?.defaultDate
        if (!dateInitialized && !suggested.isNullOrBlank()) {
            date = suggested
            dateInitialized = true
        }
    }
    // Дата не раньше 1-го числа следующего месяца (как на сайте).
    val moscowDay = cabinetCalendar().let {
        it.get(Calendar.YEAR) * 10_000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH)
    }
    val minMillis = remember(moscowDay) { firstOfNextMonthUtcMillis() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (info == null) {
            if (state.tariffChangeBusy) {
                Text(text = "Готовим форму смены тарифа…", style = MaterialTheme.typography.bodyMedium)
                CircularProgressIndicator()
            } else {
                Text(
                    text = state.tariffChangeMessage
                        ?: "Форма смены тарифа недоступна. Вернитесь к списку тарифов.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            return@Column
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Внимание! Смена тарифного плана разрешена не ранее 1-го числа следующего календарного месяца после последней запланированной смены тарифа!",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ReadOnlyField(label = "Учётная запись", value = info.account)
        ReadOnlyField(label = "Выбранный тарифный план", value = info.tariff)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Дата смены тарифного плана:",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            DateField(
                label = "Дата",
                value = date,
                modifier = Modifier.weight(1f),
                minMillis = minMillis,
                // Календарь открывается на ранее выбранной дате, а если её ещё
                // нет — сразу на 1-м числе следующего месяца (первом доступном).
                initialMillis = ymdToUtcMillis(date)?.takeIf { it >= minMillis } ?: minMillis,
                onSelect = { date = it },
            )
        }
        state.tariffChangeMessage?.let { message ->
            Text(
                text = message,
                color = if (state.tariffChangeMessageSuccess) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        Button(
            onClick = { onSubmit(date) },
            enabled = tariffSubmitEnabled(
                dateAllowed = tariffDateAllowed(date, minMillis),
                busy = state.tariffChangeBusy,
                alreadySucceeded = state.tariffChangeMessageSuccess,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Сменить")
        }
        Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text("Отменить")
        }
    }
}

/** Экран «Другие доступные тарифы»: подборки каталога VK-маркета. */
@Composable
fun MarketAlbumsContent(
    state: UiState,
    onOpenAlbum: (MarketAlbum) -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.marketAlbumsBusy && state.marketAlbums.isEmpty()) {
            Text(text = "Загружаем каталог…", style = MaterialTheme.typography.bodyMedium)
            CircularProgressIndicator()
        }
        state.marketAlbumsMessage?.let { message ->
            Text(text = message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
        // Кнопки-картинки друг за другом, как на странице VK-маркета:
        // названия уже нарисованы на обложках — подпись не нужна.
        state.marketAlbums.forEach { album ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAlbum(album) },
            ) {
                AsyncImage(
                    model = album.coverUrl,
                    contentDescription = album.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.93f),
                    contentScale = ContentScale.FillWidth,
                )
            }
        }
    }
}

/** Список тарифов выбранной подборки: фото, название, цена. */
@Composable
fun MarketProductsContent(
    state: UiState,
    onOpenProduct: (MarketProduct) -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.marketProductsBusy && state.marketProducts.isEmpty()) {
            Text(text = "Загружаем тарифы…", style = MaterialTheme.typography.bodyMedium)
            CircularProgressIndicator()
        }
        state.marketProductsMessage?.let { message ->
            Text(text = message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
        state.marketProducts.forEach { product ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenProduct(product) },
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = product.imageUrl,
                        contentDescription = product.title,
                        modifier = Modifier.size(width = 84.dp, height = 100.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = product.title, style = MaterialTheme.typography.titleMedium)
                        product.price?.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

/** Карточка товара: большая картинка, цена и полное описание. */
@Composable
fun MarketProductContent(product: MarketProduct?) {
    if (product == null) return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!product.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = product.imageUrl,
                contentDescription = product.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp),
                contentScale = ContentScale.Fit,
            )
        }
        Text(text = product.title, style = MaterialTheme.typography.headlineSmall)
        product.price?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, style = MaterialTheme.typography.titleMedium)
        }
        product.description?.takeIf { it.isNotBlank() }?.let { description ->
            // Text сохраняет переносы строк описания с VK.
            Text(text = description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Первое число следующего месяца по Москве, в UTC-мс шкалы DatePicker. */
internal fun firstOfNextMonthUtcMillis(calendar: Calendar = cabinetCalendar()): Long {
    val year = calendar.get(Calendar.YEAR)
    val month = calendar.get(Calendar.MONTH) + 2
    val nextYear = if (month > 12) year + 1 else year
    val nextMonth = if (month > 12) 1 else month
    val next = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(nextYear, nextMonth - 1, 1)
    }
    return next.timeInMillis
}

/** Ручной ввод даты смены тарифа не должен обходить нижнюю границу календаря. */
internal fun tariffDateAllowed(date: String, minMillis: Long): Boolean {
    val millis = ymdToUtcMillis(date) ?: return false
    return millis >= minMillis
}

/** «ГГГГ-ММ-ДД» в UTC-миллисекундах шкалы DatePicker; null для некорректных дат. */
internal fun ymdToUtcMillis(value: String): Long? {
    val parts = value.split("-")
    if (parts.size != 3) return null
    val (year, month, day) = parts.map { it.toIntOrNull() ?: return null }
    val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(year, month - 1, day)
    }
    // Calendar нормализует переполнение (13-й месяц, 32-е число):
    // некорректные даты отсеиваем проверкой, что компоненты не «уехали».
    return if (c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == month - 1 &&
        c.get(Calendar.DAY_OF_MONTH) == day
    ) c.timeInMillis else null
}

/** Подпись нижней вкладки: всегда одна строка и одна высота у всех кнопок. */
@Composable
private fun TabLabel(text: String) {
    Text(
        text = text,
        // Шесть вкладок делят ширину экрана на равные колонки, и стандартный
        // кегль не оставляет запаса: «Платежи», «Новости» и «Помощь» переносились
        // на две строки, из-за чего кнопки стояли на разной высоте. Уменьшенный
        // кегль даёт запас при увеличенном системном шрифте, а мягкий перенос
        // запрещён — подпись физически не может встать в две строки.
        style = TextStyle(fontSize = 11.5.sp),
        maxLines = 1,
        softWrap = false,
        // Внутренние отступы NavigationBarItem сужают слот подписи: при крупном
        // системном шрифте текст в нём обрезался по краю. requiredWidth снимает
        // это ограничение — подпись центрируется в своей колонке целиком,
        // без переноса и без обрезки.
        modifier = Modifier.requiredWidth(IntrinsicSize.Min),
        overflow = TextOverflow.Ellipsis,
    )
}

/** Глубина подэкранов для направления анимации перехода (push/pop). */
private fun homeSubScreenDepth(screen: HomeSubScreen?): Int = when (screen) {
    null -> 0
    HomeSubScreen.PAY, HomeSubScreen.SPENDING, HomeSubScreen.HISTORY, HomeSubScreen.PASSWORD, HomeSubScreen.TARIFF,
    HomeSubScreen.NOTIFICATION_SETTINGS, HomeSubScreen.VOLUNTARY, HomeSubScreen.ADD_PROFILE,
    HomeSubScreen.MARKET_ALBUMS, HomeSubScreen.AVAILABLE_INTERNET,
    -> 1
    HomeSubScreen.PROMISED, HomeSubScreen.TARIFF_LIST, HomeSubScreen.MARKET_PRODUCTS -> 2
    HomeSubScreen.TARIFF_CONFIRM, HomeSubScreen.MARKET_PRODUCT -> 3
}

@Composable
fun HomeScreen(
    padding: PaddingValues,
    vm: VidikonViewModel,
    initialTab: HomeTab = HomeTab.Balance,
    tabRequestVersion: Int = 0,
    requestedProfileId: String? = null,
    requestedTopUpAmount: String? = null,
    topUpRequestVersion: Int = 0,
    onTopUpRequestHandled: () -> Unit = {},
    onTabRequestConsumed: () -> Unit = {},
    notificationPreferences: NotificationPreferences,
    onNotificationPreferencesChange: (NotificationPreferences) -> Unit,
    onPasswordChanged: (String) -> Unit,
    securityStore: SecurityStore,
    securitySettings: SecuritySettings,
    onSecurityChanged: () -> Unit,
    onWipeAll: () -> Unit,
    appLocked: Boolean = false,
) {
    var tab by rememberSaveable(
        stateSaver = Saver<HomeTab, String>(
            save = { it.name },
            restore = { name ->
                runCatching { HomeTab.valueOf(name) }.getOrDefault(HomeTab.Balance)
            },
        ),
    ) { mutableStateOf(initialTab) }
    var subScreen by rememberSaveable(
        stateSaver = Saver<HomeSubScreen?, String>(
            save = { it?.name },
            restore = { name ->
                name?.let { runCatching { HomeSubScreen.valueOf(it) }.getOrNull() }
            },
        ),
    ) { mutableStateOf<HomeSubScreen?>(null) }
    var profilePanelOpen by rememberSaveable { mutableStateOf(false) }
    var tariffConfirmVgid by rememberSaveable { mutableStateOf<String?>(null) }
    var tariffConfirmTarid by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<Profile?>(null) }
    val state = vm.uiState
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val canGoBack = remember { mutableStateOf(false) }
    val context = LocalContext.current

    // WebView поддержки живёт, пока открыт кабинет: смена вкладки только
    // отцепляет его от контейнера и возвращает обратно без перезагрузки формы.
    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.let { view ->
                view.stopLoading()
                (view.parent as? ViewGroup)?.removeView(view)
                // Форма поддержки может содержать персональные данные. При
                // завершении сеанса не оставляем их в кэше, истории и DOM storage
                // для следующего человека за этим устройством.
                view.clearFormData()
                view.clearHistory()
                view.clearCache(true)
                WebStorage.getInstance().deleteAllData()
                expireWebViewCookies(view.url)
                view.destroy()
            }
            webViewRef.value = null
        }
    }

    LaunchedEffect(state.successMessage) {
        if (state.successMessage != null) {
            delay(4_000)
            vm.clearSuccessMessage()
        }
    }

    // Тап по уведомлению при уже открытом приложении должен сменить вкладку
    // и закрыть вложенный экран, даже если та же вкладка запрошена повторно.
    // При первом показе вкладка уже равна initialTab; эффект нужен только
    // для новых запросов, иначе поворот сбрасывал бы навигацию.
    val handledTabVersion = rememberSaveable { mutableIntStateOf(tabRequestVersion) }
    LaunchedEffect(
        tabRequestVersion,
        state.token,
        state.pendingToken,
        state.notificationOpenPending,
        state.paymentBusy,
        state.paymentGatewayUrl,
        state.paymentResult,
        state.paymentResultPending,
    ) {
        // Холодный старт: версия уже «обработана», но deep-link ещё держится —
        // применяем вкладку сразу после подтверждения сессии.
        val versionChanged = handledTabVersion.intValue != tabRequestVersion
        val pendingOpen = state.notificationOpenPending
        if (!pendingOpen) {
            // Отказ от смены пароля снимает pending: запрошенную вкладку
            // больше не применяем, даже если версия запроса ещё не отмечена.
            if (versionChanged) handledTabVersion.intValue = tabRequestVersion
            return@LaunchedEffect
        }
        // pendingOpen: холодный старт применяет вкладку, даже если версия
        // уже совпала с handledTabVersion.
        // Из уведомления вкладку запросили до подтверждения сессии. Ждём токен,
        // иначе автологин/смена пароля перезаписали бы deep-link на «Баланс».
        if (state.token == null || state.pendingToken != null) return@LaunchedEffect
        // Пока открыт шлюз, итог оплаты или идёт отправка, deep-link не закрывает окно.
        if (shouldDeferNotificationNavigation(
                state.paymentBusy,
                state.paymentGatewayUrl != null,
                state.paymentResult != null || state.paymentResultPending,
            )
        ) {
            return@LaunchedEffect
        }
        handledTabVersion.intValue = tabRequestVersion
        tab = initialTab
        // Уход с подэкрана по уведомлению должен закрыть формы так же, как «Назад».
        vm.closePayment()
        vm.closeTariffScreens()
        vm.closeVoluntaryBlock()
        vm.closeMarketScreens()
        vm.closeAvailableInternet()
        subScreen = null
        profilePanelOpen = false
        // Запрос из уведомления применён: сбрасываем его, чтобы после выхода
        // и повторного входа (без смерти процесса) не открывалась старая вкладка.
        vm.consumeNotificationOpen()
        onTabRequestConsumed()
    }

    // Тап по уведомлению о блокировке по балансу открывает ту же форму
    // пополнения, что кнопка «Пополнить» на главной, с уже подставленной суммой.
    LaunchedEffect(
        topUpRequestVersion,
        requestedTopUpAmount,
        requestedProfileId,
        state.token,
        state.pendingToken,
        state.notificationOpenPending,
        state.activeProfileId,
        state.loading,
        state.profileBusy,
        state.paymentBusy,
        state.paymentGatewayUrl,
        state.paymentResult,
        state.paymentResultPending,
        appLocked,
    ) {
        val amount = requestedTopUpAmount ?: return@LaunchedEffect
        if (appLocked) return@LaunchedEffect
        if (state.token == null || state.pendingToken != null) return@LaunchedEffect
        if (state.notificationOpenPending) return@LaunchedEffect
        if (requestedProfileId != null && requestedProfileId != state.activeProfileId) {
            return@LaunchedEffect
        }
        if (state.loading || state.profileBusy) return@LaunchedEffect
        if (shouldDeferNotificationNavigation(
                state.paymentBusy,
                state.paymentGatewayUrl != null,
                state.paymentResult != null || state.paymentResultPending,
            )
        ) {
            return@LaunchedEffect
        }
        tab = HomeTab.Balance
        vm.openPaymentForm(amount)
        subScreen = HomeSubScreen.PAY
        onTopUpRequestHandled()
    }

    LaunchedEffect(state.savedProfiles.size) {
        // «▼» существует только при двух и более профилях: не оставляем
        // открытую панель после удаления предпоследнего.
        if (state.savedProfiles.size < 2) profilePanelOpen = false
    }

    // Процесс мог быть убит на подэкране: rememberSaveable восстановил
    // subScreen, но модель создана заново и данных в ней нет. Перезапрашиваем
    // форму строго один раз за показ подэкрана. После ошибки повтор — только
    // кнопкой «Повторить»: open* при сбое снимает busy и оставляет форму
    // пустой, поэтому эффект с теми же ключами запускал бы запрос снова и
    // снова, и каждый новый open* стирал сообщение об ошибке.
    var loadAttemptedFor by remember { mutableStateOf<HomeSubScreen?>(null) }
    // Каталог открыт с экрана смены тарифа («подбором тарифов»): «Назад»
    // из подборок вернёт туда же, а не на вкладку «Услуги».
    var marketFromTariff by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(
        subScreen,
        state.loading,
        state.profileBusy,
        state.paymentBusy,
        state.passwordChangeBusy,
        state.voluntaryBusy,
        state.tariffListBusy,
        state.tariffChangeBusy,
        state.marketAlbumsBusy,
        state.marketProductsBusy,
        state.spendingBusy,
        state.availableInternetBusy,
    ) {
        val target = subScreen ?: run {
            // Экран закрыт: при следующем открытии любого подэкрана данные
            // загружаются заново (состояние уже очищено close*-методами —
            // иначе второй вход показал бы пустой экран).
            loadAttemptedFor = null
            return@LaunchedEffect
        }
        if (loadAttemptedFor == target) return@LaunchedEffect
        // После смерти процесса id подборки не сохранился: пустой список или
        // карточку восстановить нельзя. Возвращаемся к подборкам, а не
        // показываем пустой экран. Ошибка (message != null) остаётся на экране
        // с кнопкой «Повторить».
        val lostMarketData =
            (target == HomeSubScreen.MARKET_PRODUCTS &&
                state.marketProducts.isEmpty() &&
                !state.marketProductsBusy &&
                state.marketProductsMessage == null) ||
                (target == HomeSubScreen.MARKET_PRODUCT &&
                    state.marketProduct == null &&
                    !state.marketProductsBusy)
        if (lostMarketData) {
            subScreen = HomeSubScreen.MARKET_ALBUMS
            loadAttemptedFor = HomeSubScreen.MARKET_ALBUMS
            if (state.marketAlbums.isEmpty()) vm.openMarketAlbums()
            return@LaunchedEffect
        }
        val busy = when (target) {
            HomeSubScreen.PAY, HomeSubScreen.PROMISED -> state.paymentBusy
            HomeSubScreen.SPENDING -> state.spendingBusy
            HomeSubScreen.AVAILABLE_INTERNET -> state.availableInternetBusy
            HomeSubScreen.PASSWORD -> state.passwordChangeBusy
            HomeSubScreen.VOLUNTARY -> state.voluntaryBusy
            HomeSubScreen.TARIFF -> false
            HomeSubScreen.TARIFF_LIST -> state.tariffListBusy
            HomeSubScreen.TARIFF_CONFIRM -> state.tariffChangeBusy
            HomeSubScreen.HISTORY -> state.loading
            HomeSubScreen.MARKET_ALBUMS -> state.marketAlbumsBusy
            // У остальных подэкранов загружаемой формы нет.
            else -> return@LaunchedEffect
        }
        val loaded = when (target) {
            HomeSubScreen.PAY -> state.paymentForm != null
            HomeSubScreen.PROMISED -> state.promisedInfo != null
            HomeSubScreen.SPENDING -> state.spendingForm != null || state.spendingMessage != null
            HomeSubScreen.AVAILABLE_INTERNET ->
                state.availableInternetPage != null || state.availableInternetMessage != null
            HomeSubScreen.PASSWORD -> state.passwordChangeForm != null
            HomeSubScreen.TARIFF -> state.tariffAvailable != null
            HomeSubScreen.TARIFF_LIST -> state.tariffOptions.isNotEmpty()
            HomeSubScreen.TARIFF_CONFIRM -> state.tariffChangeInfo != null
            HomeSubScreen.HISTORY -> state.paymentsLoaded
            // После ошибки каталог не считается загруженным: экран покажет
            // «Повторить», а эффект больше не перезапустится сам.
            HomeSubScreen.MARKET_ALBUMS ->
                state.marketAlbums.isNotEmpty() || state.marketAlbumsMessage != null
            else -> state.voluntaryForm != null
        }
        if (loaded) return@LaunchedEffect
        // Запрос уже в полёте: его запустило действие пользователя (кнопка
        // «Оплатить» и т.п.). Эффект лишь запоминает попытку, чтобы не
        // повторять её после ошибки.
        if (busy) {
            loadAttemptedFor = target
            return@LaunchedEffect
        }
        // Другая операция сессии ещё не завершилась: open* отклонил бы запрос.
        // Когда она завершится, ключи эффекта изменятся и попытка состоится.
        if (state.loading || state.profileBusy) return@LaunchedEffect
        loadAttemptedFor = target
        when (target) {
            HomeSubScreen.PAY -> vm.openPaymentForm(state.paymentSuggestedSum)
            HomeSubScreen.PROMISED -> vm.openPromisedPayment()
            HomeSubScreen.SPENDING -> vm.openSpending()
            HomeSubScreen.AVAILABLE_INTERNET -> vm.openAvailableInternet()
            HomeSubScreen.PASSWORD -> vm.openPasswordChange()
            HomeSubScreen.VOLUNTARY -> vm.openVoluntaryBlock()
            HomeSubScreen.TARIFF -> vm.checkTariffAvailability()
            HomeSubScreen.TARIFF_LIST -> vm.openTariffList()
            HomeSubScreen.MARKET_ALBUMS -> vm.openMarketAlbums()
            HomeSubScreen.HISTORY -> vm.loadAll()
            HomeSubScreen.TARIFF_CONFIRM -> {
                val vgid = tariffConfirmVgid
                val tarid = tariffConfirmTarid
                if (!vgid.isNullOrBlank() && !tarid.isNullOrBlank()) {
                    vm.restoreTariffConfirm(vgid, tarid)
                } else {
                    vm.openTariffList()
                    subScreen = HomeSubScreen.TARIFF_LIST
                }
            }
            else -> Unit
        }
    }

    val closeSubScreen: () -> Unit = {
        // Пока запрос в полёте, «Назад» только скрыл бы экран: busy остался бы
        // висеть, а поздний ответ изменил бы уже другой экран.
        val busy = state.paymentBusy || state.passwordChangeBusy ||
            state.voluntaryBusy || state.tariffListBusy || state.tariffChangeBusy ||
            state.marketAlbumsBusy || state.marketProductsBusy || state.spendingBusy ||
            state.availableInternetBusy
        if (closeSubScreenAllowed(busy, state.loading)) {
            when {
                subScreen == HomeSubScreen.MARKET_PRODUCT -> {
                    // С карточки товара «Назад» ведёт к списку товаров подборки.
                    subScreen = HomeSubScreen.MARKET_PRODUCTS
                }
                subScreen == HomeSubScreen.MARKET_PRODUCTS -> {
                    // Со списка товаров — к картинкам-подборкам.
                    subScreen = HomeSubScreen.MARKET_ALBUMS
                }
                subScreen == HomeSubScreen.MARKET_ALBUMS -> {
                    // Выход из каталога: туда, откуда открыли («Услуги» или
                    // смена тарифного плана). Состояние каталога сбрасываем,
                    // следующий вход загрузит свежие данные из VK.
                    vm.closeMarketScreens()
                    loadAttemptedFor = null
                    subScreen = if (marketFromTariff) HomeSubScreen.TARIFF else null
                    marketFromTariff = false
                }
                else -> {
                    if (subScreen == HomeSubScreen.ADD_PROFILE) vm.clearProfileMessage()
                    if (subScreen == HomeSubScreen.TARIFF_LIST || subScreen == HomeSubScreen.TARIFF_CONFIRM) {
                        vm.closeTariffScreens()
                    }
                    subScreen = null
                    vm.closePayment()
                    vm.closeSpending()
                    vm.closeVoluntaryBlock()
                    vm.closeAvailableInternet()
                }
            }
        }
    }

    BackHandler(
        enabled = profilePanelOpen || subScreen != null ||
            (tab == HomeTab.Support && canGoBack.value),
    ) {
        if (profilePanelOpen) {
            profilePanelOpen = false
        } else if (subScreen != null) {
            // Во время отправки платежа/смены пароля «Назад» игнорируется.
            closeSubScreen()
        } else {
            webViewRef.value?.goBack()
        }
    }

    LaunchedEffect(Unit) {
        vm.loadAll()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (subScreen == null) {
                NavigationBar(
                    modifier = if (needsNavigationBarsPadding(
                            cabinetSubScreen = false,
                            paymentGateway = false,
                            paymentResult = false,
                            mainTabs = true,
                        )
                    ) {
                        Modifier.navigationBarsPadding()
                    } else {
                        Modifier
                    },
                ) {
                    NavigationBarItem(
                        selected = tab == HomeTab.Balance,
                        onClick = {
                            tab = HomeTab.Balance
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_balance)) },
                    )
                    NavigationBarItem(
                        selected = tab == HomeTab.Payments,
                        onClick = {
                            tab = HomeTab.Payments
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.List, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_payments)) },
                    )
                    NavigationBarItem(
                        selected = tab == HomeTab.Services,
                        onClick = {
                            tab = HomeTab.Services
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_services)) },
                    )
                    NavigationBarItem(
                        selected = tab == HomeTab.Notifications,
                        onClick = {
                            tab = HomeTab.Notifications
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_notifications)) },
                    )
                    NavigationBarItem(
                        selected = tab == HomeTab.Security,
                        onClick = {
                            tab = HomeTab.Security
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_security)) },
                    )
                    NavigationBarItem(
                        selected = tab == HomeTab.Support,
                        onClick = {
                            tab = HomeTab.Support
                            profilePanelOpen = false
                        },
                        icon = { Icon(Icons.Default.Email, contentDescription = null) },
                        label = { TabLabel(stringResource(R.string.tab_support)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .padding(padding)
                .fillMaxSize(),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
            ) {
                // Название вкладки для синей шапки: то же, что раньше было в контенте.
                val title = when (tab) {
                    HomeTab.Balance -> stringResource(R.string.balance_title)
                    HomeTab.Payments -> stringResource(R.string.payments_title)
                    HomeTab.Services -> stringResource(R.string.services_title)
                    HomeTab.Notifications -> stringResource(R.string.notifications_title)
                    HomeTab.Support -> stringResource(R.string.support_title)
                    HomeTab.Security -> stringResource(R.string.security_title)
                }
                HomeHeader(
                    showProfileActions = subScreen == null && tab == HomeTab.Balance,
                    profileCount = state.savedProfiles.size,
                    canAddProfile = state.savedProfiles.size < ProfileRules.MAX_PROFILES,
                    panelOpen = profilePanelOpen,
                    busy = state.profileBusy || state.loading || state.paymentBusy ||
                        state.passwordChangeBusy || state.voluntaryBusy ||
                        state.tariffChangeBusy || state.tariffListBusy,
                    subScreenTitle = subScreen?.let { homeSubScreenTitle(it, state) },
                    // Баланс и подэкраны шапку не меняют; на остальных вкладках — название слева.
                    tabTitle = if (subScreen == null && tab != HomeTab.Balance) title else null,
                    onBack = closeSubScreen,
                    onAddProfile = {
                        profilePanelOpen = false
                        vm.clearProfileMessage()
                        subScreen = HomeSubScreen.ADD_PROFILE
                    },
                    onTogglePanel = { profilePanelOpen = !profilePanelOpen },
                    onLogout = { confirmLogout = true },
                )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 16.dp)
                    .then(
                        if (needsNavigationBarsPadding(
                                cabinetSubScreen = subScreen != null,
                                paymentGateway = false,
                                paymentResult = false,
                            )
                        ) {
                            Modifier.navigationBarsPadding()
                        } else {
                            Modifier
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (subScreen == null) {
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f),
                    transitionSpec = {
                        if (targetState.ordinal >= initialState.ordinal) {
                            (slideInHorizontally { it } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally { -it } + fadeOut(tween(160)))
                        } else {
                            (slideInHorizontally { -it } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally { it } + fadeOut(tween(160)))
                        }
                    },
                    label = "homeTabs",
                ) { animatedTab ->
                Column(modifier = Modifier.fillMaxSize()) {
                val successMessage = state.successMessage
                if (successMessage != null) {
                    Text(
                        text = successMessage,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val profileMessage = state.profileMessage
                if (profileMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = profileMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                val errorMessage = state.message
                if (errorMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = errorMessage,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(12.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = { vm.clearMessage() }) {
                                Text("Скрыть")
                            }
                        }
                    }
                }
                // Адрес подключения приходит из account/vgroups вместе с данными услуги.
                val connectionAddress = state.accounts
                    .mapNotNull { account -> account.address?.takeIf { it.isNotBlank() } }
                    .firstOrNull()
                if (tab == HomeTab.Balance && state.savedProfiles.size < 2) {
                    val activeProfile = state.savedProfiles
                        .firstOrNull { it.id == state.activeProfileId }
                    val contract = activeProfile?.contract?.takeIf { it.isNotBlank() }
                        ?: state.sessionLogin?.takeIf { it.isNotBlank() }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val fio = state.profile?.fio?.takeIf { it.isNotBlank() }
                            ?: activeProfile?.fio?.takeIf { it.isNotBlank() }
                        if (fio != null) {
                            Text(
                                text = fio,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (contract != null) {
                            Text(
                                text = "Договор: $contract",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val phone = state.profile?.phone?.takeIf { it.isNotBlank() }
                            ?: activeProfile?.phone?.takeIf { it.isNotBlank() }
                        if (phone != null) {
                            Text(
                                text = phone,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val address = connectionAddress?.takeIf { it.isNotBlank() }
                            ?: state.profile?.address?.takeIf { it.isNotBlank() }
                            ?: activeProfile?.address?.takeIf { it.isNotBlank() }
                        if (address != null) {
                            Text(
                                text = address,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (connectionAddress == null) {
                            val addressDetail = state.profile?.addressDetail
                            if (!addressDetail.isNullOrBlank()) {
                                Text(
                                    text = addressDetail,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                val title = when (animatedTab) {
                    HomeTab.Balance -> stringResource(R.string.balance_title)
                    HomeTab.Payments -> stringResource(R.string.payments_title)
                    HomeTab.Services -> stringResource(R.string.services_title)
                    HomeTab.Notifications -> stringResource(R.string.notifications_title)
                    HomeTab.Support -> stringResource(R.string.support_title)
                    HomeTab.Security -> stringResource(R.string.security_title)
                }
                // Дубль заголовка оставляем только на Балансе: на остальных
                // вкладках название уже стоит в синей шапке.
                if (animatedTab == HomeTab.Balance) {
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                }

                when (animatedTab) {
                    HomeTab.Balance -> if (state.savedProfiles.size >= 2) {
                        BalancePagerContent(
                            profiles = state.savedProfiles,
                            activeId = state.activeProfileId,
                            liveBalance = state.balance,
                            liveAccounts = state.accounts,
                            liveProfile = state.profile,
                            liveAddress = connectionAddress,
                            busy = state.profileBusy || state.loading || state.paymentBusy ||
                        state.passwordChangeBusy || state.voluntaryBusy ||
                        state.tariffChangeBusy || state.tariffListBusy,
                            onSwitch = { profileId -> vm.switchProfile(profileId) },
                            onTopUp = { suggestedSum ->
                                vm.openPaymentForm(suggestedSum)
                                subScreen = HomeSubScreen.PAY
                            },
                            onAvailableInternet = {
                                vm.openAvailableInternet()
                                subScreen = HomeSubScreen.AVAILABLE_INTERNET
                            },
                        )
                    } else {
                        // На маленьком экране/крупном шрифте блок прогноза
                        // и кнопка «Пополнить» должны прокручиваться.
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            BalanceContent(
                                balance = state.balance,
                                accounts = state.accounts,
                                onTopUp = { suggestedSum ->
                                    vm.openPaymentForm(suggestedSum)
                                    subScreen = HomeSubScreen.PAY
                                },
                                onAvailableInternet = {
                                    vm.openAvailableInternet()
                                    subScreen = HomeSubScreen.AVAILABLE_INTERNET
                                },
                            )
                        }
                    }
                    HomeTab.Payments -> PaymentsContent(
                        onPay = {
                            vm.openPaymentForm(null)
                            subScreen = HomeSubScreen.PAY
                        },
                        onPromised = {
                            vm.openPromisedPayment()
                            subScreen = HomeSubScreen.PROMISED
                        },
                        onSpending = {
                            vm.openSpending()
                            subScreen = HomeSubScreen.SPENDING
                        },
                        onHistory = {
                            vm.loadAll()
                            subScreen = HomeSubScreen.HISTORY
                        },
                    )
                    HomeTab.Services -> ServicesContent(
                        accounts = state.accounts,
                        onChangePassword = {
                            vm.openPasswordChange()
                            subScreen = HomeSubScreen.PASSWORD
                        },
                        onTariffChange = { subScreen = HomeSubScreen.TARIFF },
                        onVoluntaryBlock = {
                            vm.openVoluntaryBlock()
                            subScreen = HomeSubScreen.VOLUNTARY
                        },
                        onMarketAlbums = {
                            marketFromTariff = false
                            subScreen = HomeSubScreen.MARKET_ALBUMS
                        },
                    )
                    HomeTab.Notifications -> NotificationsContent(
                        vkPosts = state.vkPosts,
                        loaded = state.vkLoaded,
                        message = state.vkMessage,
                        onOpenSettings = { subScreen = HomeSubScreen.NOTIFICATION_SETTINGS },
                    )
                    HomeTab.Support -> SupportContent(
                        webView = webViewRef.value,
                        profileKey = state.activeProfileId,
                        onWebViewCreated = { webViewRef.value = it },
                        onCanGoBackChanged = { canGoBack.value = it },
                    )
                    HomeTab.Security -> Box(modifier = Modifier.fillMaxSize()) {
                        SecurityContent(
                            store = securityStore,
                            settings = securitySettings,
                            onSettingsChanged = onSecurityChanged,
                            onWipeAll = onWipeAll,
                            appLocked = appLocked,
                        )
                    }
                }
                }
                }
            } else {
            AnimatedContent(
                targetState = subScreen,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val from = homeSubScreenDepth(initialState)
                    val to = homeSubScreenDepth(targetState)
                    if (to >= from) {
                        (slideInHorizontally { it } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally { -it } + fadeOut(tween(160)))
                    } else {
                        (slideInHorizontally { -it } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally { it } + fadeOut(tween(160)))
                    }
                },
                label = "homeSubScreen",
            ) { screen ->
                Column(modifier = Modifier.fillMaxSize()) {
                when (screen) {
                    HomeSubScreen.PAY -> PaymentFormContent(
                        form = state.paymentForm,
                        suggestedSum = state.paymentSuggestedSum,
                        busy = state.paymentBusy,
                        message = state.paymentMessage,
                        messageSuccess = state.paymentMessageSuccess,
                        onSubmit = { sum, email ->
                            // Шлюз открывается в нативном окне поверх экрана:
                            // пользователь не покидает приложение, а возврат
                            // шлюза на домен кабинета закрывает окно сам.
                            vm.submitPayment(sum, email)
                        },
                        onRetry = { vm.openPaymentForm(state.paymentSuggestedSum) },
                    )
                    HomeSubScreen.PROMISED -> PromisedPaymentContent(
                        info = state.promisedInfo,
                        busy = state.paymentBusy,
                        message = state.paymentMessage,
                        success = state.paymentMessageSuccess,
                        onSubmit = { sum -> vm.submitPromisedPayment(sum) },
                        onRetry = { vm.openPromisedPayment() },
                    )
                    HomeSubScreen.SPENDING -> SpendingContent(
                        form = state.spendingForm,
                        rows = state.spendingRows,
                        period = state.spendingPeriod,
                        busy = state.spendingBusy,
                        message = state.spendingMessage,
                        applied = state.spendingApplied,
                        onPeriod = { vm.setSpendingPeriod(it) },
                        onApply = { vm.applySpending() },
                        onRetry = { vm.openSpending() },
                    )
                    HomeSubScreen.AVAILABLE_INTERNET -> AvailableInternetContent(
                        page = state.availableInternetPage,
                        busy = state.availableInternetBusy,
                        message = state.availableInternetMessage,
                        onCancel = {
                            val cancel = availableInternetCancelAction()
                            vm.closeAvailableInternet()
                            tab = cancel.tab
                            subScreen = null
                        },
                        onConnect = {
                            vm.connectAvailableInternet {
                                tab = HomeTab.Balance
                                subScreen = null
                            }
                        },
                        onRetry = { vm.openAvailableInternet() },
                    )
                    HomeSubScreen.HISTORY -> PaymentHistoryContent(
                        items = state.payments,
                        promisedItems = state.promisedPayments,
                        from = state.periodFrom,
                        to = state.periodTo,
                        monthPaymentsAmount = state.monthPaymentsAmount,
                        monthSpendAmount = state.monthSpendAmount,
                        onShow = { from, to -> vm.setPeriod(from, to) },
                    )
                    HomeSubScreen.PASSWORD -> PasswordChangeContent(
                        form = state.passwordChangeForm,
                        busy = state.passwordChangeBusy,
                        message = state.passwordChangeMessage,
                        currentSessionPassword = state.sessionPassword.orEmpty(),
                        onSubmit = { current, newPassword, confirm ->
                            vm.changePasswordInSession(current, newPassword, confirm) { changedPassword ->
                                onPasswordChanged(changedPassword)
                                // Поздний ответ не должен закрывать другой экран.
                                if (subScreen == HomeSubScreen.PASSWORD) subScreen = null
                            }
                        },
                        onRetry = { vm.openPasswordChange() },
                    )
                    HomeSubScreen.TARIFF -> TariffChangeContent(
                        state = state,
                        onCheckAvailability = { vm.checkTariffAvailability() },
                        onOpenTariffList = {
                            vm.openTariffList()
                            subScreen = HomeSubScreen.TARIFF_LIST
                        },
                        onOpenTariffCatalog = {
                            marketFromTariff = true
                            subScreen = HomeSubScreen.MARKET_ALBUMS
                        },
                    )
                    HomeSubScreen.TARIFF_LIST -> TariffListContent(
                        state = state,
                        onSelect = { option ->
                            vm.selectTariff(option)
                            tariffConfirmVgid = state.tariffVgid
                            tariffConfirmTarid = option.tarid
                            subScreen = HomeSubScreen.TARIFF_CONFIRM
                        },
                        onRetry = { vm.openTariffList() },
                    )
                    HomeSubScreen.TARIFF_CONFIRM -> TariffConfirmContent(
                        state = state,
                        onSubmit = { date -> vm.submitTariffChange(date) },
                        onCancel = {
                            vm.closeTariffScreens()
                            tariffConfirmVgid = null
                            tariffConfirmTarid = null
                            subScreen = null
                        },
                    )
                    HomeSubScreen.MARKET_ALBUMS -> MarketAlbumsContent(
                        state = state,
                        onOpenAlbum = { album ->
                            vm.openMarketAlbum(album)
                            subScreen = HomeSubScreen.MARKET_PRODUCTS
                        },
                        onRetry = { vm.openMarketAlbums() },
                    )
                    HomeSubScreen.MARKET_PRODUCTS -> MarketProductsContent(
                        state = state,
                        onOpenProduct = { product ->
                            vm.openMarketProduct(product)
                            subScreen = HomeSubScreen.MARKET_PRODUCT
                        },
                        onRetry = { vm.retryMarketProducts() },
                    )
                    HomeSubScreen.MARKET_PRODUCT -> MarketProductContent(
                        product = state.marketProduct,
                    )
                    HomeSubScreen.ADD_PROFILE -> AddProfileContent(
                        busy = state.profileBusy,
                        message = state.profileMessage,
                        onSubmit = { login, password -> vm.addProfile(login, password) },
                        onDone = {
                            vm.clearProfileMessage()
                            subScreen = null
                        },
                        onEdit = vm::clearProfileMessage,
                    )
                    HomeSubScreen.NOTIFICATION_SETTINGS -> NotificationSettingsContent(
                        preferences = notificationPreferences,
                        onPreferencesChange = onNotificationPreferencesChange,
                    )
                    HomeSubScreen.VOLUNTARY -> VoluntaryBlockContent(
                        form = state.voluntaryForm,
                        preview = state.voluntaryPreview,
                        busy = state.voluntaryBusy,
                        message = state.voluntaryMessage,
                        completed = state.voluntaryCompleted,
                        onSubmit = { startDate, endDate, days ->
                            vm.submitVoluntaryBlock(startDate, endDate, days)
                        },
                        onConfirm = { vm.confirmVoluntaryBlock() },
                        onDismissPreview = { vm.dismissVoluntaryPreview() },
                        onRetry = { vm.openVoluntaryBlock() },
                    )
                    null -> Unit
                }
                }
                }
            }
            }
            }

            AnimatedVisibility(
                visible = profilePanelOpen && subScreen == null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { profilePanelOpen = false },
                )
            }
            AnimatedVisibility(
                visible = profilePanelOpen && subScreen == null,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically(
                    animationSpec = tween(240),
                    initialOffsetY = { -it },
                ) + fadeIn(animationSpec = tween(240)),
                exit = slideOutVertically(
                    animationSpec = tween(240),
                    targetOffsetY = { -it },
                ) + fadeOut(animationSpec = tween(240)),
            ) {
                ProfilePanel(
                    profiles = state.savedProfiles,
                    activeId = state.activeProfileId,
                    busy = state.profileBusy || state.loading || state.paymentBusy ||
                        state.passwordChangeBusy || state.voluntaryBusy ||
                        state.tariffChangeBusy || state.tariffListBusy,
                    onSelect = { profile ->
                        profilePanelOpen = false
                        vm.switchProfile(profile.id)
                    },
                    onRemove = { profile -> pendingRemoval = profile },
                    onClose = { profilePanelOpen = false },
                )
            }
        }
    }

    if (!overlayDialogsAllowed(appLocked)) {
        confirmLogout = false
        pendingRemoval = null
        profilePanelOpen = false
    }

    if (confirmLogout && overlayDialogsAllowed(appLocked)) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Выйти из всех профилей?") },
            text = {
                Text(LOGOUT_CONFIRM_BODY)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        profilePanelOpen = false
                        onWipeAll()
                    },
                ) {
                    Text("Выйти")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    pendingRemoval?.takeIf { overlayDialogsAllowed(appLocked) }?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Удалить абонента?") },
            text = {
                Text(
                    listOfNotNull(
                        profile.contract?.takeIf { it.isNotBlank() } ?: profile.login,
                        profile.address?.takeIf { it.isNotBlank() },
                    ).joinToString("\n"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoval = null
                        if (profile.id == state.activeProfileId) profilePanelOpen = false
                        vm.removeProfile(profile.id)
                    },
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text("Отмена")
                }
            },
        )
    }
}

/** Высота ряда шапки без статус-бара: одинаковая на вкладках и подэкранах. */
private val HomeHeaderContentHeight = 48.dp

@Composable
private fun homeSubScreenTitle(screen: HomeSubScreen, state: UiState): String = when (screen) {
    HomeSubScreen.PAY -> "Оплата"
    HomeSubScreen.PROMISED -> "Обещанный платеж"
    HomeSubScreen.SPENDING -> "Расход средств"
    HomeSubScreen.HISTORY -> stringResource(R.string.payment_history_title)
    HomeSubScreen.PASSWORD -> "Изменение пароля"
    HomeSubScreen.TARIFF -> "Смена тарифного плана"
    HomeSubScreen.TARIFF_LIST -> "Тарифы, доступные для смены"
    HomeSubScreen.TARIFF_CONFIRM -> "Смена тарифного плана"
    HomeSubScreen.NOTIFICATION_SETTINGS -> "Настройка рассылок"
    HomeSubScreen.VOLUNTARY -> "Добровольная блокировка"
    HomeSubScreen.ADD_PROFILE -> "Добавить новый договор"
    HomeSubScreen.MARKET_ALBUMS -> "Другие доступные тарифы"
    HomeSubScreen.MARKET_PRODUCTS -> state.marketAlbumTitle ?: "Тарифы"
    HomeSubScreen.MARKET_PRODUCT -> state.marketProduct?.title ?: "Тариф"
    HomeSubScreen.AVAILABLE_INTERNET -> AVAILABLE_INTERNET_ENTRY_LABEL
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Флаг выставляется синхронно в onPause — до снимка окна для Recents. */
private fun View.setSecureWindow(secure: Boolean) {
    val window = context.findActivity()?.window ?: return
    if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

/**
 * Пока видна синяя шапка кабинета: окно рисуется под статус-баром,
 * иконки светлые. При уходе возвращаем прежние цвет, insets и стиль иконок.
 */
@Composable
private fun CabinetStatusBarAppearance(active: Boolean) {
    val view = LocalView.current
    DisposableEffect(active, view) {
        if (!active || view.isInEditMode) {
            return@DisposableEffect onDispose { }
        }
        val window = view.context.findActivity()?.window
            ?: return@DisposableEffect onDispose { }
        val controller = WindowCompat.getInsetsController(window, view)
        val previousLightStatusBars = controller.isAppearanceLightStatusBars
        @Suppress("DEPRECATION")
        val previousStatusBarColor = window.statusBarColor
        val previousDecorFits = window.decorView.fitsSystemWindows
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        controller.isAppearanceLightStatusBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = previousLightStatusBars
            @Suppress("DEPRECATION")
            window.statusBarColor = previousStatusBarColor
            WindowCompat.setDecorFitsSystemWindows(window, previousDecorFits)
        }
    }
}

@Composable
private fun HomeHeader(
    showProfileActions: Boolean,
    profileCount: Int,
    canAddProfile: Boolean,
    panelOpen: Boolean,
    busy: Boolean,
    subScreenTitle: String?,
    tabTitle: String? = null,
    onBack: () -> Unit,
    onAddProfile: () -> Unit,
    onTogglePanel: () -> Unit,
    onLogout: () -> Unit,
) {
    val headerBlue = colorResource(R.color.vidikon_blue_dark)
    val onHeader = Color.White
    val headerButtonColors = ButtonDefaults.textButtonColors(
        contentColor = onHeader,
        disabledContentColor = onHeader.copy(alpha = 0.45f),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(headerBlue),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(HomeHeaderContentHeight)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (subScreenTitle != null) {
                TextButton(
                    onClick = onBack,
                    colors = headerButtonColors,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Тонкая стрелка рисуется вручную: готовый иконный
                        // глиф жирнее прежнего «←», а Canvas даёт похожую
                        // толщину штриха и точное центрирование по слову.
                        Canvas(modifier = Modifier.size(12.dp)) {
                            val w = size.width
                            val h = size.height
                            val y = h / 2f
                            val stroke = 1.3.dp.toPx()
                            val head = w * 0.34f
                            drawLine(
                                color = onHeader,
                                start = Offset(w * 0.96f, y),
                                end = Offset(w * 0.04f, y),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = onHeader,
                                start = Offset(w * 0.04f, y),
                                end = Offset(w * 0.04f + head, y - head * 0.72f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = onHeader,
                                start = Offset(w * 0.04f, y),
                                end = Offset(w * 0.04f + head, y + head * 0.72f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        }
                        Text(
                            text = "Назад",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                Text(
                    text = subScreenTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = onHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                HomeHeaderLogout(busy = busy, onLogout = onLogout, colors = headerButtonColors)
            } else if (showProfileActions) {
                // «+» открывает вход второго абонента; на других вкладках его нет.
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    TextButton(
                        onClick = onAddProfile,
                        enabled = !busy && canAddProfile,
                        colors = headerButtonColors,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.semantics {
                                contentDescription = if (canAddProfile) {
                                    "Добавить договор"
                                } else {
                                    "Достигнут лимит договоров"
                                }
                            },
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    // Переключатель списка появляется только при двух и более профилях.
                    if (profileCount >= 2) {
                        val rotation by animateFloatAsState(
                            targetValue = if (panelOpen) 180f else 0f,
                        )
                        IconButton(onClick = onTogglePanel, enabled = !busy) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = if (panelOpen) {
                                    "Скрыть список абонентов"
                                } else {
                                    "Список абонентов"
                                },
                                tint = onHeader,
                                modifier = Modifier.rotate(rotation),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    HomeHeaderLogout(busy = busy, onLogout = onLogout, colors = headerButtonColors)
                }
            } else {
                // Название вкладки слева; weight и Ellipsis не дают длинному
                // «Тарифы и услуги» вытолкнуть «Выйти» за край шапки.
                if (tabTitle != null) {
                    Text(
                        text = tabTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = onHeader,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                HomeHeaderLogout(busy = busy, onLogout = onLogout, colors = headerButtonColors)
            }
        }
    }
}

@Composable
private fun HomeHeaderLogout(
    busy: Boolean,
    onLogout: () -> Unit,
    colors: ButtonColors,
) {
    // Белый на #00A0E0 даёт ~2.96:1, на #008FC9 — ~3.64:1: для мелкого
    // текста этого мало, поэтому «Выйти» полужирный и того же кегля.
    TextButton(onClick = onLogout, enabled = !busy, colors = colors) {
        Text(
            text = "Выйти",
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ProfilePanel(
    profiles: List<Profile>,
    activeId: String?,
    busy: Boolean,
    onSelect: (Profile) -> Unit,
    onRemove: (Profile) -> Unit,
    onClose: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // Панель выезжает под шапкой, не закрывая треугольник и «Выйти».
            .padding(top = HomeHeaderContentHeight, start = 8.dp, end = 8.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { },
        shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column {
            // Ручка для закрытия свайпом вверх: вертикальные жесты не мешают
            // прокрутке самого списка.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onVerticalDrag = { _, dragAmount -> total += dragAmount },
                            onDragEnd = {
                                if (total < -40f) onClose()
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .background(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(2.dp),
                        ),
                )
            }
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(profiles, key = { it.id }) { profile ->
                    ProfilePanelRow(
                        profile = profile,
                        active = profile.id == activeId,
                        busy = busy,
                        onClick = { onSelect(profile) },
                        onRemove = { onRemove(profile) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfilePanelRow(
    profile: Profile,
    active: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profile.contract?.takeIf { it.isNotBlank() } ?: profile.login,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!profile.phone.isNullOrBlank()) {
                Text(
                    text = profile.phone,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = profile.address?.takeIf { it.isNotBlank() }
                    ?: "Адрес подключения не загружен",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = profileBalanceText(profile),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (active) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Активный",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            TextButton(
                onClick = onRemove,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = "Удалить",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun profileBalanceText(profile: Profile): String {
    val balance = profile.balance?.takeIf { it.isNotBlank() }
        ?: return "Баланс не загружен"
    val currency = profile.currency?.takeIf { it.isNotBlank() }
    return listOf(balance, currency).filterNotNull().joinToString(" ")
}

@Composable
private fun AddProfileContent(
    busy: Boolean,
    message: String?,
    onSubmit: (String, String) -> Unit,
    onDone: () -> Unit,
    onEdit: () -> Unit = {},
) {
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }

    // Успешное добавление переключает активный профиль и не оставляет
    // сообщения об ошибке — тогда экран закрывается сам. После ошибки
    // сбрасываем submitted: иначе первое же редактирование поля (оно чистит
    // сообщение) выглядело бы как успех и закрывало экран.
    LaunchedEffect(busy, message, submitted) {
        if (!submitted || busy) return@LaunchedEffect
        if (message != null) {
            submitted = false
        } else {
            onDone()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = login,
            onValueChange = {
                login = it
                onEdit()
            },
            label = { Text(stringResource(R.string.login_hint)) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                onEdit()
            },
            label = { Text(stringResource(R.string.password_hint)) },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                submitted = true
                onSubmit(login, password)
            },
            enabled = !busy && login.isNotBlank() && password.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Добавить")
        }
        if (busy) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Проверяем данные кабинета…",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (message != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Карусель абонентов на вкладке «Баланс». Листается свайпами и короткими
 * стрелками; активная страница показывает живые данные, соседние — снимки.
 * Пока идёт переключение, жесты и кнопки заблокированы.
 */
@Composable
private fun BalancePagerContent(
    profiles: List<Profile>,
    activeId: String?,
    liveBalance: BalanceResponse?,
    liveAccounts: List<ServiceAccount>,
    liveProfile: ProfileInfo?,
    liveAddress: String?,
    busy: Boolean,
    onSwitch: (String) -> Boolean,
    onTopUp: (String?) -> Unit,
    onAvailableInternet: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val initialPage = profiles.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
    val currentProfiles by rememberUpdatedState(profiles)
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        // Лямбда читает актуальный список: иначе pageCount остаётся от первой композиции.
        pageCount = { currentProfiles.size },
    )
    val currentActiveId by rememberUpdatedState(activeId)

    // Активный профиль мог смениться из списка, уведомления или из-за ошибки
    // переключения — возвращаем карусель на фактически активную страницу.
    val draggingNow by pagerState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(activeId, busy, profiles.size, draggingNow, pagerState.isScrollInProgress) {
        if (busy || draggingNow || pagerState.isScrollInProgress) return@LaunchedEffect
        val target = profiles.indexOfFirst { it.id == activeId }
        if (target >= 0 && pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    // Профиль меняем только после того, как пользователь сам долистал карусель.
    // Смена activeId извне не должна приниматься за жест: иначе программное
    // переключение запускало бы обратный вход в прежний профиль.
    val dragging by pagerState.interactionSource.collectIsDraggedAsState()
    var wasDragged by remember { mutableStateOf(false) }
    LaunchedEffect(dragging) {
        if (dragging) {
            wasDragged = true
            return@LaunchedEffect
        }
        if (!wasDragged) return@LaunchedEffect
        wasDragged = false
        // Ждём окончания инерции, чтобы взять итоговую страницу.
        snapshotFlow { pagerState.isScrollInProgress }.first { !it }
        val target = currentProfiles.getOrNull(pagerState.settledPage)
            ?: return@LaunchedEffect
        if (target.id != currentActiveId && !onSwitch(target.id)) {
            // Переключение не началось (занято/профиль исчез) — возвращаем
            // карусель на фактически активную страницу.
            val back = currentProfiles.indexOfFirst { it.id == currentActiveId }
            if (back >= 0) pagerState.animateScrollToPage(back)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    val targetIndex = pagerState.currentPage - 1
                    if (targetIndex >= 0) {
                        val target = profiles.getOrNull(targetIndex)
                        scope.launch { pagerState.animateScrollToPage(targetIndex) }
                        if (target != null && target.id != activeId &&
                            !onSwitch(target.id)
                        ) {
                            val back = profiles.indexOfFirst { it.id == activeId }
                            if (back >= 0) scope.launch { pagerState.animateScrollToPage(back) }
                        }
                    }
                },
                enabled = !busy && pagerState.currentPage > 0,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Предыдущий абонент",
                )
            }
            Text(
                text = "${pagerState.currentPage + 1} из ${profiles.size}",
                style = MaterialTheme.typography.bodySmall,
            )
            IconButton(
                onClick = {
                    val targetIndex = pagerState.currentPage + 1
                    val target = profiles.getOrNull(targetIndex)
                    if (target != null) {
                        scope.launch { pagerState.animateScrollToPage(targetIndex) }
                        if (target.id != activeId && !onSwitch(target.id)) {
                            val back = profiles.indexOfFirst { it.id == activeId }
                            if (back >= 0) scope.launch { pagerState.animateScrollToPage(back) }
                        }
                    }
                },
                enabled = !busy && pagerState.currentPage < profiles.lastIndex,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Следующий абонент",
                )
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            // По умолчанию страницы центрируются по вертикали, из-за чего карточка
            // абонента уезжает вниз и между стрелками и данными появляется пустота.
            verticalAlignment = Alignment.Top,
            userScrollEnabled = !busy,
            pageSpacing = 12.dp,
            key = { index -> profiles.getOrNull(index)?.id ?: index },
        ) { page ->
            val profile = profiles.getOrNull(page) ?: return@HorizontalPager
            if (profile.id == activeId) {
                LiveBalancePage(
                    profile = profile,
                    liveProfile = liveProfile,
                    liveAddress = liveAddress,
                    balance = liveBalance,
                    accounts = liveAccounts,
                    onTopUp = onTopUp,
                    onAvailableInternet = onAvailableInternet,
                )
            } else {
                SnapshotBalancePage(profile = profile)
            }
        }
    }
}

@Composable
private fun LiveBalancePage(
    profile: Profile,
    liveProfile: ProfileInfo?,
    liveAddress: String?,
    balance: BalanceResponse?,
    accounts: List<ServiceAccount>,
    onTopUp: (String?) -> Unit,
    onAvailableInternet: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fio = liveProfile?.fio?.takeIf { it.isNotBlank() } ?: profile.fio
        if (!fio.isNullOrBlank()) {
            Text(
                text = fio,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val contract = profile.contract?.takeIf { it.isNotBlank() } ?: profile.login
        if (contract.isNotBlank()) {
            Text(
                text = "Договор: $contract",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Для активной страницы телефон приходит из кабинета, но при
        // переключении/офлайне показываем сохранённый — как у остальных.
        val phone = liveProfile?.phone?.takeIf { it.isNotBlank() } ?: profile.phone
        if (!phone.isNullOrBlank()) {
            Text(
                text = phone,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val address = liveAddress?.takeIf { it.isNotBlank() } ?: profile.address
        if (!address.isNullOrBlank()) {
            Text(
                text = address,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BalanceContent(
            balance = balance,
            accounts = accounts,
            onTopUp = onTopUp,
            onAvailableInternet = onAvailableInternet,
        )
    }
}

@Composable
private fun SnapshotBalancePage(profile: Profile) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!profile.fio.isNullOrBlank()) {
            Text(
                text = profile.fio,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val contract = profile.contract?.takeIf { it.isNotBlank() } ?: profile.login
        if (contract.isNotBlank()) {
            Text(
                text = "Договор: $contract",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!profile.phone.isNullOrBlank()) {
            Text(
                text = profile.phone,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!profile.address.isNullOrBlank()) {
            Text(
                text = profile.address,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = profile.balance?.takeIf { it.isNotBlank() } ?: "—",
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(
                    text = profile.currency.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Text(
            text = if (profile.updatedAt > 0L) {
                val formatted = remember(profile.updatedAt) {
                    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).apply {
                        timeZone = TimeZone.getTimeZone("Europe/Moscow")
                    }.format(java.util.Date(profile.updatedAt))
                }
                "Сохранённые данные от $formatted. Баланс обновится после переключения."
            } else {
                "Сохранённые данные. Баланс обновится после переключения."
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun BalanceContent(
    balance: ru.vidikon.lk.data.BalanceResponse?,
    accounts: List<ru.vidikon.lk.data.ServiceAccount>,
    onTopUp: (String?) -> Unit,
    onAvailableInternet: () -> Unit = {},
) {
    val balanceValue = parseMoney(balance?.balance)
    val rent = accounts.mapNotNull { parseMoney(it.rent) }.filter { it > 0 }.sum()
    val showForecast = balanceValue != null && rent > 0
    val current = balanceValue ?: 0.0
    val balanceBlocked = accountsBalanceBlocked(accounts)
    val adminBlocked = accountsAdministrativeBlocked(accounts)
    val resumeAmount = if (balanceBlocked) {
        balanceBlockResumeAmount(balance?.balance, accounts)
    } else {
        null
    }
    val suggestedSum = if (balanceBlocked && resumeAmount != null) {
        amountInput(resumeAmount)
    } else if (showForecast && current + 0.005 < rent) {
        amountInput(rent - current)
    } else {
        null
    }
    val context = LocalContext.current
    val adminBalanceRed = Color(ADMIN_BLOCK_BALANCE_RED)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = if (balanceBlocked) {
                CardDefaults.cardColors(
                    containerColor = Color(0xFFD32F2F),
                    contentColor = Color.White,
                )
            } else {
                CardDefaults.cardColors()
            },
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = balance?.balance ?: "—",
                    style = MaterialTheme.typography.displaySmall,
                    color = when {
                        balanceBlocked -> Color.White
                        adminBlocked -> adminBalanceRed
                        else -> Color.Unspecified
                    },
                )
                Text(
                    text = balance?.currency ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        balanceBlocked -> Color.White
                        adminBlocked -> adminBalanceRed
                        else -> Color.Unspecified
                    },
                )
            }
        }
        if (balanceBlocked && resumeAmount != null) {
            Text(
                text = balanceBlockHomeText(resumeAmount),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // Та же компактная кнопка, что «Чат в Telegram» в поддержке;
        // открывает ту же форму оплаты, что кнопка «Оплатить».
        Button(
            onClick = { onTopUp(suggestedSum) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(text = "Пополнить", style = MaterialTheme.typography.bodySmall)
        }
        if (availableInternetButtonVisible(accounts)) {
            Button(
                onClick = onAvailableInternet,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(AVAILABLE_INTERNET_ENTRY_LABEL)
            }
        }
        if (adminBlocked) {
            Text(
                text = ADMIN_BLOCK_HOME_LINE,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = ADMIN_BLOCK_CALL_LINE,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    softWrap = false,
                )
                Button(
                    onClick = { openDialer(context, ADMIN_BLOCK_PHONE) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    // Ширина как у прежней подписи с полным номером; на кнопке только 709709.
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = ADMIN_BLOCK_PHONE,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .alpha(0f)
                                .clearAndSetSemantics { },
                        )
                        Text(
                            text = ADMIN_BLOCK_PHONE_LABEL,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (homeChargeForecastVisible(balanceBlocked, showForecast, adminBlocked)) {
            val days = daysUntilNextCharge()
            val enough = current + 0.005 >= rent
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Следующее списание через ${days} ${pluralDays(days)} на сумму ${formatRubles(rent)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = if (enough) {
                        "Денег достаточно"
                    } else {
                        "Пополните счет на ${formatRubles(rent - current)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

internal fun daysUntilNextCharge(calendar: Calendar = cabinetCalendar()): Int {
    val today = calendar
    val start = (calendar.clone() as Calendar).apply {
        timeInMillis = today.timeInMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val next = (calendar.clone() as Calendar).apply {
        clear()
        set(today.get(Calendar.YEAR), today.get(Calendar.MONTH) + 1, 1)
    }
    val diff = next.timeInMillis - start.timeInMillis
    return maxOf(1, Math.round(diff / 86_400_000.0).toInt())
}

internal fun cabinetTodayDdMmYyyy(calendar: Calendar = cabinetCalendar()): String = String.format(
    Locale.ROOT,
    "%02d.%02d.%04d",
    calendar.get(Calendar.DAY_OF_MONTH),
    calendar.get(Calendar.MONTH) + 1,
    calendar.get(Calendar.YEAR),
)

internal fun voluntaryStartSelectable(
    utcTimeMillis: Long,
    calendar: Calendar = cabinetCalendar(),
): Boolean {
    val today = voluntaryStartDateMillis(cabinetTodayDdMmYyyy(calendar)) ?: return true
    return utcTimeMillis in (today + DAY_MILLIS)..(today + 10 * DAY_MILLIS)
}

private fun pluralDays(days: Int): String = when {
    days % 10 == 1 && days % 100 != 11 -> "день"
    days % 10 in 2..4 && days % 100 !in 12..14 -> "дня"
    else -> "дней"
}

/** Проверка даты периода истории: ISO-вид и реальная календарная дата. */
private fun isValidIsoDate(value: String): Boolean {
    val match = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").find(value) ?: return false
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        isLenient = false
        set(
            match.groupValues[1].toInt(),
            match.groupValues[2].toInt() - 1,
            match.groupValues[3].toInt(),
        )
    }
    return runCatching { calendar.time }.isSuccess
}

/** Значение для поля «Сумма платежа»: без валюты, с точкой как разделителем. */
internal fun amountInput(value: Double): String = balanceBlockTopUpInput(value)

@Composable
fun PaymentsContent(
    onPay: () -> Unit,
    onPromised: () -> Unit,
    onSpending: () -> Unit,
    onHistory: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onPay, modifier = Modifier.fillMaxWidth()) {
            Text("Оплатить")
        }
        Button(onClick = onPromised, modifier = Modifier.fillMaxWidth()) {
            Text("Обещанный платеж")
        }
        Button(onClick = onSpending, modifier = Modifier.fillMaxWidth()) {
            Text("Расход средств")
        }
        Button(onClick = onHistory, modifier = Modifier.fillMaxWidth()) {
            Text("История платежей")
        }
    }
}

@Composable
fun AvailableInternetContent(
    page: AvailableInternetPage?,
    busy: Boolean,
    message: String?,
    onCancel: () -> Unit,
    onConnect: () -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (page == null && message != null && !busy) {
            Text(text = message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
            Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(AVAILABLE_INTERNET_CANCEL_LABEL)
            }
            return@Column
        }
        if (page == null) {
            CircularProgressIndicator()
            Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(AVAILABLE_INTERNET_CANCEL_LABEL)
            }
            return@Column
        }
        page.paragraphs.forEach { paragraph ->
            Text(text = paragraph, style = MaterialTheme.typography.bodyMedium)
        }
        page.gosuslugiUrl?.let { url ->
            Text(
                text = "Госуслуги",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
            )
        }
        message?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
        if (busy) {
            CircularProgressIndicator()
        }
        // Одна «Отмена», как на сайте: закрывает экран и не шлёт запрос кабинета.
        Button(
            onClick = onCancel,
            enabled = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(page.cancelLabel)
        }
        Button(
            onClick = onConnect,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(page.connectLabel)
        }
    }
}

@Composable
fun PaymentHistoryContent(
    items: List<Payment>,
    promisedItems: List<Payment>,
    from: String,
    to: String,
    monthPaymentsAmount: String?,
    monthSpendAmount: String?,
    onShow: (String, String) -> Unit,
) {
    // Период — часть состояния экрана: переживает поворот и синхронизируется
    // с моделью, когда она меняет период (например, после входа).
    var periodFrom by rememberSaveable(from) { mutableStateOf(from) }
    var periodTo by rememberSaveable(to) { mutableStateOf(to) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "Период истории", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(
                        label = "От",
                        value = periodFrom,
                        modifier = Modifier.weight(1f),
                        onSelect = { periodFrom = it },
                    )
                    DateField(
                        label = "До",
                        value = periodTo,
                        modifier = Modifier.weight(1f),
                        onSelect = { periodTo = it },
                    )
                }
                Button(
                    onClick = { onShow(periodFrom, periodTo) },
                    enabled = isValidIsoDate(periodFrom) &&
                        isValidIsoDate(periodTo) &&
                        periodFrom <= periodTo,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Показать")
                }
            }
        }
        Text(
            text = invoiceMonthLine(INVOICE_PAYMENTS_LABEL, monthPaymentsAmount),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = invoiceMonthLine(INVOICE_SPEND_LABEL, monthSpendAmount),
            style = MaterialTheme.typography.bodyMedium,
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(text = "История платежей", style = MaterialTheme.typography.titleSmall)
            }
            if (items.isEmpty()) {
                item {
                    Text(
                        text = "Платежей не найдено",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(items) { payment ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${payment.date.orEmpty()} — ${payment.amount.orEmpty()}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(text = payment.status ?: "", style = MaterialTheme.typography.bodySmall)
                            payment.method?.let { Text(text = it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
            item {
                Text(text = "История обещанных платежей", style = MaterialTheme.typography.titleSmall)
            }
            if (promisedItems.isEmpty()) {
                item {
                    Text(
                        text = "Обещанных платежей не найдено",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(promisedItems) { payment ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${payment.date.orEmpty()} — ${payment.amount.orEmpty()}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            payment.validUntil?.let {
                                Text(text = "Действует до: $it", style = MaterialTheme.typography.bodySmall)
                            }
                            payment.fee?.let { Text(text = "Комиссия: $it", style = MaterialTheme.typography.bodySmall) }
                            payment.operator?.let {
                                Text(text = "Кто оформил: $it", style = MaterialTheme.typography.bodySmall)
                            }
                            payment.status?.let {
                                Text(text = "Статус: $it", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpendingContent(
    form: InvoiceChargesForm?,
    rows: List<InvoiceChargeRow>,
    period: SpendingMonth?,
    busy: Boolean,
    message: String?,
    applied: Boolean,
    onPeriod: (SpendingMonth) -> Unit,
    onApply: () -> Unit,
    onRetry: () -> Unit,
) {
    if (form == null && message != null && !busy) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = message, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
        return
    }
    val shownPeriod = period ?: form?.period
    var contractWidthPx by remember { mutableIntStateOf(0) }
    var periodLabelWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val leadingWidth = with(density) { maxOf(contractWidthPx, periodLabelWidthPx).toDp() }
    val leadingModifier = if (contractWidthPx > 0 && periodLabelWidthPx > 0) {
        Modifier.width(leadingWidth)
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = leadingModifier) {
                        Column(
                            modifier = Modifier.onGloballyPositioned { coordinates ->
                                if (coordinates.size.width > contractWidthPx) {
                                    contractWidthPx = coordinates.size.width
                                }
                            },
                        ) {
                            Text(text = "Договор:", style = MaterialTheme.typography.titleSmall)
                            Text(text = form?.contract.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    // Учётка справа от договора, не у правого края.
                    // 12.dp — внутренний отступ IconButton: левый край блока
                    // совпадает с видимой стрелкой «назад», а не с её кнопкой.
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(text = "Учётная запись:", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = form?.account.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Период:",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .onGloballyPositioned { coordinates ->
                                if (periodLabelWidthPx == 0) {
                                    periodLabelWidthPx = coordinates.size.width
                                }
                            }
                            .then(leadingModifier),
                    )
                    if (shownPeriod != null) {
                        SpendingPeriodPicker(
                            period = shownPeriod,
                            enabled = !busy,
                            onPeriod = onPeriod,
                        )
                    }
                }
                Button(
                    onClick = onApply,
                    enabled = !busy && shownPeriod != null && form != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Применить")
                }
            }
        }
        if (busy) {
            CircularProgressIndicator()
        }
        message?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
        if (applied) {
            if (rows.isEmpty()) {
                Text(text = "", style = MaterialTheme.typography.bodyMedium)
            } else {
                rows.forEach { row ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(text = "Тариф", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = row.tariff.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(text = "Абонентская плата", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = row.subscriptionFee.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            row.excess?.let { excess ->
                                Text(text = "Превышение", style = MaterialTheme.typography.bodySmall)
                                Text(text = excess, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpendingPeriodPicker(
    period: SpendingMonth,
    enabled: Boolean,
    onPeriod: (SpendingMonth) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(
            onClick = { onPeriod(spendingMonthPrev(period)) },
            enabled = enabled,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Предыдущий месяц",
            )
        }
        Text(
            text = SPENDING_MONTH_NAMES.getOrElse(period.month - 1) { period.month.toString() },
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = period.year.toString(),
            style = MaterialTheme.typography.bodyLarge,
        )
        IconButton(
            onClick = { onPeriod(spendingMonthNext(period)) },
            enabled = enabled,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Следующий месяц",
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    minMillis: Long? = null,
    initialMillis: Long? = null,
    onSelect: (String) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { text ->
            if (text.length <= 10 && text.all { it.isDigit() || it == '-' }) {
                // Незаконченный ввод пропускаем, готовую дату раньше минимума — нет.
                val parsed = ymdToUtcMillis(text)
                if (parsed == null || minMillis == null || parsed >= minMillis) onSelect(text)
            }
        },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        trailingIcon = {
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Default.DateRange, contentDescription = "Выбрать дату")
            }
        },
    )
    if (showPicker) {
        val state = rememberDatePickerState(
            // initialMillis: дата, на которой календарь открывается
            // (для смены тарифа — ранее выбранный день или 1-е число следующего
            // месяца, если выбранного ещё нет).
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    minMillis?.let { utcTimeMillis >= it } ?: true
            },
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                        calendar.timeInMillis = millis
                        onSelect(
                            String.format(
                                Locale.ROOT,
                                "%04d-%02d-%02d",
                                calendar.get(Calendar.YEAR),
                                calendar.get(Calendar.MONTH) + 1,
                                calendar.get(Calendar.DAY_OF_MONTH),
                            ),
                        )
                    }
                    showPicker = false
                }) {
                    Text("ОК")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Отмена")
                }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
fun PaymentFormContent(
    form: PaymentFormInfo?,
    suggestedSum: String? = null,
    busy: Boolean,
    message: String?,
    messageSuccess: Boolean = false,
    onSubmit: (String, String) -> Unit,
    onRetry: () -> Unit = {},
) {
    if (form == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (message != null) {
                Text(
                    text = message,
                    color = if (messageSuccess) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    textAlign = TextAlign.Center,
                )
                // После ошибки загрузка автоматически не повторяется:
                // повтор — только по явному действию пользователя.
                if (!messageSuccess && !busy) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onRetry) {
                        Text("Повторить")
                    }
                }
            } else {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Загружаем форму оплаты…",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        return
    }
    var sum by remember(form.agrmid, suggestedSum) {
        mutableStateOf(suggestedSum ?: form.sum.orEmpty())
    }
    var email by remember(form.agrmid) { mutableStateOf("") }
    val minAmount = form.minAmount ?: java.math.BigDecimal("10")
    val parsedSum = parseUserMoney(sum)
    // Email для чека обязателен: без него кабинет не сможет отправить чек,
    // поэтому пустое поле блокирует оплату. Введённый адрес проверяем сразу.
    val emailTrimmed = email.trim()
    val emailValid = Patterns.EMAIL_ADDRESS.matcher(emailTrimmed).matches()
    val canPay = !form.agrmid.isNullOrBlank() &&
        parsedSum != null && parsedSum > 0.0 &&
        java.math.BigDecimal.valueOf(parsedSum) >= minAmount &&
        emailValid

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ReadOnlyField("Номер договора", form.agreement.orEmpty())
        Text(
            text = "Минимальная сумма: ${amountInput(minAmount.toDouble())} руб.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = sum,
            onValueChange = { sum = it },
            label = { Text("Сумма платежа") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email для чека (обязательно)") },
            singleLine = true,
            isError = email.isNotBlank() && !emailValid,
            supportingText = if (email.isNotBlank() && !emailValid) {
                { Text("Введите корректный адрес электронной почты") }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        message?.let {
            Text(
                text = it,
                color = if (messageSuccess) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        Button(
            onClick = { onSubmit(sum, emailTrimmed) },
            enabled = canPay && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (busy) "Отправка…" else "Оплатить")
        }
    }
}

@Composable
fun PromisedPaymentContent(
    info: PromisedPaymentInfo?,
    busy: Boolean,
    message: String?,
    success: Boolean = false,
    onSubmit: (String) -> Unit,
    onRetry: () -> Unit = {},
) {
    if (info == null) {
        if (message != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = message,
                    color = if (success) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    textAlign = TextAlign.Center,
                )
                // Автоповтор после ошибки не выполняется — только по кнопке.
                if (!success && !busy) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onRetry) {
                        Text("Повторить")
                    }
                }
            }
        } else {
            CircularProgressIndicator()
        }
        return
    }
    var sum by remember(info.agrmid) { mutableStateOf(info.recommendedAmount.orEmpty()) }
    val min = parseMoney(info.minAmount)
    val max = parseMoney(info.maxAmount)
    val parsedSum = parseUserMoney(sum)
    val canPay = parsedSum != null && parsedSum > 0.0 &&
        (min == null || parsedSum >= min) &&
        (max == null || parsedSum <= max)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ReadOnlyField("Номер договора", info.agreement.orEmpty())
        ReadOnlyField("Срок действия платежа", info.validUntil.orEmpty())
        ReadOnlyField("Минимальная сумма платежа", info.minAmount.orEmpty())
        ReadOnlyField("Максимальная сумма платежа", info.maxAmount.orEmpty())
        info.fee?.takeIf { it.signum() > 0 }?.let { fee ->
            Text(
                text = "За подключение обещанного платежа будет списана плата: " +
                    fee.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " руб.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedTextField(
            value = sum,
            onValueChange = { sum = it },
            label = { Text("Сумма") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        message?.let {
            Text(
                text = it,
                color = if (success) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        Button(
            onClick = { onSubmit(sum) },
            enabled = canPay && !busy && !success,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (busy) "Отправка…" else "Оплатить")
        }
    }
}

@Composable
private fun ReadOnlyField(label: String, value: String) {
    OutlinedTextField(
        value = value,
        onValueChange = {},
        label = { Text(label) },
        readOnly = true,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoluntaryBlockContent(
    form: VoluntaryBlockForm?,
    preview: VoluntaryBlockPreview?,
    busy: Boolean,
    message: String?,
    completed: Boolean,
    onSubmit: (String, String, Int) -> Unit,
    onConfirm: () -> Unit,
    onDismissPreview: () -> Unit,
    onRetry: () -> Unit = {},
) {
    var startDate by remember { mutableStateOf("") }
    var duration by remember { mutableIntStateOf(7) }
    var showPeriodDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(form?.startDate) {
        startDate = form?.startDate.orEmpty()
        duration = 7
    }
    // Кабинет разрешает начать блокировку с завтрашнего дня и не позже чем
    // через 10 дней (minDate/maxDate его datepicker). Держим те же границы,
    // чтобы не отправить заведомо неприемлемую дату.
    val selectableStartDates = remember {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                voluntaryStartSelectable(utcTimeMillis)
        }
    }
    val initialStartMillis = remember(form?.startDate) {
        voluntaryStartDateMillis(form?.startDate.orEmpty())
    }
    // Состояние выбора следует за выбранной датой. Иначе повторное открытие
    // picker подсвечивало дату из кабинета, и «ОК» без изменений молча
    // возвращало её вместо выбора пользователя. Заодно после первой загрузки
    // формы picker открывается на реальной дате начала, а не на «сегодня».
    val selectedStartMillis = voluntaryStartDateMillis(startDate) ?: initialStartMillis
    val datePickerState = key(selectedStartMillis) {
        rememberDatePickerState(
            initialSelectedDateMillis = selectedStartMillis,
            selectableDates = selectableStartDates,
        )
    }
    val endDate = voluntaryEndDate(startDate, duration)
    // Отправляем только дату, которую примет кабинет: с завтрашнего дня
    // и не позже чем через 10 дней (те же границы, что у datepicker сайта).
    val startDateAllowed = voluntaryStartDateMillis(startDate)
        ?.let { selectableStartDates.isSelectableDate(it) } == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (busy && form == null) {
            CircularProgressIndicator()
        }
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        // Форма не загрузилась: повторная попытка — только по кнопке.
        if (form == null && !busy && !message.isNullOrBlank() && !completed) {
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("Повторить")
            }
        }
        form?.let { data ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text = "Договор: ${data.agreement ?: data.agrmid.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                    Text(text = "Учётная запись: ${data.account ?: data.vgid.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                    if (!data.available.isNullOrBlank()) {
                        Text(text = "Доступно блокировок: ${data.available}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.period.isNullOrBlank()) {
                        Text(text = "Период установки одной блокировки: ${data.period}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!data.note.isNullOrBlank()) {
                        Text(text = data.note, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            OutlinedTextField(
                value = startDate,
                onValueChange = {},
                readOnly = true,
                label = { Text("Начало действия блокировки") },
                trailingIcon = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Default.DateRange, contentDescription = "Выбрать дату")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "Период блокировки (дней):", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(4.dp),
                        )
                        .clickable { showPeriodDialog = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(text = duration.toString(), style = MaterialTheme.typography.bodyLarge)
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = "Выбрать период",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(text = "Конец действия блокировки: $endDate", style = MaterialTheme.typography.bodyMedium)
            Text(text = "Будет израсходовано: 1 блокировка", style = MaterialTheme.typography.bodySmall)

            Button(
                onClick = { onSubmit(startDate, endDate, duration) },
                enabled = voluntarySubmitEnabled(
                    busy = busy,
                    startDateAllowed = startDateAllowed,
                    completed = completed,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Назначить блокировку")
            }

            Text(
                text = "Запланированные блокировки",
                style = MaterialTheme.typography.titleMedium,
            )
            if (data.scheduled.isEmpty()) {
                Text(text = "Нет результатов.", style = MaterialTheme.typography.bodySmall)
            } else {
                data.scheduled.forEach { block ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(text = "Учётная запись: ${block.account.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                            Text(text = "Действует с: ${block.from.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                            Text(text = "Действует по: ${block.to.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                            Text(text = "Состояние: ${block.state.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { startDate = voluntaryStartDate(it) }
                    showDatePicker = false
                }) { Text("ОК") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Отмена") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showPeriodDialog) {
        Dialog(onDismissRequest = { showPeriodDialog = false }) {
            Card(shape = RoundedCornerShape(8.dp)) {
                LazyColumn(modifier = Modifier.width(72.dp).heightIn(max = 600.dp)) {
                    items((7..31).toList()) { days ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    duration = days
                                    showPeriodDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(text = "$days", style = MaterialTheme.typography.bodyLarge)
                            if (days == duration) {
                                Icon(Icons.Default.Check, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }

    if (preview != null) {
        AlertDialog(
            onDismissRequest = onDismissPreview,
            title = { Text("Подтвердить активацию блокировки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "Договор: ${preview.agreement.orEmpty()}")
                    Text(text = "Учётная запись: ${preview.account.orEmpty()}")
                    Text(text = "Действует с: ${preview.from.orEmpty()}")
                    Text(text = "Действует по: ${preview.to.orEmpty()}")
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirm, enabled = !busy) { Text("Подтвердить") }
            },
            dismissButton = {
                TextButton(onClick = onDismissPreview) { Text("Отмена") }
            },
        )
    }
}

@Composable
fun ServicesContent(
    accounts: List<ru.vidikon.lk.data.ServiceAccount>,
    onChangePassword: () -> Unit,
    onTariffChange: () -> Unit,
    onVoluntaryBlock: () -> Unit,
    onMarketAlbums: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onChangePassword, modifier = Modifier.fillMaxWidth()) {
            Text("Изменение пароля")
        }
        Button(onClick = onTariffChange, modifier = Modifier.fillMaxWidth()) {
            Text("Смена тарифного плана")
        }
        Button(onClick = onVoluntaryBlock, modifier = Modifier.fillMaxWidth()) {
            Text("Добровольная блокировка")
        }
        if (accounts.isEmpty()) {
            Text("Услуг не найдено", style = MaterialTheme.typography.bodyMedium)
            // Каталог VK не зависит от учётных записей: кнопка доступна всегда.
            Button(onClick = onMarketAlbums, modifier = Modifier.fillMaxWidth()) {
                Text("Другие доступные тарифы")
            }
            return
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(accounts) { account ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        // Пустые поля кабинета не должны оставлять пустые строки
                        // и «дыры» в карточке услуги.
                        account.login?.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, style = MaterialTheme.typography.titleMedium)
                        }
                        account.tariff?.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, style = MaterialTheme.typography.bodyMedium)
                        }
                        account.rent?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = "Абонплата: $it",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        account.status?.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            // Кнопка каталога сразу под карточкой учётки, с тем же отступом.
            item {
                Button(onClick = onMarketAlbums, modifier = Modifier.fillMaxWidth()) {
                    Text("Другие доступные тарифы")
                }
            }
        }
    }
}

@Composable
private fun NotificationToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        )
    }
}

@Composable
fun NotificationSettingsContent(
    preferences: NotificationPreferences,
    onPreferencesChange: (NotificationPreferences) -> Unit,
) {
    val context = LocalContext.current
    val batteryStore = remember { NotificationStateStore(context.applicationContext) }

    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        // При отказе не выкидываем пользователя в системные настройки:
        // переключатель просто остаётся выключенным, а кнопка ниже позволяет
        // открыть настройки осознанно.
        onPreferencesChange(preferences.copy(master = granted))
        if (granted) {
            requestBatteryExemptionOnce(context, batteryStore)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var systemEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    // Пользователь может вернуться из системных настроек — перечитываем состояние.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                systemEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val masterOn = preferences.master && systemEnabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (notificationSettingsScrollEnabled()) {
                    Modifier.verticalScroll(rememberScrollState())
                } else {
                    Modifier
                },
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(
                checked = masterOn,
                onCheckedChange = { checked ->
                    when {
                        !checked -> onPreferencesChange(preferences.copy(master = false))
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED -> {
                            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        // Разрешение уже выдано, но уведомления выключены в системе:
                        // повторный запрос разрешения ничего не покажет, нужен экран настроек.
                        !systemEnabled -> openNotificationSettings(context)
                        else -> {
                            onPreferencesChange(preferences.copy(master = true))
                            requestBatteryExemptionOnce(context, batteryStore)
                        }
                    }
                },
            )
            Text(
                text = "Получать уведомления",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Column(
            modifier = Modifier.padding(start = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            NotificationToggle(
                label = "Новости",
                checked = masterOn && preferences.news,
                enabled = masterOn,
                onCheckedChange = { onPreferencesChange(preferences.copy(news = it)) },
            )
            NotificationToggle(
                label = "Недостаточно средств на счете",
                checked = masterOn && preferences.balance,
                enabled = masterOn,
                onCheckedChange = { onPreferencesChange(preferences.copy(balance = it)) },
            )
            NotificationToggle(
                label = "Новые платежи",
                checked = masterOn && preferences.payments,
                enabled = masterOn,
                onCheckedChange = { onPreferencesChange(preferences.copy(payments = it)) },
            )
        }
        Button(
            onClick = {
                batteryExemptionIntent(context, once = false, batteryStore)
                    ?.let { startBatteryExemption(context, it) }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = masterOn,
        ) {
            Text("Проверить уведомления")
        }
        Text(
            text = "Если сообщения не приходят, нажмите здесь и подтвердите разрешение в системе",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun NotificationsContent(
    vkPosts: List<ru.vidikon.lk.data.VkPost>,
    loaded: Boolean,
    message: String? = null,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Настройка рассылок")
            }
        }
        if (vkPosts.isEmpty()) {
            item {
                Text(
                    text = when {
                        !message.isNullOrBlank() -> message
                        loaded -> "Новостей пока нет"
                        else -> "Последние посты загружаются…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!message.isNullOrBlank()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        } else {
            items(vkPosts, key = { post -> post.id?.toString() ?: "${post.date}|${post.text}" }) { post ->
                val annotated = buildAnnotatedString {
                    append(post.text)
                    post.links.forEach { link ->
                        if (link.start >= 0 && link.end <= post.text.length && link.start < link.end) {
                            addStyle(
                                SpanStyle(
                                    color = MaterialTheme.colorScheme.primary,
                                    textDecoration = TextDecoration.Underline,
                                ),
                                link.start,
                                link.end,
                            )
                            addStringAnnotation("URL", link.url, link.start, link.end)
                        }
                    }
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (post.date.isNotBlank()) {
                            Text(
                                text = post.date,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        ClickableText(
                            text = annotated,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            onClick = { offset ->
                                annotated.getStringAnnotations("URL", offset, offset)
                                    .firstOrNull()
                                    ?.let { openExternalUrl(context, it.item) }
                            },
                        )
                        post.images.take(2).forEach { url ->
                            RemoteImage(
                                url = url,
                                contentDescription = "Изображение новости",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SupportContent(
    webView: WebView?,
    profileKey: String?,
    onWebViewCreated: (WebView) -> Unit,
    onCanGoBackChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var showChat by remember { mutableStateOf(false) }

    // Создание WebView блокирует кадр композиции. Сначала рисуем нативные кнопки,
    // и только следующим кадром подключаем чат — кнопки от него не зависят.
    LaunchedEffect(Unit) {
        delay(1)
        showChat = true
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Нужна помощь?",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { openDialer(context, SupportLinks.PHONE) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Позвоните нам",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { openExternalUrl(context, SupportLinks.TELEGRAM_URL) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Чат в Telegram",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = { openExternalUrl(context, SupportLinks.MAX_URL) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Чат в Max",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Elementor + reCAPTCHA v3: форма работает только внутри WebView.
        if (showChat) {
            if (DemoMode.isEnabled) {
                DemoSupportWebView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onWebViewCreated = onWebViewCreated,
                )
            } else {
                SiteWebView(
                    url = SupportLinks.FORM_URL,
                    profileKey = profileKey,
                    existing = webView,
                    onWebViewCreated = onWebViewCreated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onCanGoBackChanged = onCanGoBackChanged,
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** Локальная страница поддержки в demo: WebView не открывает vidikon.tv. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DemoSupportWebView(
    modifier: Modifier = Modifier,
    onWebViewCreated: (WebView) -> Unit,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true
                }
                loadDataWithBaseURL(
                    null,
                    DemoMode.supportHtml(),
                    "text/html",
                    "utf-8",
                    null,
                )
                onWebViewCreated(this)
            }
        },
    )
}

// JavaScript нужен только для формы поддержки с reCAPTCHA v3.
// WebView ограничен одним доверенным https-адресом, остальные ссылки уходят наружу.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SiteWebView(
    url: String,
    profileKey: String?,
    existing: WebView?,
    onWebViewCreated: (WebView) -> Unit,
    modifier: Modifier = Modifier,
    onCanGoBackChanged: (Boolean) -> Unit,
) {
    // Защита не только на уровне навигации: даже случайная константа
    // с другим адресом не должна загрузиться в доверенный WebView.
    if (!isSupportFormUrl(url.toUri())) return
    val context = LocalContext.current

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            // Возвращаем ранее созданный WebView: форма и введённые данные
            // сохраняются при переходе на другую вкладку и обратно.
            existing ?: WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                // Форма не должна получать доступ к локальным файлам и смешанному
                // http-контенту: WebView открывает только один внешний https-адрес.
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.setGeolocationEnabled(false)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    private fun shouldOpenExternally(target: String?, mainFrame: Boolean): Boolean {
                        if (target == null || !mainFrame) return false
                        val uri = target.toUri()
                        return when (uri.scheme?.lowercase()) {
                            "http", "https" -> {
                                if (isSupportFormUrl(uri)) {
                                    false
                                } else {
                                    openExternalUrl(context, target)
                                    true
                                }
                            }
                            "tel", "mailto" -> {
                                openExternalUrl(context, target)
                                true
                            }
                            // Неизвестные схемы (intent:, file:, javascript: и т. п.)
                            // не отдаём WebView и не запускаем как внешний intent.
                            else -> true
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = shouldOpenExternally(
                        request?.url?.toString(),
                        request?.isForMainFrame == true,
                    )

                    @Suppress("deprecation")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                        shouldOpenExternally(url, mainFrame = true)

                    override fun onPageFinished(view: WebView?, pageUrl: String?) {
                        onCanGoBackChanged(view?.canGoBack() == true)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: android.webkit.WebResourceError?,
                    ) {
                        if (shouldHandleWebViewMainFrameError(request?.isForMainFrame == true)) {
                            onCanGoBackChanged(view?.canGoBack() == true)
                        }
                    }
                }
                onWebViewCreated(this)
                tag = "$url|$profileKey"
                loadUrl(url)
            }
        },
        update = { view ->
            val tagKey = "$url|$profileKey"
            if (view.tag != tagKey) {
                // Сменился профиль (или адрес): черновик, история и cookies
                // прежнего абонента не должны достаться новому. Чистим и
                // загружаем форму заново.
                view.stopLoading()
                view.clearFormData()
                view.clearHistory()
                view.clearCache(true)
                WebStorage.getInstance().deleteAllData()
                expireWebViewCookies(url)
                view.tag = tagKey
                view.loadUrl(url)
            }
            // WebView остаётся живым между вкладками, а onPageFinished при
            // возврате не вызывается: историю назад нужно пересчитать здесь.
            onCanGoBackChanged(view.canGoBack())
        },
        onRelease = {
            // Не уничтожаем: экземпляр остаётся в webViewRef и вернётся при
            // повторном открытии вкладки. Уничтожение — в HomeScreen.onDispose.
            // Сбрасывать canGoBack здесь нельзя: при возврате на вкладку
            // update() не перезагружает страницу и флаг остался бы false.
        },
    )
}

private const val CABINET_HOST = "cabinet.vidikon.tv"

/**
 * Нативное окно оплаты: шлюз открывается внутри приложения, поэтому
 * «вернуться в магазин» не выбрасывает пользователя в браузер. Ввод карты
 * остаётся на HTTPS-странице шлюза — приложение ввод не читает.
 *
 * Навигация: https загружаем в окне (страницы 3-D Secure банков тоже нужны),
 * возврат шлюза на домен кабинета закрывает окно и запускает проверку
 * зачисления, прочие схемы (http, intent, javascript) не открываем.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PaymentGatewayScreen(
    url: String,
    onClose: (progressed: Boolean) -> Unit,
) {
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableStateOf(0) }

    // Пользователь уходил со стартовой страницы шлюза (жал «Оплатить»,
    // попадал на 3-D Secure): признак того, что оплата хотя бы начиналась.
    var progressed by remember { mutableStateOf(false) }

    BackHandler {
        val view = webViewRef.value
        if (view?.canGoBack() == true) view.goBack() else onClose(progressed)
    }

    Column(modifier = Modifier.fillMaxSize().background(colorResource(R.color.start_background))) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(colorResource(R.color.vidikon_blue_dark))
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            TextButton(onClick = { onClose(progressed) }) {
                Text("Закрыть", color = Color.White)
            }
            Text(
                "Оплата",
                color = Color.White,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(64.dp))
        }
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // Как и в форме поддержки: без локальных файлов, смешанного
                    // http-контента, геолокации и посторонних окон.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.setGeolocationEnabled(false)
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        private fun handleNavigation(
                            target: String?,
                            mainFrame: Boolean,
                        ): Boolean {
                            if (target == null) return false
                            val uri = target.toUri()
                            if (paymentGatewayProgressed(url, target, mainFrame)) {
                                progressed = true
                            }
                            if (uri.host?.equals(CABINET_HOST, ignoreCase = true) == true) {
                                // Возврат шлюза на кабинет (даже в подрамнике):
                                // платёжная сессия завершена, окно больше не нужно.
                                progressed = true
                                onClose(progressed)
                                return true
                            }
                            if (!mainFrame) return false
                            return when (uri.scheme?.lowercase()) {
                                // Страницы банков 3-D Secure живут на чужих
                                // доменах: загружаем их в окне.
                                "https" -> false
                                // http, intent:, javascript: и прочее — не
                                // открываем ни в окне, ни снаружи.
                                else -> true
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean = handleNavigation(
                            request?.url?.toString(),
                            request?.isForMainFrame == true,
                        )

                        @Suppress("deprecation")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                            handleNavigation(url, mainFrame = true)

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            if (shouldHandleWebViewMainFrameError(request?.isForMainFrame == true)) {
                                progress = 0
                            }
                        }
                    }
                    webViewRef.value = this
                    // Только https: адрес шлюза уже проверен в кабинете,
                    // здесь — последняя линия защиты.
                    if (url.toUri().scheme?.equals("https", ignoreCase = true) == true) {
                        loadUrl(url)
                    }
                }
            },
        )
        // Закрытие из окна: пользователь оплатил (или передумал) — возврат
        // на вкладку «Баланс», где откроется итоговый экран.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colorResource(R.color.start_background))
                .then(
                    if (needsNavigationBarsPadding(
                            cabinetSubScreen = false,
                            paymentGateway = true,
                            paymentResult = false,
                        )
                    ) {
                        Modifier.navigationBarsPadding()
                    } else {
                        Modifier
                    },
                )
                .padding(16.dp),
        ) {
            TextButton(
                onClick = { onClose(progressed) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colorResource(R.color.vidikon_blue)),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.vidikon_blue),
                ),
            ) {
                Text("Закрыть", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                clearCache(true)
                clearFormData()
                destroy()
            }
            webViewRef.value = null
            // Данные карты/сессии шлюза не должны пережить окно оплаты:
            // cookie, localStorage и IndexedDB. Основную сессию кабинета это
            // не задевает: она живёт в OkHttp.
            expireWebViewCookies(url)
            WebStorage.getInstance().deleteAllData()
        }
    }
}

/** Стирает cookie только указанного адреса, не трогая остальные WebView. */
private fun expireWebViewCookies(pageUrl: String?) {
    val manager = CookieManager.getInstance()
    scopedWebViewCookieExpiry(pageUrl, pageUrl?.let { manager.getCookie(it) }).forEach { (url, expired) ->
        manager.setCookie(url, expired)
    }
    manager.flush()
}

/**
 * Итог оплаты: крупный статус, свежий баланс при зачислении и кнопка
 * возврата на вкладку «Баланс» (вкладка уже выбрана при закрытии окна).
 */
@Composable
private fun PaymentResultScreen(
    result: PaymentResult,
    onClose: () -> Unit,
) {
    // Системный «Назад» должен закрыть экран итога, а не всё приложение.
    BackHandler { onClose() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colorResource(R.color.start_background)),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .then(
                    if (needsNavigationBarsPadding(
                            cabinetSubScreen = false,
                            paymentGateway = false,
                            paymentResult = true,
                        )
                    ) {
                        Modifier.navigationBarsPadding()
                    } else {
                        Modifier
                    },
                )
                .padding(24.dp),
        ) {
            Spacer(Modifier.height(56.dp))
            Text(
                text = if (result.credited) "Выполнен" else "Ожидание зачисления…",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = colorResource(
                    if (result.credited) R.color.vidikon_blue else R.color.start_text_dark,
                ),
            )
            if (!result.amount.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = result.amount,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorResource(R.color.start_text_dark),
                )
            }
            Spacer(Modifier.height(10.dp))
            if (result.credited) {
                Text(
                    text = "Платёж на сумму ${result.amount.orEmpty()} зачислен на баланс",
                    fontSize = 16.sp,
                    color = colorResource(R.color.start_text_dark),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Баланс: ${result.balance.orEmpty()}",
                    fontSize = 20.sp,
                    color = colorResource(R.color.start_text_dark),
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = "Проверяем автоматически, пока открыто это окно",
                    fontSize = 16.sp,
                    color = colorResource(R.color.start_text_gray),
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colorResource(R.color.vidikon_blue)),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.vidikon_blue),
                ),
            ) {
                Text("К балансу", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Приветствие с ФИО показывается только в разблокированной сессии. */
internal fun greetingVisible(greetingActive: Boolean, lockVisible: Boolean): Boolean =
    greetingActive && !lockVisible

/** Фон под приветствием: логин или сплэш только пока круг ещё раскрывается. */
internal enum class GreetingUnderlay { LOGIN, SPLASH, HOME }

/**
 * Пока круг не закрыл экран, под приветствием нужен предыдущий фон.
 * После покрытия и после окончания приветствия показывается кабинет,
 * а не экран входа с номером договора.
 */
internal fun greetingUnderlay(
    greetingFromAutoLogin: Boolean,
    greetingCovered: Boolean,
): GreetingUnderlay = when {
    greetingCovered -> GreetingUnderlay.HOME
    greetingFromAutoLogin -> GreetingUnderlay.SPLASH
    else -> GreetingUnderlay.LOGIN
}

/** Главная открывается, как только приветствие снято или уже закрыло экран. */
internal fun homeVisibleAfterWelcome(
    greetingOnScreen: Boolean,
    greetingCovered: Boolean,
): Boolean = !greetingOnScreen || greetingCovered
