package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OrionDarkColorScheme = darkColorScheme(
    primary = OrionElectricBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF152854),
    onPrimaryContainer = OrionPrimaryCyan,
    secondary = OrionSecondaryViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1A2044),
    onSecondaryContainer = Color(0xFFD2D8FF),
    tertiary = OrionStatusVerified,
    onTertiary = Color(0xFF032117),
    background = OrionBackground,
    onBackground = OrionTextPrimary,
    surface = OrionSecondaryBackground,
    onSurface = OrionTextPrimary,
    surfaceVariant = OrionElevatedSurface,
    onSurfaceVariant = OrionTextSecondary,
    outline = OrionGlassBorder,
    outlineVariant = Color(0x149CB8FF),
    error = OrionStatusError,
    onError = Color.White
)

private val OrionLightColorScheme = lightColorScheme(
    primary = OrionLightPrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE6FF),
    onPrimaryContainer = Color(0xFF0F2666),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E7FF),
    onSecondaryContainer = Color(0xFF1E1B5E),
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
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography,
        content = content
    )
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
