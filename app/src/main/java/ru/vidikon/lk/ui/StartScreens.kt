package ru.vidikon.lk.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius as GraphicsCornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.delay
import ru.vidikon.lk.LoginScreen
import ru.vidikon.lk.MarketAlbumsContent
import ru.vidikon.lk.MarketProductContent
import ru.vidikon.lk.MarketProductsContent
import ru.vidikon.lk.R
import ru.vidikon.lk.VidikonViewModel
import ru.vidikon.lk.cabinetCalendar
import ru.vidikon.lk.data.ConnectClient
import ru.vidikon.lk.data.applyPhoneInput
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Из «Фамилия Имя Отчество» договора берём имя (второе слово). */
internal fun greetingName(fio: String?): String? {
    val tokens = fio?.trim()?.split(Regex("\\s+"))?.filter { it.isNotBlank() } ?: return null
    return when {
        tokens.size >= 2 -> tokens[1]
        else -> tokens.firstOrNull()
    }
}

/**
 * iOS-стиль нажатия: элемент пружинно сжимается, пока палец на нём.
 * interactionSource нужно передать и в clickable, и сюда.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// --- Экран приветствия до входа ---

/** Первый экран без сессии: фото, логотип, «Войти» и три действия. */
@Composable
fun WelcomeScreen(
    onLogin: () -> Unit,
    onBecomeClient: () -> Unit,
    onTariffs: () -> Unit,
    onConnectionCheck: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorResource(R.color.start_background))
            .verticalScroll(rememberScrollState()),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.start_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Лёгкий градиент снизу: логотип и текст читаются на любом фото.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xFF0077B4).copy(alpha = 0.85f)),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.start_logo),
                    contentDescription = "Видикон",
                    modifier = Modifier.width(170.dp),
                    contentScale = ContentScale.FillWidth,
                )
                Text(
                    text = stringResource(R.string.welcome_title),
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                val heroInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = onLogin,
                    interactionSource = heroInteraction,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = colorResource(R.color.vidikon_blue),
                    ),
                    modifier = Modifier
                        .pressScale(heroInteraction)
                        .width(190.dp)
                        .height(50.dp),
                ) {
                    Text(
                        text = stringResource(R.string.welcome_login_button),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StartActionCard(
                iconRes = R.drawable.ic_person_add,
                title = stringResource(R.string.action_become_client),
                hint = stringResource(R.string.action_become_client_hint),
                onClick = onBecomeClient,
            )
            StartActionCard(
                iconRes = R.drawable.ic_tag,
                title = stringResource(R.string.action_tariffs),
                hint = stringResource(R.string.action_tariffs_hint),
                onClick = onTariffs,
            )
            StartActionCard(
                iconRes = R.drawable.ic_pin_check,
                title = stringResource(R.string.action_connection_check),
                hint = stringResource(R.string.action_connection_check_hint),
                onClick = onConnectionCheck,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StartActionCard(iconRes: Int, title: String, hint: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colorResource(R.color.vidikon_blue)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(25.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorResource(R.color.start_text_dark),
                )
                Text(
                    text = hint,
                    fontSize = 13.sp,
                    color = colorResource(R.color.start_text_gray),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colorResource(R.color.start_text_gray),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

// --- Общие элементы экранов входа ---

/** Поле с плавающей меткой на рамке — нативный Material OutlinedTextField. */
@Composable
fun StartField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(text = label, fontSize = 12.sp) },
        shape = RoundedCornerShape(10.dp),
        visualTransformation = if (isPassword && !reveal) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
        ),
        trailingIcon = if (isPassword) {
            {
                Icon(
                    painter = painterResource(if (reveal) R.drawable.ic_eye_closed else R.drawable.ic_eye_open),
                    contentDescription = if (reveal) "Скрыть пароль" else "Показать пароль",
                    tint = colorResource(R.color.start_text_gray),
                    modifier = Modifier.clickable { reveal = !reveal },
                )
            }
        } else {
            null
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colorResource(R.color.vidikon_blue),
            unfocusedBorderColor = colorResource(R.color.field_border),
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            cursorColor = colorResource(R.color.vidikon_blue),
            focusedLabelColor = colorResource(R.color.vidikon_blue),
            unfocusedLabelColor = colorResource(R.color.start_text_gray),
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** То же поле с явным курсором: маска телефона должна управлять выделением. */
@Composable
fun StartField(
    label: String,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(text = label, fontSize = 12.sp) },
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colorResource(R.color.vidikon_blue),
            unfocusedBorderColor = colorResource(R.color.field_border),
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            cursorColor = colorResource(R.color.vidikon_blue),
            focusedLabelColor = colorResource(R.color.vidikon_blue),
            unfocusedLabelColor = colorResource(R.color.start_text_gray),
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Телефон «Стать клиентом» / проверки адреса: маска и курсор после правки. */
@Composable
fun PhoneStartField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
) {
    StartField(
        label = "Телефон",
        value = value,
        onValueChange = { incoming ->
            if (incoming.text == value.text) {
                onValueChange(incoming)
            } else {
                val edit = applyPhoneInput(
                    previousText = value.text,
                    incomingText = incoming.text,
                    incomingCursor = incoming.selection.end,
                )
                onValueChange(TextFieldValue(edit.text, TextRange(edit.cursor)))
            }
        },
        keyboardType = KeyboardType.Phone,
    )
}

/**
 * Загрузчик в стиле логотипа: синий треугольник, красный круг и зелёный
 * квадрат вращаются вокруг центра, как в референсе после нажатия «Войти».
 */
@Composable
fun LogoLoader(size: Dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "logoLoader")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "angle",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    Canvas(modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = (this.size.minDimension / 4.2f) * pulse
        val unit = this.size.minDimension / 10f
        rotate(degrees = angle, pivot = center) {
            // Треугольник (элемент логотипа Видикон).
            val top = polar(center, radius, 0f)
            val height = unit * 1.15f
            val triangle = Path().apply {
                moveTo(top.x, top.y - height / 2f)
                lineTo(top.x + unit, top.y + height / 2f)
                lineTo(top.x - unit, top.y + height / 2f)
                close()
            }
            drawPath(triangle, Color(0xFF8FD8F5))
            // Красный круг.
            drawCircle(Color(0xFFE0262B), radius = unit * 0.56f, center = polar(center, radius, 120f))
            // Зелёный квадрат.
            val square = polar(center, radius, 240f)
            val half = unit * 0.5f
            drawRoundRect(
                color = Color(0xFF39B54A),
                topLeft = Offset(square.x - half, square.y - half),
                size = Size(unit, unit),
                cornerRadius = GraphicsCornerRadius(unit * 0.18f, unit * 0.18f),
            )
        }
    }
}

private fun polar(center: Offset, radius: Float, angleDeg: Float): Offset {
    val angle = Math.toRadians(angleDeg.toDouble() - 90.0)
    return Offset(
        center.x + (radius * cos(angle)).toFloat(),
        center.y + (radius * sin(angle)).toFloat(),
    )
}

/** Брендовый сплэш-загрузчик: показывается при запуске и на время автовхода,
 *  пока стартовый флоу и кабинет не готовы к показу. */
@Composable
fun SplashView(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorResource(R.color.start_background)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LogoLoader(size = 56.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                "Видикон",
                color = colorResource(R.color.start_text_gray),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

// --- Приветствие после входа ---

private enum class DayPart { MORNING, DAY, EVENING }

private fun dayPartNow(): DayPart {
    val hour = cabinetCalendar().get(java.util.Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> DayPart.MORNING
        in 12..16 -> DayPart.DAY
        else -> DayPart.EVENING
    }
}

private fun DayPart.greetingLine(): String = when (this) {
    DayPart.MORNING -> "Доброе утро,"
    DayPart.DAY -> "Добрый день,"
    DayPart.EVENING -> "Добрый вечер,"
}

/**
 * Экран-приветствие сразу после входа: круг, растущий из точки кнопки
 * «Войти», открывает сцену по времени суток, имя появляется по буквам,
 * затем экран уходит вверх в кабинет. Тапом пропускается.
 */
@Composable
fun GreetingScreen(
    name: String?,
    onFinished: () -> Unit,
    originFraction: Offset = Offset(0.5f, 0.44f),
    onCovered: () -> Unit = {},
) {
    val dayPart = remember { dayPartNow() }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val screenW = configuration.screenWidthDp.toFloat()
    val screenH = configuration.screenHeightDp.toFloat()
    // Точка, из которой раскрывается круг: центр кнопки «Войти» на экране
    // логина (доля ширины/высоты экрана), в пикселях.
    val originPx = with(density) {
        Offset(
            (originFraction.x * screenW).dp.toPx(),
            (originFraction.y * screenH).dp.toPx(),
        )
    }
    // До дальнего угла — чтобы круг гарантированно накрыл весь экран.
    val farthestDp = maxOf(
        hypot(originFraction.x * screenW, originFraction.y * screenH),
        hypot(screenW - originFraction.x * screenW, originFraction.y * screenH),
        hypot(originFraction.x * screenW, screenH - originFraction.y * screenH),
        hypot(screenW - originFraction.x * screenW, screenH - originFraction.y * screenH),
    )
    val maxRadiusPx = with(density) { farthestDp.dp.toPx() }

    val reveal = remember { Animatable(0f) }
    val lineAlpha = remember { Animatable(0f) }
    val letters = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    val logoAlpha = remember { Animatable(0f) }
    val coveredCallback = rememberUpdatedState(onCovered)

    LaunchedEffect(Unit) {
        delay(100)
        reveal.animateTo(1f, tween(700, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)))
        // Круг уже закрыл весь экран: фон логина больше не нужен, иначе
        // выход приветствия на 600 мс открывает поле с номером договора.
        coveredCallback.value()
        logoAlpha.animateTo(1f, tween(500))
        lineAlpha.animateTo(1f, tween(500, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)))
        val count = name?.length ?: 0
        if (count > 0) {
            // Цель — на 2 больше длины: буквы доезжают до полного значения,
            // иначе последние буквы остаются в полупрозрачном «съехавшем» виде.
            letters.animateTo(
                (count + 2).toFloat(),
                tween((count * 70 + 480).coerceAtLeast(480), easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)),
            )
        }
        delay(1300)
        exit.animateTo(1f, tween(600, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)))
        onFinished()
    }

    // Сцена занимает весь экран; круговая маска растёт из точки «Войти».
    // Чтение reveal.value внутри graphicsLayer — на каждый кадр отрисовки.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - exit.value
                translationY = -140f * exit.value
                shape = CircleRevealShape(originPx, reveal.value * maxRadiusPx)
                clip = true
            }
            .pointerInput(Unit) { detectTapGestures { onFinished() } },
    ) {
        GreetingScene(dayPart = dayPart, modifier = Modifier.fillMaxSize())
        // Логотип — у верхнего края сцены, как в референсе.
        Image(
            painter = painterResource(R.drawable.start_logo),
            contentDescription = "Видикон",
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp)
                .width(150.dp)
                .alpha(logoAlpha.value),
            contentScale = ContentScale.FillWidth,
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = dayPart.greetingLine(),
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    shadow = Shadow(Color.Black.copy(alpha = 0.25f), Offset(0f, 4f), 14f),
                ),
                modifier = Modifier
                    .alpha(lineAlpha.value)
                    .graphicsLayer { translationY = (1f - lineAlpha.value) * 36f },
            )
            if (!name.isNullOrBlank()) {
                // Имя из договора показываем с «!», как в референсе.
                val displayName = "$name!"
                Row {
                    displayName.forEachIndexed { index, letter ->
                        val progress = ((letters.value - index) / 2f).coerceIn(0f, 1f)
                        Text(
                            text = letter.toString(),
                            color = Color.White,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(
                                shadow = Shadow(Color.Black.copy(alpha = 0.25f), Offset(0f, 5f), 16f),
                            ),
                            modifier = Modifier
                                .alpha(progress)
                                .graphicsLayer { translationY = (1f - progress) * 44f },
                        )
                    }
                }
            }
        }
    }
}

