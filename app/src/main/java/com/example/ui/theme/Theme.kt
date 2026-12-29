package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class OrionNeoColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val raisedTop: Color,
    val raisedBottom: Color,
    val lightShadow: Color,
    val darkShadow: Color,
    val insetBg: Color,
    val insetTop: Color,
    val insetBottom: Color,
    val rimLight: Color,
    val rimDark: Color,
    val grooveDark: Color,
    val grooveLight: Color,
    val primaryFill: Color,
    val primaryFillBottom: Color,
    val onPrimaryFill: Color,
    val accent: Color,
    val accentGlow: Color,
)

val OrionDarkNeoColors = OrionNeoColors(
    isDark = true,
    canvas = OrionNeoDarkCanvas,
    surface = OrionNeoDarkSurface,
    raisedTop = OrionNeoDarkRaisedTop,
    raisedBottom = OrionNeoDarkRaisedBottom,
    lightShadow = OrionNeoDarkLightShadow,
    darkShadow = OrionNeoDarkDarkShadow,
    insetBg = OrionNeoDarkInsetBg,
    insetTop = OrionNeoDarkInsetTop,
    insetBottom = OrionNeoDarkInsetBottom,
    rimLight = Color(0x22FFFFFF),
    rimDark = Color(0x47000000),
    grooveDark = Color(0x66000000),
    grooveLight = Color(0x18FFFFFF),
    primaryFill = Color(0xFF38BDF8),
    primaryFillBottom = Color(0xFF0EA5E9),
    onPrimaryFill = Color(0xFF071320),
    accent = OrionNeoDarkAccent,
    accentGlow = Color(0x4438BDF8),
)

val OrionLightNeoColors = OrionNeoColors(
    isDark = false,
    canvas = OrionNeoLightCanvas,
    surface = OrionNeoLightSurface,
    raisedTop = OrionNeoLightRaisedTop,
    raisedBottom = OrionNeoLightRaisedBottom,
    lightShadow = OrionNeoLightLightShadow,
    darkShadow = OrionNeoLightDarkShadow,
    insetBg = OrionNeoLightInsetBg,
    insetTop = OrionNeoLightInsetTop,
    insetBottom = OrionNeoLightInsetBottom,
    rimLight = Color(0xE0FFFFFF),
    rimDark = Color(0x288494AD),
    grooveDark = Color(0x368896AE),
    grooveLight = Color(0xDDFFFFFF),
    primaryFill = Color(0xFF0284C7),
    primaryFillBottom = Color(0xFF0369A1),
    onPrimaryFill = Color(0xFFFFFFFF),
    accent = OrionNeoLightAccent,
    accentGlow = Color(0x330284C7),
)

val LocalOrionIsDark = staticCompositionLocalOf { true }
val LocalOrionNeoColors = staticCompositionLocalOf { OrionDarkNeoColors }

private val OrionDarkColorScheme = darkColorScheme(
    primary = OrionNeoDarkAccent,
    onPrimary = Color(0xFF071320),
    primaryContainer = Color(0xFF1A283A),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = OrionNeoDarkInsetBg,
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = OrionStatusVerified,
    onTertiary = Color(0xFF042F1E),
    background = OrionNeoDarkCanvas,
    onBackground = OrionTextPrimary,
    surface = OrionNeoDarkSurface,
    onSurface = OrionTextPrimary,
    surfaceVariant = OrionNeoDarkInsetBg,
    onSurfaceVariant = OrionTextSecondary,
    outline = Color(0x22FFFFFF),
    outlineVariant = Color(0x14FFFFFF),
    error = OrionStatusError,
    onError = Color.White
)

private val OrionLightColorScheme = lightColorScheme(
    primary = OrionNeoLightAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEFB),
    onPrimaryContainer = Color(0xFF082F49),
    secondary = Color(0xFF546178),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8E0EC),
    onSecondaryContainer = Color(0xFF141B29),
    tertiary = OrionStatusVerifiedLight,
    onTertiary = Color.White,
    background = OrionNeoLightCanvas,
    onBackground = OrionLightTextPrimary,
    surface = OrionNeoLightSurface,
    onSurface = OrionLightTextPrimary,
    surfaceVariant = OrionNeoLightInsetBg,
    onSurfaceVariant = OrionLightTextSecondary,
    outline = Color(0x20141B29),
    outlineVariant = Color(0x14141B29),
    error = OrionStatusErrorLight,
    onError = Color.White
)

private val OrionShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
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
    val neoColors = if (useDark) OrionDarkNeoColors else OrionLightNeoColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }
    CompositionLocalProvider(
        LocalOrionIsDark provides useDark,
        LocalOrionNeoColors provides neoColors
    ) {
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
