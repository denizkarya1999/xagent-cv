package com.deniz.xagentcv

import com.deniz.xagentcv.ui.theme.Palette
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WCAG 2.x contrast check of every text / background pair the theme uses.
 * Normal text needs at least 4.5:1 (level AA). Lines and icons that are not text need 3:1.
 */
class ContrastTest {
    private fun channel(value: Long): Double {
        val c = value / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(argb: Long): Double =
        0.2126 * channel((argb shr 16) and 0xFF) + 0.7152 * channel((argb shr 8) and 0xFF) + 0.0722 * channel(argb and 0xFF)

    private fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun assertText(name: String, foreground: Long, background: Long, minimum: Double = 4.5) {
        val ratio = contrast(foreground, background)
        println(String.format("%-58s %5.2f:1", name, ratio))
        assertTrue("$name is ${"%.2f".format(ratio)}:1, needs $minimum:1", ratio >= minimum)
    }

    @Test
    fun brandColorsAreTheOfficialValues() {
        assertEquals(0xFF00274C, Palette.BLUE)
        assertEquals(0xFFFFCB05, Palette.MAIZE)
    }

    @Test
    fun formulaMatchesKnownValues() {
        assertEquals(21.0, contrast(Palette.WHITE, Palette.BLACK), 0.01)
        assertEquals(1.0, contrast(Palette.MAIZE, Palette.MAIZE), 0.0001)
    }

    @Test
    fun lightThemeTextPairs() {
        assertText("light: blue text on background", Palette.BLUE, Palette.LIGHT_BACKGROUND)
        assertText("light: blue text on surface (cards)", Palette.BLUE, Palette.LIGHT_SURFACE)
        assertText("light: blue text on surface container", Palette.BLUE, Palette.LIGHT_SURFACE_CONTAINER)
        assertText("light: blue text on highest container", Palette.BLUE, Palette.LIGHT_SURFACE_CONTAINER_HIGHEST)
        assertText("light: white text on blue (top bar, buttons)", Palette.WHITE, Palette.BLUE)
        assertText("light: maize on blue (top bar accent)", Palette.MAIZE, Palette.BLUE)
        assertText("light: blue text on maize (accents, selected)", Palette.BLUE, Palette.MAIZE)
        assertText("light: secondary text on surface", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_SURFACE)
        assertText("light: secondary text on background", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_BACKGROUND)
        assertText("light: secondary text on surface variant", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_SURFACE_VARIANT)
        assertText("light: secondary text on surface container", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_SURFACE_CONTAINER)
        assertText("light: secondary blue on surface", Palette.LIGHT_SECONDARY, Palette.LIGHT_SURFACE)
        assertText("light: warning text on surface", Palette.LIGHT_MAIZE_TEXT, Palette.LIGHT_SURFACE)
        assertText("light: warning text on background", Palette.LIGHT_MAIZE_TEXT, Palette.LIGHT_BACKGROUND)
        assertText("light: error text on surface", Palette.LIGHT_ERROR, Palette.LIGHT_SURFACE)
        assertText("light: error text on background", Palette.LIGHT_ERROR, Palette.LIGHT_BACKGROUND)
        assertText("light: white text on error", Palette.WHITE, Palette.LIGHT_ERROR)
        assertText("light: text on error container", Palette.LIGHT_ON_ERROR_CONTAINER, Palette.LIGHT_ERROR_CONTAINER)
    }

    @Test
    fun darkThemeTextPairs() {
        assertText("dark: white text on background", Palette.DARK_ON_SURFACE, Palette.DARK_BACKGROUND)
        assertText("dark: white text on surface", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE)
        assertText("dark: white text on cards", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("dark: white text on surface container", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE_CONTAINER)
        assertText("dark: white text on high container", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE_CONTAINER_HIGH)
        assertText("dark: white text on surface variant", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE_VARIANT)
        assertText("dark: maize on background", Palette.MAIZE, Palette.DARK_BACKGROUND)
        assertText("dark: maize on cards", Palette.MAIZE, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("dark: maize on surface variant", Palette.MAIZE, Palette.DARK_SURFACE_VARIANT)
        assertText("dark: blue text on maize (buttons, selected)", Palette.BLUE, Palette.MAIZE)
        assertText("dark: secondary text on background", Palette.DARK_ON_SURFACE_VARIANT, Palette.DARK_BACKGROUND)
        assertText("dark: secondary text on cards", Palette.DARK_ON_SURFACE_VARIANT, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("dark: secondary text on surface variant", Palette.DARK_ON_SURFACE_VARIANT, Palette.DARK_SURFACE_VARIANT)
        assertText("dark: secondary blue on cards", Palette.DARK_SECONDARY, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("dark: error text on background", Palette.DARK_ERROR, Palette.DARK_BACKGROUND)
        assertText("dark: error text on cards", Palette.DARK_ERROR, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("dark: text on error", Palette.DARK_ON_ERROR, Palette.DARK_ERROR)
        assertText("dark: text on error container", Palette.DARK_ON_ERROR_CONTAINER, Palette.DARK_ERROR_CONTAINER)
    }

    @Test
    fun overlayAndAlertPairs() {
        assertText("overlay: white label on blue chip", Palette.WHITE, Palette.BLUE)
        assertText("alert: white label on red chip / badge", Palette.WHITE, Palette.ALERT_RED)
        assertText("action badge: blue on maize", Palette.BLUE, Palette.MAIZE)
        assertText("preview (light): white text on blue", Palette.WHITE, Palette.BLUE)
        assertText("preview (dark): white text on dark blue", Palette.WHITE, Palette.DARK_SURFACE_CONTAINER_LOW)
        assertText("preview (dark): maize on dark blue", Palette.MAIZE, Palette.DARK_SURFACE_CONTAINER_LOW)
    }

    @Test
    fun nonTextPartsReachThreeToOne() {
        assertText("light: outline on surface", Palette.LIGHT_OUTLINE, Palette.LIGHT_SURFACE, 3.0)
        assertText("light: outline on background", Palette.LIGHT_OUTLINE, Palette.LIGHT_BACKGROUND, 3.0)
        assertText("dark: outline on background", Palette.DARK_OUTLINE, Palette.DARK_BACKGROUND, 3.0)
        assertText("dark: outline on cards", Palette.DARK_OUTLINE, Palette.DARK_SURFACE_CONTAINER_LOW, 3.0)
        assertText("dark: bright red box on dark preview", Palette.ALERT_RED_BRIGHT, Palette.DARK_SURFACE_CONTAINER_LOW, 3.0)
    }
}