/** Круглая маска reveal: овал с центром в точке нажатия и растущим радиусом. */
private class CircleRevealShape(
    private val origin: Offset,
    private val radius: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Generic(
        Path().apply {
            if (radius > 0f) {
                addOval(Rect(center = origin, radius = radius))
            }
        },
    )
}

private data class Star(val x: Float, val y: Float, val radius: Float, val phase: Float)

/** Сцена-фон приветствия: рассвет, день с облаками или звёздная ночь. */
@Composable
private fun GreetingScene(dayPart: DayPart, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scene")
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5000, easing = LinearEasing)),
        label = "time",
    )
    val stars = remember(dayPart) {
        val random = Random(41)
        List(24) {
            Star(
                x = random.nextFloat(),
                y = random.nextFloat() * 0.85f,
                radius = 1.4f + random.nextFloat() * 1.4f,
                phase = random.nextFloat() * 6.28f,
            )
        }
    }
    Canvas(modifier) {
        val width = size.width
        val height = size.height
        drawRect(
            brush = when (dayPart) {
                DayPart.MORNING -> Brush.verticalGradient(
                    listOf(
                        Color(0xFF00A0E0),
                        Color(0xFF4DB8E6),
                        Color(0xFFB9CFE0),
                        Color(0xFFF0E6DE),
                    ),
                )
                DayPart.DAY -> Brush.verticalGradient(
                    listOf(Color(0xFF0090CC), Color(0xFF00A0E0), Color(0xFF6FCBF0)),
                )
                DayPart.EVENING -> Brush.verticalGradient(
                    listOf(Color(0xFF0B2545), Color(0xFF123E6B), Color(0xFF1E6FA8)),
                )
            },
        )
        when (dayPart) {
            DayPart.MORNING -> {
                val sun = Offset(width * 0.5f, height * 0.74f)
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFFFFF1D6).copy(alpha = 0.95f),
                            Color(0xFFFFD9A8).copy(alpha = 0.5f),
                            Color.Transparent,
                        ),
                        center = sun,
                        radius = height * 0.26f,
                    ),
                    radius = height * 0.26f,
                    center = sun,
                )
                drawCircle(Color(0xFFFFFDF5), radius = height * 0.085f, center = sun)
                // Дюны на горизонте, как в референсе.
                val dune1 = Path().apply {
                    moveTo(0f, height * 0.84f)
                    cubicTo(width * 0.25f, height * 0.78f, width * 0.55f, height * 0.88f, width, height * 0.82f)
                    lineTo(width, height)
                    lineTo(0f, height)
                    close()
                }
                drawPath(
                    dune1,
                    Brush.verticalGradient(
                        listOf(Color(0xFFF7C9A6).copy(alpha = 0.9f), Color(0xFFF2B58F)),
                        startY = height * 0.78f,
                        endY = height,
                    ),
                )
                val dune2 = Path().apply {
                    moveTo(0f, height * 0.92f)
                    cubicTo(width * 0.3f, height * 0.86f, width * 0.6f, height * 0.96f, width, height * 0.9f)
                    lineTo(width, height)
                    lineTo(0f, height)
                    close()
                }
                drawPath(
                    dune2,
                    Brush.verticalGradient(
                        listOf(Color(0xFFE9A985), Color(0xFFD9956F)),
                        startY = height * 0.86f,
                        endY = height,
                    ),
                )
            }
            DayPart.DAY -> {
                val glow = Offset(width * 0.78f, height * 0.2f)
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFFFFF7D6).copy(alpha = 0.65f),
                            Color.Transparent,
                        ),
                        center = glow,
                        radius = height * 0.18f,
                    ),
                    radius = height * 0.18f,
                    center = glow,
                )
                drawCircle(Color(0xFFFFF6D0), radius = height * 0.05f, center = glow)
                cloud(Offset(width * wrap(time + 0.15f), height * 0.3f), height * 0.05f, 0.85f)
                cloud(Offset(width * wrap(0.75f - time * 0.5f), height * 0.55f), height * 0.062f, 0.7f)
                cloud(Offset(width * wrap(time * 0.6f + 0.4f), height * 0.78f), height * 0.04f, 0.55f)
            }
            DayPart.EVENING -> {
                val moon = Offset(width * 0.75f, height * 0.22f)
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFFFFF4D0).copy(alpha = 0.4f),
                            Color.Transparent,
                        ),
                        center = moon,
                        radius = height * 0.16f,
                    ),
                    radius = height * 0.16f,
                    center = moon,
                )
                // Полумесяц: из полного круга «вычитаем» смещённый круг —
                // граница остаётся ровной при любом фоне.
                val moonRadius = height * 0.05f
                val moonPath = Path().apply {
                    addOval(Rect(center = moon, radius = moonRadius))
                }
                val cut = Path().apply {
                    addOval(
                        Rect(
                            center = moon + Offset(moonRadius * 0.62f, -moonRadius * 0.36f),
                            radius = moonRadius * 0.92f,
                        ),
                    )
                }
                val crescent = Path().apply {
                    op(moonPath, cut, PathOperation.Difference)
                }
                drawPath(crescent, Color(0xFFFFF3CF))
                stars.forEach { star ->
                    val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin((time * 6.28f + star.phase).toDouble()).toFloat())
                    drawCircle(
                        Color.White.copy(alpha = twinkle),
                        radius = star.radius,
                        center = Offset(star.x * width, star.y * height),
                    )
                }
            }
        }
    }
}

