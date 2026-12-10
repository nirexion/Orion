package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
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

@Composable
fun OrionTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = OrionDarkColorScheme,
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
    OrionTheme(content = content)
}
