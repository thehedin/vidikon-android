package ru.vidikon.lk.ui

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Фирменная схема всего приложения: синий Видикон #00A0E0 с экранов входа,
 * светло-серый фон и зелёный акцент логотипа для «успешных» состояний.
 */
val VidikonColorScheme = lightColorScheme(
    primary = Color(0xFF00A0E0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBFE6F7),
    onPrimaryContainer = Color(0xFF00344B),
    secondary = Color(0xFF008FC9),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3EEF9),
    onSecondaryContainer = Color(0xFF00344B),
    tertiary = Color(0xFF2E9A3D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE6F6EA),
    onTertiaryContainer = Color(0xFF1D5F28),
    background = Color(0xFFF2F2F2),
    onBackground = Color(0xFF1F1B20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F1B20),
    surfaceVariant = Color(0xFFE7EAEE),
    onSurfaceVariant = Color(0xFF43474E),
    outline = Color(0xFFD9DDE1),
)