private fun wrap(value: Float): Float =
    ((value % 1.15f) + 1.15f) % 1.15f - 0.05f

private fun DrawScope.cloud(center: Offset, radius: Float, alpha: Float) {
    val color = Color.White.copy(alpha = alpha)
    drawCircle(color, radius = radius, center = center)
    drawCircle(color, radius = radius * 0.72f, center = center + Offset(-radius * 0.95f, radius * 0.28f))
    drawCircle(color, radius = radius * 0.85f, center = center + Offset(radius * 0.95f, radius * 0.3f))
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - radius * 1.6f, center.y + radius * 0.2f),
        size = Size(radius * 3.2f, radius),
        cornerRadius = GraphicsCornerRadius(radius * 0.5f, radius * 0.5f),
    )
}

// --- Экраны подключения ---

/** Оболочка подэкранов: синяя шапка со стрелкой «Назад» и прокручиваемое тело. */
@Composable
private fun SubScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorResource(R.color.start_background)),
    ) {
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
                ),
        ) {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Кнопка «Назад» как на iOS: белая капсула с шевроном и подписью.
                val backInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .pressScale(backInteraction)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .clickable(
                            interactionSource = backInteraction,
                            indication = null,
                            onClick = onBack,
                        )
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Назад",
                        tint = colorResource(R.color.vidikon_blue),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Назад",
                        color = colorResource(R.color.vidikon_blue),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(2.2f),
                )
            }
        }
        // Контент без собственного скролла: экраны сами решают, скроллить
        // ли (в каталоге уже есть вертикальный скролл — вложенный запрещён).
        Column(
            modifier = Modifier
                .weight(1f)
                .imePadding()
                .padding(start = 16.dp, top = 30.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
private fun AcceptanceRow(agreed: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Checkbox(
            checked = agreed,
            onCheckedChange = onChecked,
            colors = CheckboxDefaults.colors(checkedColor = colorResource(R.color.vidikon_blue)),
        )
        Text(
            text = "Согласен на обработку персональных данных",
            fontSize = 13.sp,
            color = colorResource(R.color.start_text_gray),
            modifier = Modifier
                .padding(top = 14.dp)
                .clickable { onChecked(!agreed) },
        )
    }
}

@Composable
private fun ConnectError(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFFDECEA),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            color = Color(0xFFB3261E),
            fontSize = 13.sp,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun SubmitButton(
    text: String,
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = colorResource(R.color.vidikon_blue),
            contentColor = Color.White,
            disabledContainerColor = colorResource(R.color.vidikon_button_disabled),
            disabledContentColor = Color.White,
        ),
        modifier = Modifier
            .pressScale(interaction)
            .fillMaxWidth()
            .height(52.dp),
    ) {
        if (busy) {
            LogoLoader(size = 28.dp)
        } else {
            Text(text = text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ConnectSuccess(title: String, text: String, onDone: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 40.dp),
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(colorResource(R.color.vidikon_blue)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "✓",
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = colorResource(R.color.start_text_dark),
            textAlign = TextAlign.Center,
        )
        Text(
            text = text,
            fontSize = 14.sp,
            color = colorResource(R.color.start_text_gray),
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onDone,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = colorResource(R.color.vidikon_blue),
                contentColor = Color.White,
            ),
            modifier = Modifier
                .width(180.dp)
                .height(50.dp),
        ) {
            Text(text = "Готово", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Экран «Стать клиентом»: заявка на подключение (Имя + Телефон). */
@Composable
fun LeadFormScreen(vm: VidikonViewModel, onBack: () -> Unit) {
    val state = vm.uiState
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(TextFieldValue("")) }
    // Согласие на обработку ПД должно быть осознанным действием,
    // а не заранее отмеченной галочкой (152-ФЗ).
    var agreed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.openLeadForm() }

    SubScaffold(title = stringResource(R.string.action_become_client), onBack = onBack) {
        if (state.leadDone) {
            ConnectSuccess(
                title = "Заявка отправлена!",
                text = "Мы свяжемся с вами в ближайшее время и договоримся о подключении.",
                onDone = onBack,
            )
            return@SubScaffold
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StartField(
                label = "Имя",
                value = name,
                onValueChange = { name = it },
            )
            PhoneStartField(
                value = phone,
                onValueChange = { phone = it },
            )
            AcceptanceRow(agreed = agreed, onChecked = { agreed = it })
            state.leadMessage?.let { message -> ConnectError(message) }
            SubmitButton(
                text = "Отправить",
                enabled = name.isNotBlank() && ConnectClient.isPhoneComplete(phone.text) && agreed,
                busy = state.leadBusy,
                onClick = { vm.submitLead(name = name, phone = phone.text) },
            )
        }
    }
}

/** Экран «Проверка возможности подключения» с адресами сайта. */
@Composable
fun ConnectionCheckScreen(vm: VidikonViewModel, onBack: () -> Unit) {
    val state = vm.uiState
    var street by remember { mutableStateOf("") }
    var building by remember { mutableStateOf("") }
    var flat by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(TextFieldValue("")) }
    // Согласие на обработку ПД должно быть осознанным действием,
    // а не заранее отмеченной галочкой (152-ФЗ).
    var agreed by remember { mutableStateOf(false) }
    var streetPicker by remember { mutableStateOf(false) }
    var buildingPicker by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.openConnectionCheck() }

    SubScaffold(
        title = stringResource(R.string.action_connection_check),
        onBack = {
            vm.closeConnectScreens()
            onBack()
        },
    ) {
        if (state.checkDone) {
            ConnectSuccess(
                title = "Проверка отправлена",
                text = "Спасибо! Мы свяжемся с вами и сообщим, можно ли к вам подключить услуги Видикон.",
                onDone = {
                    vm.closeConnectScreens()
                    onBack()
                },
            )
            return@SubScaffold
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.checkStreetsBusy && state.checkStreets.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(text = "Загружаем адреса…", fontSize = 14.sp)
                }
            }
            state.checkStreetsMessage?.let { message ->
                ConnectError(message)
                Button(
                    onClick = vm::retryConnectionCheckData,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.vidikon_blue),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Повторить")
                }
            }
            // Улица — выбор из списка сайта (203 улицы с префиксами типов).
            PickerField(
                label = "Улица",
                value = street,
                enabled = state.checkStreets.isNotEmpty(),
                onClick = { streetPicker = true },
            )
            // Дом — зависимый список из базы адресов сайта.
            PickerField(
                label = "Дом",
                value = building,
                enabled = street.isNotBlank() && state.checkAddressDb != null,
                onClick = { buildingPicker = true },
            )
            StartField(
                label = "Квартира",
                value = flat,
                onValueChange = { flat = it },
            )
            StartField(
                label = "Имя",
                value = name,
                onValueChange = { name = it },
            )
            PhoneStartField(
                value = phone,
                onValueChange = { phone = it },
            )
            AcceptanceRow(agreed = agreed, onChecked = { agreed = it })
            state.checkMessage?.let { message -> ConnectError(message) }
            SubmitButton(
                text = "Отправить",
                enabled = street.isNotBlank() && building.isNotBlank() &&
                    ConnectClient.isPhoneComplete(phone.text) && agreed,
                busy = state.checkBusy,
                onClick = {
                    vm.submitConnectionCheck(
                        street = street,
                        building = building,
                        flat = flat,
                        name = name,
                        phone = phone.text,
                    )
                },
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Не нашли свой адрес? Позвоните нам:",
                    fontSize = 12.sp,
                    color = colorResource(R.color.start_text_gray),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                val dialContext = LocalContext.current
                Text(
                    text = "+7 (4912) 709-709",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorResource(R.color.vidikon_blue),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            // На устройстве без телефонного приложения
                            // startActivity бросил бы ActivityNotFoundException.
                            runCatching {
                                dialContext.startActivity(
                                    Intent(Intent.ACTION_DIAL, "tel:+74912709709".toUri()),
                                )
                            }
                        }
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
    if (streetPicker) {
        StreetPickerSheet(
            streets = state.checkStreets,
            onDismiss = { streetPicker = false },
            onSelect = { selected ->
                street = selected
                building = ""
                streetPicker = false
            },
        )
    }
    if (buildingPicker) {
        BuildingPickerSheet(
            houses = state.checkAddressDb?.houses(street).orEmpty(),
            onDismiss = { buildingPicker = false },
            onSelect = { selected ->
                building = selected
                buildingPicker = false
            },
        )
    }
}

