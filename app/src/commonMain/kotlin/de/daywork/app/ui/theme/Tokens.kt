package de.daywork.app.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** Color tokens. */
data class DayWorkColors(
    val canvas: Color,
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val overlay: Color,
    val line: Color,
    val lineStrong: Color,
    val ink1: Color,
    val ink2: Color,
    val ink3: Color,
    val ink4: Color,
    val accent: Color,
    val onAccent: Color,
    val positive: Color,
    val negative: Color,
    val scrim: Color,
    val dark: Boolean,
) {
    fun ink(i: Ink) = when (i) { Ink.INK1 -> ink1; Ink.INK2 -> ink2; Ink.INK3 -> ink3; Ink.INK4 -> ink4 }
}

private fun hex(v: Long) = Color(v)

val DarkColors = DayWorkColors(
    canvas = hex(0xFF0F1113), bg = hex(0xFF14171A), surface = hex(0xFF1C2022), elevated = hex(0xFF232A2A),
    overlay = hex(0xFF232A2A), line = hex(0x14FFFFFF), lineStrong = hex(0x24FFFFFF),
    ink1 = hex(0xFFECEDE6), ink2 = hex(0xFF9FA89C), ink3 = hex(0xFF7E867B), ink4 = hex(0xFF58605A),
    accent = hex(0xFF6FBF8E), onAccent = hex(0xFF102017), positive = hex(0xFF6FBF8E), negative = hex(0xFFE0906F),
    scrim = hex(0x80000000), dark = true,
)

val LightColors = DayWorkColors(
    canvas = hex(0xFFEFEADC), bg = hex(0xFFF2EEE2), surface = hex(0xFFFBF8F0), elevated = hex(0xFFF2EEE2),
    overlay = hex(0xFFFBF8F0), line = hex(0x1F1D1812), lineStrong = hex(0x2E1D1812),
    ink1 = hex(0xFF22251F), ink2 = hex(0xFF5E6356), ink3 = hex(0xFF837F72), ink4 = hex(0xFFABA594),
    accent = hex(0xFF1F5134), onAccent = hex(0xFFFBF8F0), positive = hex(0xFF256A41), negative = hex(0xFFA3432F),
    scrim = hex(0x38241C10), dark = false,
)

enum class Ink { INK1, INK2, INK3, INK4 }

/** Which ink each kind of text uses; ink3 only for large text, ink4 never for text (WCAG AA). */
enum class TextRole(val ink: Ink, val large: Boolean) {
    BODY(Ink.INK1, false),
    TITLE(Ink.INK1, true),
    SECONDARY(Ink.INK2, false),
    LABEL(Ink.INK2, false),
    BIG_NUMBER_MUTED(Ink.INK3, true),
}

/** WCAG 2 contrast ratio; a translucent [fg] is composited over [bg] first. */
fun contrastRatio(fg: Color, bg: Color): Double {
    val a = fg.alpha
    val r = fg.red * a + bg.red * (1 - a)
    val g = fg.green * a + bg.green * (1 - a)
    val b = fg.blue * a + bg.blue * (1 - a)
    val l1 = luminance(r, g, b)
    val l2 = luminance(bg.red, bg.green, bg.blue)
    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
}

private fun channel(c: Float): Double = if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
private fun luminance(r: Float, g: Float, b: Float) = 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)

/** Empty part of thin progress bars; must stay visible on bg, surface and elevated. */
val DayWorkColors.track: Color get() = lineStrong

/** Background of the selected option in segmented buttons. */
val DayWorkColors.selectedFill: Color get() = accent.copy(alpha = 0.14f)
