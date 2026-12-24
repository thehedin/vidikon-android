package ru.vidikon.lk

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vidikon.lk.data.SecuritySettings
import ru.vidikon.lk.data.SecurityStore

/**
 * Экран входа по PIN: показывается при холодном запуске приложения поверх
 * контента, поэтому автовход и загрузка данных выполняются «за замком».
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppLockScreen(
    store: SecurityStore,
    settings: SecuritySettings,
    onUnlocked: () -> Unit,
    onWipe: () -> Unit,
    onRetry: () -> Unit = {},
) {
    // Повреждённое хранилище нельзя открывать как «PIN не задан»: показываем
    // только сброс данных, который заодно снимет защиту. Повтор нужен, если
    // EncryptedSharedPreferences не открылось один раз и уже снова доступно.
    if (settings.corrupted) {
        SecurityStorageCorruptedScreen(onWipe = onWipe, onRetry = onRetry)
        return
    }

    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableStateOf(0L) }
    var biometricPrompt by remember { mutableStateOf<BiometricPrompt?>(null) }

    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        lockoutMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
    }
    LaunchedEffect(pinLockoutTickerActive(lockoutMs)) {
        while (pinLockoutTickerActive(lockoutMs)) {
            kotlinx.coroutines.delay(500)
            lockoutMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
            if (pinLockoutTickerActive(lockoutMs)) {
                message = "Слишком много попыток. Повторите через ${pinLockoutSecondsRemaining(lockoutMs)} с"
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (shouldCancelBiometricPrompt(screenClosing = true)) {
                cancelBiometricPrompt(biometricPrompt)
            }
        }
    }

    val biometricReady = remember {
        settings.biometricEnabled &&
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK,
            ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    // Биометрия — вход по умолчанию: если она включена и доступна,
    // запрос показываем сразу при появлении замка. Отменивший запрос
    // пользователь вернётся к клавиатуре PIN и сможет повторить по кнопке.
    var biometricPromptShown by remember { mutableStateOf(false) }
    LaunchedEffect(biometricReady) {
        if (biometricReady && !biometricPromptShown) {
            biometricPromptShown = true
            biometricPrompt = showBiometricPrompt(activity = activity, onSuccess = onUnlocked)
        }
    }

    val submit: (String) -> Unit = { candidate ->
        if (!busy && candidate.length == 4) {
            scope.launch {
                busy = true
                val ok = withContext(Dispatchers.Default) { store.verify(candidate) }
                val waitMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
                busy = false
                pin = ""
                lockoutMs = waitMs
                if (ok) {
                    onUnlocked()
                } else {
                    // После серии ошибок проверка приостановлена: честно говорим
                    // сколько ждать, иначе верный PIN выглядит «неверным».
                    message = if (pinLockoutTickerActive(waitMs)) {
                        "Слишком много попыток. Повторите через ${pinLockoutSecondsRemaining(waitMs)} с"
                    } else {
                        "Неверный PIN-код"
                    }
                }
            }
        }
    }

    LaunchedEffect(pin) {
        if (pin.length == 4) submit(pin)
    }

    // Пока замок на экране, «Назад» не должен открывать приложение за ним.
    BackHandler(enabled = true) { }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // Замок модальный: поглощаем касания в пустых местах, чтобы они
            // не доходили до экрана под оверлеем. Дочерние элементы (клавиши
            // PIN, прокрутка) получают события раньше и работают как обычно.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            // Клавиши кнопок (Enter/Space/DPAD) не глотаем: они должны
            // дойти до цифр PIN и «Забыли PIN-код». Уход фокуса наружу
            // отменяем, чтобы фокус не вернулся на контент под замком.
            .focusProperties {
                exit = { FocusRequester.Cancel }
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text = "Видикон",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Введите PIN-код для входа",
                style = MaterialTheme.typography.bodyMedium,
            )
            PinDots(filled = pin.length)
            Text(
                text = message.orEmpty().ifEmpty { " " },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                Spacer(modifier = Modifier.height(24.dp))
            }
            val keys = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
            )
            keys.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { digit ->
                        PinKey(digit = digit, enabled = !busy && lockoutMs <= 0) {
                            if (pin.length < 4) {
                                pin += digit
                                // Ошибка относилась к прошлой попытке.
                                message = null
                            }
                        }
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.size(72.dp))
                PinKey(digit = "0", enabled = !busy && lockoutMs <= 0) {
                    if (pin.length < 4) {
                        pin += "0"
                        message = null
                    }
                }
                TextButton(
                    onClick = { if (pin.isNotEmpty()) pin = pin.dropLast(1) },
                    enabled = !busy && pin.isNotEmpty(),
                    modifier = Modifier.size(72.dp),
                    // Без внутренних отступов слово «Удалить» помещается
                    // в 72dp одной строкой и не переносит последнюю букву.
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    Text(
                        text = "Удалить",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
            }
            if (biometricReady) {
                TextButton(
                    onClick = {
                        biometricPrompt = showBiometricPrompt(
                            activity = activity,
                            onSuccess = onUnlocked,
                        )
                    },
                    enabled = !busy,
                ) {
                    Text("вход по fingerprint")
                }
            }
            TextButton(
                onClick = { showWipeConfirm = true },
                enabled = !busy,
            ) {
                Text("Забыли PIN-код?")
            }
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Забыли PIN-код?") },
            text = {
                Text(
                    "Все сохранённые абоненты, пароли и настройки уведомлений " +
                        "будут удалены.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWipeConfirm = false
                        onWipe()
                    },
                ) {
                    Text("Удалить всё")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

/**
 * Fail-closed экран: настройки PIN есть, но прочитать их не удалось.
 * Не показываем содержимое приложения и не предлагаем ввод PIN — только сброс.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SecurityStorageCorruptedScreen(
    onWipe: () -> Unit,
    onRetry: () -> Unit,
) {
    var showConfirm by remember { mutableStateOf(false) }

    BackHandler(enabled = true) { }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // Экран показывается поверх уже отрисованного входа или кабинета
            // (за ним идёт автовход). Как и обычный замок, он модальный:
            // касания мимо текста и кнопки не должны доходить до скрытого
            // интерфейса — иначе открывались диалоги и запускался вход.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            .focusProperties {
                exit = { FocusRequester.Cancel }
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // При крупном шрифте или в ландшафте кнопка «Сбросить данные»
                // не должна уходить за край экрана: «Назад» здесь заблокирован.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text = "Не удалось прочитать защиту PIN-кодом",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Данные на устройстве недоступны без сброса. " +
                    "Сохранённые абоненты и пароли будут удалены.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry) {
                Text("Повторить")
            }
            Button(onClick = { showConfirm = true }) {
                Text("Сбросить данные")
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Сбросить данные?") },
            text = {
                Text(
                    "Все сохранённые абоненты, пароли и настройки уведомлений " +
                        "будут удалены.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        onWipe()
                    },
                ) {
                    Text("Удалить всё")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

@Composable
private fun PinDots(filled: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.semantics {
            contentDescription = "Введено $filled из 4 цифр PIN-кода"
        },
    ) {
        repeat(4) { index ->
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(
                        color = if (index < filled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun PinKey(
    digit: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        modifier = Modifier.size(72.dp),
    ) {
        Text(text = digit, style = MaterialTheme.typography.headlineSmall)
    }
}

/** Показывает биометрический запрос. Ошибки тихо оставляют ввод PIN. */
private fun showBiometricPrompt(
    activity: FragmentActivity?,
    onSuccess: () -> Unit,
): BiometricPrompt? {
    if (activity == null) return null
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(
                result: BiometricPrompt.AuthenticationResult,
            ) {
                onSuccess()
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Видикон")
        .setSubtitle("Подтвердите личность")
        .setNegativeButtonText("Ввести PIN-код")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        // Лицо/отпечаток приняты — вход сразу, без дополнительного «Подтвердить».
        .setConfirmationRequired(false)
        .build()
    runCatching { prompt.authenticate(info) }
    return prompt
}

private fun cancelBiometricPrompt(prompt: BiometricPrompt?) {
    runCatching { prompt?.cancelAuthentication() }
}

/** Пока замок на экране, нижний интерфейс не должен быть доступен TalkBack и фокусу. */
internal fun Modifier.lockHidesUnderlyingUi(locked: Boolean): Modifier {
    val policy = lockModalPolicy(locked)
    if (!policy.hideUnderlyingFromAccessibility && !policy.blockUnderlyingFocus) {
        return this
    }
    return this
        .semantics {
            if (policy.hideUnderlyingFromAccessibility) invisibleToUser()
        }
        .focusProperties { canFocus = !policy.blockUnderlyingFocus }
}

private enum class SecurityDialog {
    ENABLE, AUTH_DISABLE, AUTH_CHANGE_PIN, SET_NEW_PIN, WIPE
}

/** Вкладка «PIN»: включение входа по PIN и биометрии. */
@Composable
fun SecurityContent(
    store: SecurityStore,
    settings: SecuritySettings,
    onSettingsChanged: () -> Unit,
    onWipeAll: () -> Unit,
    appLocked: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<SecurityDialog?>(null) }
    LaunchedEffect(appLocked) {
        if (!overlayDialogsAllowed(appLocked)) dialog = null
    }
    // Сбой записи в EncryptedSharedPreferences/Keystore должен быть виден:
    // иначе настройка молча не сохраняется и переключатель «врёт».
    var storageError by remember { mutableStateOf(false) }
    // Запись настроек идёт в зашифрованное хранилище: пока она не завершилась,
    // повторные тапы и уход с вкладки не должны ни запускать вторую запись,
    // ни отменять первую (иначе сохранится не последнее значение).
    var securityBusy by remember { mutableStateOf(false) }
    val onStored: (Boolean) -> Unit = { saved ->
        storageError = !saved
        onSettingsChanged()
    }
    val saveSetting: (() -> Boolean) -> Unit = { block ->
        if (!securityBusy) {
            // Флаг ставим синхронно: два быстрых тапа до перерисовки иначе
            // запустили бы две записи, и порядок результата не гарантирован.
            securityBusy = true
            scope.launch {
                try {
                    // NonCancellable: уход с вкладки отменяет scope, но уже
                    // начатая запись должна дойти до конца.
                    val saved = withContext(NonCancellable + Dispatchers.Default) { block() }
                    onStored(saved)
                } finally {
                    securityBusy = false
                }
            }
        }
    }

    // Строку биометрии показываем только если на устройстве есть рабочий
    // сканер (отпечаток/лицо) и хотя бы один биометрический профиль заведён.
    // Иначе на телефоне без сканера остаётся только вход по PIN-коду.
    val lifecycleOwner = LocalLifecycleOwner.current
    var biometricAvailable by remember {
        mutableStateOf(
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK,
            ) == BiometricManager.BIOMETRIC_SUCCESS,
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                biometricAvailable = BiometricManager.from(context).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK,
                ) == BiometricManager.BIOMETRIC_SUCCESS
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PIN-код",
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.enabled,
                        enabled = !securityBusy,
                        onCheckedChange = { enabled ->
                            dialog = if (enabled) {
                                SecurityDialog.ENABLE
                            } else {
                                SecurityDialog.AUTH_DISABLE
                            }
                        },
                    )
                }
                if (settings.enabled && biometricAvailable) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Вход по Fingerprint",
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = settings.biometricEnabled,
                            enabled = !securityBusy,
                            onCheckedChange = { enabled ->
                                // Запись в EncryptedSharedPreferences не должна
                                // выполняться на главном потоке.
                                saveSetting { store.setBiometricEnabled(enabled) }
                            },
                        )
                    }
                }
                if (settings.enabled) {
                    TextButton(
                        onClick = { dialog = SecurityDialog.AUTH_CHANGE_PIN },
                        enabled = !securityBusy,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("Изменить PIN-код")
                    }
                }
            }
        }

        // Сброс данных имеет смысл только когда PIN действительно забыт,
        // то есть PIN включён. Иначе это лишнее деструктивное действие.
        if (settings.enabled) {
            TextButton(
                onClick = { dialog = SecurityDialog.WIPE },
                enabled = !securityBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Забыли PIN-код?")
            }
        }
        if (storageError) {
            Text(
                text = "Не удалось сохранить настройку. Попробуйте ещё раз.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    when (dialog) {
        SecurityDialog.ENABLE -> PinSetupDialog(
            title = "Задайте PIN-код",
            onDismiss = { dialog = null },
            onConfirm = { pin ->
                dialog = null
                // PBKDF2 на 120 000 итераций не должен подвешивать UI.
                saveSetting { store.enable(pin) }
            },
        )
        SecurityDialog.AUTH_DISABLE -> PinAuthDialog(
            store = store,
            biometricEnabled = settings.biometricEnabled,
            title = "Отключить PIN-код",
            onDismiss = { dialog = null },
            onSuccess = {
                dialog = null
                saveSetting { store.disable() }
            },
        )
        SecurityDialog.AUTH_CHANGE_PIN -> PinAuthDialog(
            store = store,
            biometricEnabled = settings.biometricEnabled,
            title = "Введите текущий PIN-код",
            onDismiss = { dialog = null },
            onSuccess = { dialog = SecurityDialog.SET_NEW_PIN },
        )
        SecurityDialog.SET_NEW_PIN -> PinSetupDialog(
            title = "Новый PIN-код",
            onDismiss = { dialog = null },
            onConfirm = { pin ->
                dialog = null
                saveSetting { store.setPin(pin) }
            },
        )
        SecurityDialog.WIPE -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Забыли PIN-код?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        dialog = null
                        onWipeAll()
                    },
                ) {
                    Text("Удалить всё")
                }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) {
                    Text("Отмена")
                }
            },
        )
        null -> Unit
    }
}

