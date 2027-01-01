package com.afkhw.study.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Палитра тёмной темы
val Bg = Color(0xFF0A0D12)
val Surface1 = Color(0xFF10151D)
val Surface2 = Color(0xFF161D28)
val Surface3 = Color(0xFF1E2735)
val PrimaryC = Color(0xFF9DB1FF)
val OnPrimaryC = Color(0xFF141B3D)
val PrimaryContainerC = Color(0xFF2A3566)
val OnPrimaryContainerC = Color(0xFFDCE2FF)
val SecondaryC = Color(0xFF6EE7C8)
val OnSecondaryC = Color(0xFF062E26)
val SecondaryContainerC = Color(0xFF123B34)
val OnSecondaryContainerC = Color(0xFFC8F7EA)
val TertiaryC = Color(0xFFFFC98B)
val TextMainC = Color(0xFFE7EBF3)
val TextMutedC = Color(0xFF9AA5B8)
val OutlineC = Color(0xFF344053)
val OutlineVariantC = Color(0xFF232C3A)
val ErrorC = Color(0xFFFF8A8A)
val ErrorContainerC = Color(0xFF45191C)
val OnErrorContainerC = Color(0xFFFFDAD6)

val Grade5 = Color(0xFF4ADE80)
val Grade4 = Color(0xFF60A5FA)
val Grade3 = Color(0xFFFBBF24)
val Grade2 = Color(0xFFF87171)

private val DarkColors = darkColorScheme(
    primary = PrimaryC,
    onPrimary = OnPrimaryC,
    primaryContainer = PrimaryContainerC,
    onPrimaryContainer = OnPrimaryContainerC,
    secondary = SecondaryC,
    onSecondary = OnSecondaryC,
    secondaryContainer = SecondaryContainerC,
    onSecondaryContainer = OnSecondaryContainerC,
    tertiary = TertiaryC,
    onTertiary = Color(0xFF3D2400),
    tertiaryContainer = Color(0xFF4A3418),
    onTertiaryContainer = Color(0xFFFFE2C2),
    background = Bg,
    onBackground = TextMainC,
    surface = Surface1,
    onSurface = TextMainC,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextMutedC,
    surfaceContainerLowest = Bg,
    surfaceContainerLow = Surface1,
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface3,
    outline = OutlineC,
    outlineVariant = OutlineVariantC,
    error = ErrorC,
    onError = Color(0xFF3A0A0A),
    errorContainer = ErrorContainerC,
    onErrorContainer = OnErrorContainerC,
    scrim = Color(0x99000000),
)

/**
 * Один «жирный» вес на всё приложение: заголовки, **жирный** в Markdown, шапки таблиц.
 * Bold (700) на некоторых шрифтах выглядит полужирным, поэтому берём ExtraBold.
 */
val StrongWeight = FontWeight.ExtraBold

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = StrongWeight, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = StrongWeight, letterSpacing = (-0.1).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = StrongWeight),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = StrongWeight),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun AfkhwTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = AppTypography, content = content)
}
