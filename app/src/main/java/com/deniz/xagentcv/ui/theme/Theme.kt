package com.deniz.xagentcv.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Light: white / very light grey background, blue bars, text and icons, maize accents.
 * Text on maize is blue; text on blue is white or maize.
 */
private val LightColors = lightColorScheme(
    primary = Color(Palette.BLUE),
    onPrimary = Color(Palette.WHITE),
    primaryContainer = Color(Palette.MAIZE),
    onPrimaryContainer = Color(Palette.BLUE),
    inversePrimary = Color(Palette.MAIZE),
    secondary = Color(Palette.LIGHT_SECONDARY),
    onSecondary = Color(Palette.WHITE),
    secondaryContainer = Color(Palette.MAIZE),
    onSecondaryContainer = Color(Palette.BLUE),
    tertiary = Color(Palette.LIGHT_MAIZE_TEXT),
    onTertiary = Color(Palette.WHITE),
    tertiaryContainer = Color(Palette.MAIZE),
    onTertiaryContainer = Color(Palette.BLUE),
    background = Color(Palette.LIGHT_BACKGROUND),
    onBackground = Color(Palette.BLUE),
    surface = Color(Palette.LIGHT_SURFACE),
    onSurface = Color(Palette.BLUE),
    surfaceVariant = Color(Palette.LIGHT_SURFACE_VARIANT),
    onSurfaceVariant = Color(Palette.LIGHT_ON_SURFACE_VARIANT),
    surfaceTint = Color(Palette.BLUE),
    inverseSurface = Color(Palette.BLUE),
    inverseOnSurface = Color(Palette.WHITE),
    error = Color(Palette.LIGHT_ERROR),
    onError = Color(Palette.WHITE),
    errorContainer = Color(Palette.LIGHT_ERROR_CONTAINER),
    onErrorContainer = Color(Palette.LIGHT_ON_ERROR_CONTAINER),
    outline = Color(Palette.LIGHT_OUTLINE),
    outlineVariant = Color(Palette.LIGHT_OUTLINE_VARIANT),
    scrim = Color(Palette.BLACK),
    surfaceBright = Color(Palette.LIGHT_SURFACE),
    surfaceDim = Color(Palette.LIGHT_SURFACE_CONTAINER_HIGHEST),
    surfaceContainerLowest = Color(Palette.LIGHT_SURFACE),
    surfaceContainerLow = Color(Palette.LIGHT_SURFACE),
    surfaceContainer = Color(Palette.LIGHT_SURFACE_CONTAINER),
    surfaceContainerHigh = Color(Palette.LIGHT_SURFACE_CONTAINER_HIGH),
    surfaceContainerHighest = Color(Palette.LIGHT_SURFACE_CONTAINER_HIGHEST),
)

/** Dark: very dark blue background, maize accents, white text. */
private val DarkColors = darkColorScheme(
    primary = Color(Palette.MAIZE),
    onPrimary = Color(Palette.BLUE),
    primaryContainer = Color(Palette.MAIZE),
    onPrimaryContainer = Color(Palette.BLUE),
    inversePrimary = Color(Palette.BLUE),
    secondary = Color(Palette.DARK_SECONDARY),
    onSecondary = Color(Palette.BLUE),
    secondaryContainer = Color(Palette.MAIZE),
    onSecondaryContainer = Color(Palette.BLUE),
    tertiary = Color(Palette.MAIZE),
    onTertiary = Color(Palette.BLUE),
    tertiaryContainer = Color(Palette.MAIZE),
    onTertiaryContainer = Color(Palette.BLUE),
    background = Color(Palette.DARK_BACKGROUND),
    onBackground = Color(Palette.DARK_ON_SURFACE),
    surface = Color(Palette.DARK_SURFACE),
    onSurface = Color(Palette.DARK_ON_SURFACE),
    surfaceVariant = Color(Palette.DARK_SURFACE_VARIANT),
    onSurfaceVariant = Color(Palette.DARK_ON_SURFACE_VARIANT),
    surfaceTint = Color(Palette.MAIZE),
    inverseSurface = Color(Palette.WHITE),
    inverseOnSurface = Color(Palette.BLUE),
    error = Color(Palette.DARK_ERROR),
    onError = Color(Palette.DARK_ON_ERROR),
    errorContainer = Color(Palette.DARK_ERROR_CONTAINER),
    onErrorContainer = Color(Palette.DARK_ON_ERROR_CONTAINER),
    outline = Color(Palette.DARK_OUTLINE),
    outlineVariant = Color(Palette.DARK_OUTLINE_VARIANT),
    scrim = Color(Palette.BLACK),
    surfaceBright = Color(Palette.DARK_SURFACE_VARIANT),
    surfaceDim = Color(Palette.DARK_BACKGROUND),
    surfaceContainerLowest = Color(Palette.DARK_BACKGROUND),
    surfaceContainerLow = Color(Palette.DARK_SURFACE_CONTAINER_LOW),
    surfaceContainer = Color(Palette.DARK_SURFACE_CONTAINER),
    surfaceContainerHigh = Color(Palette.DARK_SURFACE_CONTAINER_HIGH),
    surfaceContainerHighest = Color(Palette.DARK_SURFACE_VARIANT),
)

/** One corner radius family for the whole app: cards 16 dp, small parts 12 dp. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** Common spacing, so screens do not invent their own numbers. */
object Spacing {
    val screen = 16.dp
    val card = 16.dp
    val section = 16.dp
    val item = 12.dp
    val small = 8.dp
    val tiny = 4.dp
}

/** The app theme. Follows the system light / dark setting. */
@Composable
fun XAgentTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalXAgentColors provides if (darkTheme) DarkXAgentColors else LightXAgentColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = AppShapes,
            content = content,
        )
    }
}

/** Shortcut: `XAgentTheme.colors.overlayBox`. */
object XAgentTheme {
    val colors: XAgentColors
        @Composable get() = LocalXAgentColors.current
}
