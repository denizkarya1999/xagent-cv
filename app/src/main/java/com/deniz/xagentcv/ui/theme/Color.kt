package com.deniz.xagentcv.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Every color of the app, as ARGB numbers. This file is the ONLY place in the Kotlin code where a
 * color is written as a number (res/values/colors.xml holds the few the launcher icon and the
 * window background need). Screens take colors from the theme, never from here directly.
 *
 * Maize and blue: #FFCB05 and #00274C. `ContrastTest` checks every text/background pair used
 * below against WCAG AA (4.5:1).
 */
object Palette {
    const val BLUE = 0xFF00274C
    const val MAIZE = 0xFFFFCB05
    const val WHITE = 0xFFFFFFFF
    const val BLACK = 0xFF000000

    // Light theme: white and very light grey, blue text and bars, maize accents.
    const val LIGHT_BACKGROUND = 0xFFF7F8FA
    const val LIGHT_SURFACE = 0xFFFFFFFF
    const val LIGHT_SURFACE_CONTAINER = 0xFFF1F3F7
    const val LIGHT_SURFACE_CONTAINER_HIGH = 0xFFEBEEF3
    const val LIGHT_SURFACE_CONTAINER_HIGHEST = 0xFFE4E8EF
    const val LIGHT_SURFACE_VARIANT = 0xFFE8ECF2
    const val LIGHT_ON_SURFACE_VARIANT = 0xFF41505F
    const val LIGHT_OUTLINE = 0xFF6C7A89
    const val LIGHT_OUTLINE_VARIANT = 0xFFC8D0DA
    const val LIGHT_SECONDARY = 0xFF1F4E79
    const val LIGHT_MAIZE_TEXT = 0xFF6B5300
    const val LIGHT_ERROR = 0xFFB3261E
    const val LIGHT_ERROR_CONTAINER = 0xFFF9DEDC
    const val LIGHT_ON_ERROR_CONTAINER = 0xFF410E0B

    // Dark theme: very dark blue (close to black for OLED), maize accents, white text.
    const val DARK_BACKGROUND = 0xFF00060F
    const val DARK_SURFACE = 0xFF000B1A
    const val DARK_SURFACE_CONTAINER_LOW = 0xFF00152B
    const val DARK_SURFACE_CONTAINER = 0xFF001A35
    const val DARK_SURFACE_CONTAINER_HIGH = 0xFF001E3C
    const val DARK_SURFACE_VARIANT = 0xFF11263F
    const val DARK_ON_SURFACE = 0xFFFFFFFF
    const val DARK_ON_SURFACE_VARIANT = 0xFFC5D0DE
    const val DARK_OUTLINE = 0xFF8A9AAE
    const val DARK_OUTLINE_VARIANT = 0xFF2B3F57
    const val DARK_SECONDARY = 0xFFA9C7E8
    const val DARK_ERROR = 0xFFFFB4AB
    const val DARK_ON_ERROR = 0xFF690005
    const val DARK_ERROR_CONTAINER = 0xFF93000A
    const val DARK_ON_ERROR_CONTAINER = 0xFFFFDAD6

    // Shared: the STOP / reflex state.
    const val ALERT_RED = 0xFFC62828
    const val ALERT_RED_BRIGHT = 0xFFFF5449
}

val UmBlue = Color(Palette.BLUE)
val UmMaize = Color(Palette.MAIZE)

/** Colors that Material's color scheme has no role for: the detection overlay, the alert state, the top bar. */
@Immutable
data class XAgentColors(
    val topBar: Color,
    val topBarContent: Color,
    val topBarAccent: Color,
    /** Box outline and label chip of a normal detection. */
    val overlayBox: Color,
    val overlayChip: Color,
    val overlayChipText: Color,
    /** Box outline and label chip while the STOP / reflex state is active. */
    val alertBox: Color,
    val alertChip: Color,
    val alertChipText: Color,
    /** Action badge: normal and alert. */
    val actionBadge: Color,
    val actionBadgeText: Color,
    val alertBadge: Color,
    val alertBadgeText: Color,
    /** Behind the camera preview and behind images that do not fill the frame. */
    val previewBackground: Color,
    val previewContent: Color,
    /** Text that warns without being an error (token budget "may overflow"). */
    val warningText: Color,
)

val LightXAgentColors = XAgentColors(
    topBar = Color(Palette.BLUE),
    topBarContent = Color(Palette.WHITE),
    topBarAccent = Color(Palette.MAIZE),
    overlayBox = Color(Palette.MAIZE),
    overlayChip = Color(Palette.BLUE),
    overlayChipText = Color(Palette.WHITE),
    alertBox = Color(Palette.ALERT_RED_BRIGHT),
    alertChip = Color(Palette.ALERT_RED),
    alertChipText = Color(Palette.WHITE),
    actionBadge = Color(Palette.MAIZE),
    actionBadgeText = Color(Palette.BLUE),
    alertBadge = Color(Palette.ALERT_RED),
    alertBadgeText = Color(Palette.WHITE),
    previewBackground = Color(Palette.BLUE),
    previewContent = Color(Palette.WHITE),
    warningText = Color(Palette.LIGHT_MAIZE_TEXT),
)

val DarkXAgentColors = LightXAgentColors.copy(
    topBar = Color(Palette.DARK_SURFACE_CONTAINER_LOW),
    topBarContent = Color(Palette.WHITE),
    topBarAccent = Color(Palette.MAIZE),
    previewBackground = Color(Palette.DARK_SURFACE_CONTAINER_LOW),
    previewContent = Color(Palette.WHITE),
    warningText = Color(Palette.MAIZE),
)

val LocalXAgentColors = staticCompositionLocalOf { LightXAgentColors }
