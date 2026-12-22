package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalOrionIsDark = staticCompositionLocalOf { true }

private val OrionDarkColorScheme = darkColorScheme(
    primary = OrionElectricBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF162A58),
    onPrimaryContainer = OrionPrimaryCyan,
    secondary = OrionSecondaryViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF241B4B),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = OrionStatusVerified,
    onTertiary = Color(0xFF022C22),
    background = OrionBackground,
    onBackground = OrionTextPrimary,
    surface = OrionSecondaryBackground,
    onSurface = OrionTextPrimary,
    surfaceVariant = OrionElevatedSurface,
    onSurfaceVariant = OrionTextSecondary,
    outline = OrionGlassBorder,
    outlineVariant = Color(0x2260A5FA),
    error = OrionStatusError,
    onError = Color.White
)

private val OrionLightColorScheme = lightColorScheme(
    primary = OrionLightPrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF6D28D9),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF4C1D95),
    tertiary = OrionStatusVerifiedLight,
    onTertiary = Color.White,
    background = OrionLightBackground,
    onBackground = OrionLightTextPrimary,
    surface = OrionLightSecondaryBackground,
    onSurface = OrionLightTextPrimary,
    surfaceVariant = OrionLightElevatedSurface,
    onSurfaceVariant = OrionLightTextSecondary,
    outline = OrionLightBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = OrionStatusErrorLight,
    onError = Color.White
)

private val OrionShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun OrionTheme(
    themeMode: String = "DARK",
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode.uppercase().trim()) {
        "LIGHT" -> false
        "SYSTEM" -> isSystemInDarkTheme()
        else -> true
    }
    val scheme = if (useDark) OrionDarkColorScheme else OrionLightColorScheme
    CompositionLocalProvider(LocalOrionIsDark provides useDark) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography,
            shapes = OrionShapes,
            content = content
        )
    }
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    OrionTheme(
        themeMode = if (darkTheme) "DARK" else "LIGHT",
        content = content
    )
}
