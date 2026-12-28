package com.harsha.buds.ui.theme

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harsha.buds.data.ThemeMode

// Buds Design System — instrument-grade color tokens
val BudsAccentDark = Color(0xFFD0F967)
val BudsAccentLight = Color(0xFF3F5E00)
val BudsSuccess = Color(0xFF7CE0B5)
val BudsSuccessLight = Color(0xFF0E6B4B)
val BudsWarning = Color(0xFFF5B942)
val BudsWarningLight = Color(0xFF8C5B00)
val BudsError = Color(0xFFFF6B6B)
val BudsErrorLight = Color(0xFFB3261E)

val LocalReducedMotion = staticCompositionLocalOf { false }

private val BudsDarkScheme = darkColorScheme(
    primary = BudsAccentDark,
    onPrimary = Color(0xFF121806),
    primaryContainer = Color(0xFF232E10),
    onPrimaryContainer = Color(0xFFDCFA8D),
    secondary = BudsSuccess,
    onSecondary = Color(0xFF072318),
    secondaryContainer = Color(0xFF132D23),
    onSecondaryContainer = Color(0xFFA4ECD0),
    tertiary = Color(0xFF9EB4C8),
    error = BudsError,
    onError = Color(0xFF2B0707),
    background = Color(0xFF0D1014),
    onBackground = Color(0xFFF1F5F0),
    surface = Color(0xFF0D1014),
    onSurface = Color(0xFFF1F5F0),
    onSurfaceVariant = Color(0xFF98A3AD),
    surfaceContainerLowest = Color(0xFF090B0E),
    surfaceContainerLow = Color(0xFF15191F),
    surfaceContainer = Color(0xFF15191F),
    surfaceContainerHigh = Color(0xFF191E24),
    surfaceContainerHighest = Color(0xFF222830),
    outline = Color(0xFF313943),
    outlineVariant = Color(0xFF222831)
)

private val BudsLightScheme = lightColorScheme(
    primary = BudsAccentLight,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3F5B0),
    onPrimaryContainer = Color(0xFF192400),
    secondary = BudsSuccessLight,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFF3E4),
    onSecondaryContainer = Color(0xFF062C1E),
    tertiary = Color(0xFF475C6E),
    error = BudsErrorLight,
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF4F5F2),
    onBackground = Color(0xFF111519),
    surface = Color(0xFFF4F5F2),
    onSurface = Color(0xFF111519),
    onSurfaceVariant = Color(0xFF535D66),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFECEFE9),
    surfaceContainerHigh = Color(0xFFE5E9E2),
    surfaceContainerHighest = Color(0xFFDADFE0),
    outline = Color(0xFFC3C9CF),
    outlineVariant = Color(0xFFDCE0E5)
)

private val BudsTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 38.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )
)

// Restrained corner radii for listening-instrument discipline
private val BudsShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

fun isSystemReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

data class BudsLabTokens(
    val chartGrid: Color,
    val chartAxis: Color,
    val seriesPrimary: Color,
    val seriesSecondary: Color,
    val seriesTertiary: Color,
    val seriesWarning: Color,
    val seriesError: Color,
    val statusSuccess: Color,
    val statusWarning: Color,
    val statusError: Color,
    val isDark: Boolean
)

val LocalBudsLabTokens = staticCompositionLocalOf {
    BudsLabTokens(
        chartGrid = Color(0xFF222831),
        chartAxis = Color(0xFF6B7785),
        seriesPrimary = BudsAccentDark,
        seriesSecondary = BudsSuccess,
        seriesTertiary = Color(0xFF7CB4E8),
        seriesWarning = BudsWarning,
        seriesError = BudsError,
        statusSuccess = BudsSuccess,
        statusWarning = BudsWarning,
        statusError = BudsError,
        isDark = true
    )
}

private val BudsTrueBlackScheme = BudsDarkScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF090B0E),
    surfaceContainer = Color(0xFF0D1014),
    surfaceContainerHigh = Color(0xFF14181E),
    surfaceContainerHighest = Color(0xFF1C2129),
    outline = Color(0xFF2A313B),
    outlineVariant = Color(0xFF1B2028)
)

@Composable
fun BudsTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    dynamicColors: Boolean = false,
    reducedMotionOverride: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK, ThemeMode.TRUE_BLACK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        themeMode == ThemeMode.TRUE_BLACK -> BudsTrueBlackScheme
        dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> BudsDarkScheme
        else -> BudsLightScheme
    }

    val labTokens = if (darkTheme) {
        BudsLabTokens(
            chartGrid = if (themeMode == ThemeMode.TRUE_BLACK) Color(0xFF1B2028) else Color(0xFF252C36),
            chartAxis = Color(0xFF7D8996),
            seriesPrimary = colorScheme.primary,
            seriesSecondary = BudsSuccess,
            seriesTertiary = Color(0xFF7CB4E8),
            seriesWarning = BudsWarning,
            seriesError = BudsError,
            statusSuccess = BudsSuccess,
            statusWarning = BudsWarning,
            statusError = BudsError,
            isDark = true
        )
    } else {
        BudsLabTokens(
            chartGrid = Color(0xFFD5DBE0),
            chartAxis = Color(0xFF535D66),
            seriesPrimary = colorScheme.primary,
            seriesSecondary = BudsSuccessLight,
            seriesTertiary = Color(0xFF1F5D99),
            seriesWarning = BudsWarningLight,
            seriesError = BudsErrorLight,
            statusSuccess = BudsSuccessLight,
            statusWarning = BudsWarningLight,
            statusError = BudsErrorLight,
            isDark = false
        )
    }

    val reducedMotion = reducedMotionOverride || isSystemReducedMotion(context)

    CompositionLocalProvider(
        LocalReducedMotion provides reducedMotion,
        LocalBudsLabTokens provides labTokens
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BudsTypography,
            shapes = BudsShapes,
            content = content
        )
    }
}
