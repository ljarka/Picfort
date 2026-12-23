package com.github.ljarka.picfort.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

val DarkColorScheme = darkColorScheme(
    primary = NavyDark,
    onPrimary = OnNavyDark,
    primaryContainer = NavyContainerDark,
    onPrimaryContainer = OnNavyContainerDark,
    inversePrimary = NavyLight,
    secondary = SkyDark,
    onSecondary = OnSkyDark,
    secondaryContainer = SkyContainerDark,
    onSecondaryContainer = OnSkyContainerDark,
    tertiary = CoralDark,
    onTertiary = OnCoralDark,
    tertiaryContainer = CoralContainerDark,
    onTertiaryContainer = OnCoralContainerDark,
    background = NightBackground,
    onBackground = OnNight,
    surface = NightBackground,
    onSurface = OnNight,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = OnNightVariant,
    surfaceTint = NavyDark,
    inverseSurface = OnNight,
    inverseOnSurface = NightContainer,
    outline = NightOutline,
    outlineVariant = NightOutlineVariant,
    surfaceBright = NightBright,
    surfaceDim = NightBackground,
    surfaceContainerLowest = NightContainerLowest,
    surfaceContainerLow = NightContainerLow,
    surfaceContainer = NightContainer,
    surfaceContainerHigh = NightContainerHigh,
    surfaceContainerHighest = NightContainerHighest,
)

val LightColorScheme = lightColorScheme(
    primary = NavyLight,
    onPrimary = OnNavyLight,
    primaryContainer = NavyContainerLight,
    onPrimaryContainer = OnNavyContainerLight,
    inversePrimary = NavyDark,
    secondary = SkyLight,
    onSecondary = OnSkyLight,
    secondaryContainer = SkyContainerLight,
    onSecondaryContainer = OnSkyContainerLight,
    tertiary = CoralLight,
    onTertiary = OnCoralLight,
    tertiaryContainer = CoralContainerLight,
    onTertiaryContainer = OnCoralContainerLight,
    background = CreamBackground,
    onBackground = OnCream,
    surface = CreamBackground,
    onSurface = OnCream,
    surfaceVariant = CreamSurfaceVariant,
    onSurfaceVariant = OnCreamVariant,
    surfaceTint = NavyLight,
    inverseSurface = OnCream,
    inverseOnSurface = CreamContainer,
    outline = CreamOutline,
    outlineVariant = CreamOutlineVariant,
    surfaceBright = CreamBackground,
    surfaceDim = CreamDim,
    surfaceContainerLowest = CreamContainerLowest,
    surfaceContainerLow = CreamContainerLow,
    surfaceContainer = CreamContainer,
    surfaceContainerHigh = CreamContainerHigh,
    surfaceContainerHighest = CreamContainerHighest,
)

/**
 * Picfort's palette (from the app icon) everywhere by default. [dynamicColor] switches to
 * Material You wallpaper colors on Android 12+ (Settings → Appearance).
 */
@Composable
fun PicfortTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val wallpaper = if (dynamicColor) wallpaperColorScheme(darkTheme) else null

    CompositionLocalProvider(LocalBrandDark provides if (wallpaper != null) null else darkTheme) {
        MaterialTheme(
            colorScheme = wallpaper ?: if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = Typography,
            content = content,
        )
    }
}

/** The phone's Material You colors, or null where there are none (before Android 12, on iOS). */
@Composable
internal expect fun wallpaperColorScheme(dark: Boolean): ColorScheme?