/** Поле-кнопка выбора значения из списка (улица/здание). */
@Composable
private fun PickerField(label: String, value: String, enabled: Boolean, onClick: () -> Unit) {
    Box {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(text = label, fontSize = 12.sp) },
            shape = RoundedCornerShape(10.dp),
            trailingIcon = {
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = colorResource(R.color.start_text_gray),
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colorResource(R.color.field_border),
                unfocusedBorderColor = colorResource(R.color.field_border),
                disabledBorderColor = colorResource(R.color.field_border).copy(alpha = 0.6f),
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                disabledContainerColor = Color.White,
                focusedLabelColor = colorResource(R.color.start_text_gray),
                unfocusedLabelColor = colorResource(R.color.start_text_gray),
                disabledLabelColor = colorResource(R.color.start_text_gray).copy(alpha = if (enabled) 1f else 0.6f),
                disabledTextColor = colorResource(R.color.start_text_dark).copy(alpha = if (enabled) 1f else 0.6f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        // Прозрачная зона тапа поверх поля: шит открывается кликом,
        // а само поле не получает фокус клавиатуры. Подпись для TalkBack
        // задаём здесь же: у самой зоны своей семантики нет.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(enabled = enabled, onClick = onClick)
                .semantics {
                    contentDescription = if (value.isBlank()) label else "$label: $value"
                },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreetPickerSheet(
    streets: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Выберите улицу",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorResource(R.color.start_text_dark),
            )
            StartField(
                label = "Поиск",
                value = query,
                onValueChange = { query = it },
            )
            val filtered = streets.filter { it.contains(query.trim(), ignoreCase = true) }
            LazyColumn(
                modifier = Modifier.heightIn(max = 430.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered) { option ->
                    Text(
                        text = option,
                        fontSize = 15.sp,
                        color = colorResource(R.color.start_text_dark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(option) }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildingPickerSheet(
    houses: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Выберите дом",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorResource(R.color.start_text_dark),
            )
            if (houses.isEmpty()) {
                Text(
                    text = "Для выбранной улицы нет подключённых домов. Позвоните нам — проверим: +7 (4912) 709-709",
                    fontSize = 14.sp,
                    color = colorResource(R.color.start_text_gray),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 430.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(houses) { house ->
                        Text(
                            text = house,
                            fontSize = 15.sp,
                            color = colorResource(R.color.start_text_dark),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelect(house) }
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                        )
                    }
                }
            }
        }
    }
}

// --- Навигация стартового потока ---

private enum class StartScreen { WELCOME, LOGIN, LEAD, CHECK, MARKET_ALBUMS, MARKET_PRODUCTS, MARKET_PRODUCT }

/** Поток без сессии: приветствие → логин / заявка / тарифы / проверка. */
@Composable
fun StartFlow(vm: VidikonViewModel, onLogin: (String, String) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(StartScreen.WELCOME.name) }
    val current = runCatching { StartScreen.valueOf(screen) }.getOrDefault(StartScreen.WELCOME)

    // Процесс мог быть убит на экране каталога: rememberSaveable вернул экран,
    // а модель создана заново и данных в ней нет. Восстанавливаем один раз.
    LaunchedEffect(Unit) {
        when (current) {
            StartScreen.MARKET_ALBUMS ->
                if (vm.uiState.marketAlbums.isEmpty()) vm.openMarketAlbums()
            // id подборки не переживает смерть процесса: вместо пустого
            // экрана возвращаемся к списку подборок.
            StartScreen.MARKET_PRODUCTS, StartScreen.MARKET_PRODUCT -> {
                val lost = if (current == StartScreen.MARKET_PRODUCTS) {
                    vm.uiState.marketProducts.isEmpty()
                } else {
                    vm.uiState.marketProduct == null
                }
                if (lost) {
                    screen = StartScreen.MARKET_ALBUMS.name
                    if (vm.uiState.marketAlbums.isEmpty()) vm.openMarketAlbums()
                }
            }
            else -> Unit
        }
    }

    BackHandler(enabled = current != StartScreen.WELCOME) {
        when (current) {
            StartScreen.LOGIN, StartScreen.LEAD, StartScreen.CHECK ->
                screen = StartScreen.WELCOME.name
            StartScreen.MARKET_ALBUMS -> {
                vm.closeMarketScreens()
                screen = StartScreen.WELCOME.name
            }
            StartScreen.MARKET_PRODUCTS -> screen = StartScreen.MARKET_ALBUMS.name
            StartScreen.MARKET_PRODUCT -> screen = StartScreen.MARKET_PRODUCTS.name
            StartScreen.WELCOME -> Unit
        }
    }

    // Переходы между экранами: вперёд — слайд справа, назад — слайд слева.
    AnimatedContent(
        targetState = current,
        transitionSpec = {
            if (targetState.ordinal >= initialState.ordinal) {
                (slideInHorizontally { it } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally { -it } + fadeOut(tween(160)))
            } else {
                (slideInHorizontally { -it } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally { it } + fadeOut(tween(160)))
            }
        },
        label = "startFlow",
    ) { animatedScreen ->
        when (animatedScreen) {
        StartScreen.WELCOME -> WelcomeScreen(
            onLogin = { screen = StartScreen.LOGIN.name },
            onBecomeClient = { screen = StartScreen.LEAD.name },
            onTariffs = {
                vm.openMarketAlbums()
                screen = StartScreen.MARKET_ALBUMS.name
            },
            onConnectionCheck = { screen = StartScreen.CHECK.name },
        )
        StartScreen.LOGIN -> LoginScreen(
            padding = PaddingValues(0.dp),
            vm = vm,
            initialLogin = vm.uiState.activeProfile?.login.orEmpty(),
            onLogin = onLogin,
        )
        StartScreen.LEAD -> LeadFormScreen(
            vm = vm,
            onBack = { screen = StartScreen.WELCOME.name },
        )
        StartScreen.CHECK -> ConnectionCheckScreen(
            vm = vm,
            onBack = { screen = StartScreen.WELCOME.name },
        )
            StartScreen.MARKET_ALBUMS -> SubScaffold(
            title = "Тарифы Видикон",
            onBack = {
                vm.closeMarketScreens()
                screen = StartScreen.WELCOME.name
            },
        ) {
            MarketAlbumsContent(
                state = vm.uiState,
                onOpenAlbum = { album ->
                    vm.openMarketAlbum(album)
                    screen = StartScreen.MARKET_PRODUCTS.name
                },
                onRetry = { vm.openMarketAlbums() },
            )
        }
        StartScreen.MARKET_PRODUCTS -> SubScaffold(
            title = vm.uiState.marketAlbumTitle ?: "Тарифы",
            onBack = { screen = StartScreen.MARKET_ALBUMS.name },
        ) {
            MarketProductsContent(
                state = vm.uiState,
                onOpenProduct = { product ->
                    vm.openMarketProduct(product)
                    screen = StartScreen.MARKET_PRODUCT.name
                },
                onRetry = { vm.retryMarketProducts() },
            )
        }
        StartScreen.MARKET_PRODUCT -> SubScaffold(
            title = vm.uiState.marketProduct?.title ?: "",
            onBack = { screen = StartScreen.MARKET_PRODUCTS.name },
        ) {
            MarketProductContent(product = vm.uiState.marketProduct)
        }
        }
    }
}

