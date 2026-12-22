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
    primary = Color(0xFFF4F5F7),
    onPrimary = Color(0xFF0A0B0E),
    primaryContainer = Color(0xFF1E2129),
    onPrimaryContainer = Color(0xFFF4F5F7),
    secondary = Color(0xFFA0A8B8),
    onSecondary = Color(0xFF0A0B0E),
    secondaryContainer = Color(0xFF181B22),
    onSecondaryContainer = Color(0xFFD7DCE6),
    tertiary = OrionStatusVerified,
    onTertiary = Color(0xFF052E16),
    background = OrionBackground,
    onBackground = OrionTextPrimary,
    surface = OrionSecondaryBackground,
    onSurface = OrionTextPrimary,
    surfaceVariant = OrionElevatedSurface,
    onSurfaceVariant = OrionTextSecondary,
    outline = OrionGlassBorder,
    outlineVariant = Color(0x14FFFFFF),
    error = OrionStatusError,
    onError = Color.White
)

private val OrionLightColorScheme = lightColorScheme(
    primary = Color(0xFF0D0F14),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7EAF0),
    onPrimaryContainer = Color(0xFF0D0F14),
    secondary = Color(0xFF5A6270),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECEEF2),
    onSecondaryContainer = Color(0xFF1F242E),
    tertiary = OrionStatusVerifiedLight,
    onTertiary = Color.White,
    background = OrionLightBackground,
    onBackground = OrionLightTextPrimary,
    surface = OrionLightSecondaryBackground,
    onSurface = OrionLightTextPrimary,
    surfaceVariant = OrionLightElevatedSurface,
    onSurfaceVariant = OrionLightTextSecondary,
    outline = OrionLightBorder,
    outlineVariant = Color(0x120F172A),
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
