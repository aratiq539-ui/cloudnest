package com.example.cloudnest.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Accent(
    val key: String,
    val light: Color,
    val lightContainer: Color,
    val onLightContainer: Color,
    val dark: Color,
    val darkContainer: Color,
    val onDarkContainer: Color,
    val second: Color,
) {
    TEAL("teal", Color(0xFF0F766E), Color(0xFFCDF5EF), Color(0xFF00302D), Color(0xFF2DD4BF), Color(0xFF0F4F4A), Color(0xFFCCFBF1), Color(0xFF06B6D4)),
    BLUE("blue", Color(0xFF1D4ED8), Color(0xFFDBE7FF), Color(0xFF0B1F5C), Color(0xFF7AA2FF), Color(0xFF1B3A8A), Color(0xFFDCE7FF), Color(0xFF6366F1)),
    VIOLET("violet", Color(0xFF6D28D9), Color(0xFFEADDFF), Color(0xFF2A0A5E), Color(0xFFB794F6), Color(0xFF4C1D95), Color(0xFFEDE4FF), Color(0xFFEC4899)),
    ORANGE("orange", Color(0xFFC2410C), Color(0xFFFFE0CC), Color(0xFF4A1500), Color(0xFFFB923C), Color(0xFF7C2D12), Color(0xFFFFE8D6), Color(0xFFF59E0B)),
    PINK("pink", Color(0xFFBE185D), Color(0xFFFFD9E8), Color(0xFF4A0A24), Color(0xFFF472B6), Color(0xFF831843), Color(0xFFFFE0EE), Color(0xFF8B5CF6));

    companion object {
        fun fromKey(key: String): Accent = entries.firstOrNull { it.key == key } ?: TEAL
    }
}

private val LightBase = lightColorScheme(
    onPrimary = Color.White,
    secondary = Color(0xFF0369A1),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6ECFA),
    onSecondaryContainer = Color(0xFF042F49),
    tertiary = Color(0xFFB45309),
    background = Color(0xFFF3F6FA),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF3F6FA),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEEF2F7),
    surfaceContainerHighest = Color.White,
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFD8E0EA),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkBase = darkColorScheme(
    onPrimary = Color(0xFF04100F),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF16324A),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFFFBBF24),
    background = Color(0xFF0A0F1C),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0A0F1C),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF1B2740),
    onSurfaceVariant = Color(0xFFA3B3CC),
    surfaceContainerLowest = Color(0xFF070B15),
    surfaceContainerLow = Color(0xFF0E1526),
    surfaceContainer = Color(0xFF121B30),
    surfaceContainerHigh = Color(0xFF17223A),
    surfaceContainerHighest = Color(0xFF1B2742),
    outline = Color(0xFF3A4C6D),
    outlineVariant = Color(0xFF253350),
    error = Color(0xFFF87171),
    onError = Color(0xFF3B0A0A),
    errorContainer = Color(0xFF4A1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
)

private fun lightScheme(a: Accent): ColorScheme = LightBase.copy(
    primary = a.light,
    primaryContainer = a.lightContainer,
    onPrimaryContainer = a.onLightContainer,
)

private fun darkScheme(a: Accent, amoled: Boolean): ColorScheme {
    val base = DarkBase.copy(
        primary = a.dark,
        primaryContainer = a.darkContainer,
        onPrimaryContainer = a.onDarkContainer,
    )
    return if (!amoled) {
        base
    } else {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF0E0E10),
            surfaceContainerHigh = Color(0xFF151517),
            surfaceContainerHighest = Color(0xFF1A1A1D),
            surfaceVariant = Color(0xFF1C1C1F),
            outlineVariant = Color(0xFF26262A),
        )
    }
}

/** The second colour of the chosen accent, used for gradients. */
val LocalAccentSecond = staticCompositionLocalOf { Color(0xFF06B6D4) }

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelSmall = TextStyle(fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CloudNestTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: Accent = Accent.TEAL,
    amoled: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAccentSecond provides accent.second) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme(accent, amoled) else lightScheme(accent),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
