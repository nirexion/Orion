package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OrionDarkColorScheme = darkColorScheme(
    primary = OrionPrimaryCyan,
    onPrimary = Color(0xFF031421),
    primaryContainer = Color(0xFF102A42),
    onPrimaryContainer = OrionPrimaryCyan,
    secondary = OrionSecondaryViolet,
    onSecondary = Color(0xFF0A0A26),
    secondaryContainer = Color(0xFF1C1F44),
    onSecondaryContainer = Color(0xFFD2D4FF),
    tertiary = OrionStatusVerified,
    onTertiary = Color(0xFF032117),
    background = OrionBackground,
    onBackground = OrionTextPrimary,
    surface = OrionSecondaryBackground,
    onSurface = OrionTextPrimary,
    surfaceVariant = OrionElevatedSurface,
    onSurfaceVariant = OrionTextSecondary,
    outline = OrionGlassBorder,
    outlineVariant = Color(0x18A0CDFF),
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
