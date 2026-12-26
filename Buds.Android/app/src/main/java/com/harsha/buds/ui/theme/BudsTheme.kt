package com.harsha.buds.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Grounded in Buds logo.png (obsidian slate squircle + electric acid-lime earbuds)
// Token roles follow Material Design 3 Expressive (hamen/material-3-skill).
val BudsLime = Color(0xFFD0F967)
val BudsLimeDeep = Color(0xFF4A6600)
val BudsMint = Color(0xFF7CE0B5)
val BudsCoral = Color(0xFFFF6B6B)
val BudsAmber = Color(0xFFFFC857)

private val BudsDarkScheme = darkColorScheme(
    primary = BudsLime,
    onPrimary = Color(0xFF141908),
    primaryContainer = Color(0xFF283412),
    onPrimaryContainer = Color(0xFFDCFA8D),
    secondary = BudsMint,
    onSecondary = Color(0xFF0A241A),
    secondaryContainer = Color(0xFF17352A),
    onSecondaryContainer = Color(0xFFA7F0CE),
    tertiary = Color(0xFFAFC8FF),
    error = BudsCoral,
    onError = Color(0xFF2D0606),
    background = Color(0xFF0F1317),
    onBackground = Color(0xFFF1F5F0),
    surface = Color(0xFF0F1317),
    onSurface = Color(0xFFF1F5F0),
    onSurfaceVariant = Color(0xFF96A49E),
    surfaceContainerLowest = Color(0xFF0B0E12),
    surfaceContainerLow = Color(0xFF151A20),
    surfaceContainer = Color(0xFF1A2128),
    surfaceContainerHigh = Color(0xFF222A33),
    surfaceContainerHighest = Color(0xFF2C3540),
    outline = Color(0xFF39444F),
    outlineVariant = Color(0xFF252E37)
)

private val BudsLightScheme = lightColorScheme(
    primary = BudsLimeDeep,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = BudsLime,
    onPrimaryContainer = Color(0xFF141908),
    secondary = Color(0xFF1B7A58),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC5F2DF),
    onSecondaryContainer = Color(0xFF062C1E),
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF3F5F1),
    onBackground = Color(0xFF161B18),
    surface = Color(0xFFF3F5F1),
    onSurface = Color(0xFF161B18),
    onSurfaceVariant = Color(0xFF56635D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEAEEE8),
    surfaceContainerHigh = Color(0xFFE1E6DF),
    surfaceContainerHighest = Color(0xFFD7DDD5),
    outline = Color(0xFFB7C1B8),
    outlineVariant = Color(0xFFDCE2DB)
)

private val BudsTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold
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
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp
    )
)

private val BudsShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BudsTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) BudsDarkScheme else BudsLightScheme,
        typography = BudsTypography,
        shapes = BudsShapes,
        content = content
    )
}
