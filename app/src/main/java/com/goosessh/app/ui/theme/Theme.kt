package com.goosessh.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BrandYellow = Color(0xFFFFE24C)
val BrandYellowDeep = Color(0xFFF0D235)
val BrandYellowSoft = Color(0xFFFFEE96)
val BrandInk = Color(0xFF073642)
val BrandSlate = Color(0xFF586E75)
val BrandMist = Color(0xFFBCCACF)

private val LightColors = lightColorScheme(
    primary = Color(0xFF6B5C00),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = BrandYellow,
    onPrimaryContainer = BrandInk,
    secondary = BrandSlate,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE8EC),
    onSecondaryContainer = Color(0xFF0E252B),
    tertiary = Color(0xFF006A61),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F9F8),
    onBackground = Color(0xFF111D20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111D20),
    surfaceVariant = Color(0xFFE4ECEF),
    onSurfaceVariant = Color(0xFF3E4E53),
    outline = Color(0xFF6F8086),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = BrandYellow,
    onPrimary = Color(0xFF231B00),
    primaryContainer = Color(0xFF5B4C00),
    onPrimaryContainer = BrandYellowSoft,
    secondary = BrandMist,
    onSecondary = Color(0xFF203236),
    secondaryContainer = Color(0xFF2A3F45),
    onSecondaryContainer = Color(0xFFD6E7EC),
    tertiary = Color(0xFF7FD8CC),
    onTertiary = Color(0xFF003732),
    background = Color(0xFF081418),
    onBackground = Color(0xFFE7F0F2),
    surface = Color(0xFF0E1D22),
    onSurface = Color(0xFFE7F0F2),
    surfaceVariant = Color(0xFF1B2C32),
    onSurfaceVariant = Color(0xFFBCCAD0),
    outline = Color(0xFF86989F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun GooseTheme(
    themeMode: Int,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content,
    )
}