@Composable
private fun PinSetupDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinField(
                    value = first,
                    onValueChange = {
                        first = it
                        // Ошибка относилась к прошлой попытке подтверждения.
                        error = null
                    },
                    label = "PIN-код",
                )
                PinField(
                    value = second,
                    onValueChange = {
                        second = it
                        error = null
                    },
                    label = "Повторите PIN-код",
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when {
                        !SecurityStore.isValidPin(first) ->
                            error = "Введите четыре цифры"
                        first != second -> error = "PIN-код не совпадает"
                        else -> onConfirm(first)
                    }
                },
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        },
    )
}

@Composable
private fun PinAuthDialog(
    store: SecurityStore,
    biometricEnabled: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableStateOf(0L) }
    var biometricPrompt by remember { mutableStateOf<BiometricPrompt?>(null) }
    LaunchedEffect(Unit) {
        lockoutMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
    }
    LaunchedEffect(pinLockoutTickerActive(lockoutMs)) {
        while (pinLockoutTickerActive(lockoutMs)) {
            kotlinx.coroutines.delay(500)
            lockoutMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (shouldCancelBiometricPrompt(screenClosing = true)) {
                cancelBiometricPrompt(biometricPrompt)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lockoutMs > 0) {
                    Text(
                        text = "Слишком много попыток. Повторите через ${pinLockoutSecondsRemaining(lockoutMs)} с",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                PinField(
                    value = pin,
                    onValueChange = {
                        pin = it
                        // Ошибка относилась к прошлой попытке подтверждения.
                        error = null
                    },
                    label = "Текущий PIN-код",
                )
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (biometricEnabled &&
                    BiometricManager.from(context).canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK,
                    ) == BiometricManager.BIOMETRIC_SUCCESS
                ) {
                    // Отпечаток — приоритетный способ подтверждения: при
                    // открытии диалога сканер вызывается сам, поле PIN-кода
                    // остаётся запасным вариантом.
                    LaunchedEffect(biometricEnabled) {
                        if (activity != null) {
                            biometricPrompt = showBiometricPrompt(
                                activity = activity,
                                onSuccess = onSuccess,
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            biometricPrompt = showBiometricPrompt(
                                activity = activity,
                                onSuccess = onSuccess,
                            )
                        },
                    ) {
                        Text("Fingerprint")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                // Пустое поле не отправляем: это не попытка ввода.
                enabled = pin.isNotEmpty() && !busy && lockoutMs <= 0,
                onClick = {
                    if (busy || lockoutMs > 0) return@TextButton
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.Default) { store.verify(pin) }
                        val waitMs = withContext(Dispatchers.Default) { store.lockoutRemainingMs() }
                        busy = false
                        lockoutMs = waitMs
                        if (ok) {
                            onSuccess()
                        } else {
                            // Как на экране замка: после серии ошибок честно
                            // показываем паузу, иначе верный PIN выглядит неверным.
                            error = if (waitMs > 0) {
                                "Слишком много попыток. Повторите через ${pinLockoutSecondsRemaining(waitMs)} с"
                            } else {
                                "Неверный PIN-код"
                            }
                        }
                    }
                },
            ) {
                Text("Подтвердить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        },
    )
}

@Composable
private fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            if (input.length <= 4 && input.all { it.isDigit() }) onValueChange(input)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
}
