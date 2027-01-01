package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class BayanExtendedColors(
    val glassSurface: Color,
    val glassBorder: Color,
    val mutedText: Color,
    val accentBlue: Color,
    val accentEmber: Color,
    val pillBackground: Color,
    val isDark: Boolean
)

val LocalBayanColors = staticCompositionLocalOf {
    BayanExtendedColors(
        glassSurface = DarkSurface,
        glassBorder = DarkBorder,
        mutedText = DarkMuted,
        accentBlue = AccentOnDark,
        accentEmber = AccentOnDark,
        pillBackground = DarkSurfaceVariant,
        isDark = true
    )
}

private val BayanDarkColorScheme = darkColorScheme(
    primary = AccentOnDark,
    onPrimary = Color.White,
    primaryContainer = AccentOnDark.copy(alpha = 0.22f),
    onPrimaryContainer = AccentLight,
    secondary = AccentOnDark,
    onSecondary = Color.White,
    secondaryContainer = AccentOnDark.copy(alpha = 0.22f),
    onSecondaryContainer = AccentLight,
    tertiary = AccentOnDark,
    background = DarkBackground,
    onBackground = DarkForeground,
    surface = DarkSurface,
    onSurface = DarkForeground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkMuted,
    outline = DarkBorder,
    error = AlertRed,
    onError = Color.White
)

private val BayanLightColorScheme = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = Accent.copy(alpha = 0.10f),
    onPrimaryContainer = Accent,
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Accent.copy(alpha = 0.10f),
    onSecondaryContainer = Accent,
    tertiary = Accent,
    background = LightBackground,
    onBackground = LightForeground,
    surface = LightSurface,
    onSurface = LightForeground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightMuted,
    outline = LightBorder,
    error = AlertRed,
    onError = Color.White
)

@Composable
fun BayanTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) BayanDarkColorScheme else BayanLightColorScheme
    val extendedColors = if (darkTheme) {
        BayanExtendedColors(
            glassSurface = DarkSurface,
            glassBorder = DarkBorder,
            mutedText = DarkMuted,
            accentBlue = AccentOnDark,
            accentEmber = AccentOnDark,
            pillBackground = DarkSurfaceVariant,
            isDark = true
        )
    } else {
        BayanExtendedColors(
            glassSurface = LightSurface,
            glassBorder = LightBorder,
            mutedText = LightMuted,
            accentBlue = Accent,
            accentEmber = Accent,
            pillBackground = LightSurfaceVariant,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalBayanColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BayanTypography,
            content = content
        )
    }
}

/** The top and bottom bars stay dark grey in both themes, so their content uses light colours. */
@Composable
fun BayanBarTheme(content: @Composable () -> Unit) {
    val colors = BayanExtendedColors(
        glassSurface = BarBackground,
        glassBorder = BarBorder,
        mutedText = BarMuted,
        accentBlue = AccentLight,
        accentEmber = AccentLight,
        pillBackground = BarPill,
        isDark = true
    )
    val scheme = BayanDarkColorScheme.copy(
        background = BarBackground,
        onBackground = DarkForeground,
        surface = BarBackground,
        surfaceVariant = BarPill,
        onSurfaceVariant = BarMuted,
        outline = BarBorder
    )
    CompositionLocalProvider(LocalBayanColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = BayanTypography, content = content)
    }
}
