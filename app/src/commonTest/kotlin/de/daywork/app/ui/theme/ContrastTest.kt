package de.daywork.app.ui.theme

import androidx.compose.ui.graphics.compositeOver
import kotlin.test.Test
import kotlin.test.assertTrue

class ContrastTest {
    private val themes = listOf("dark" to DarkColors, "light" to LightColors)

    private fun assertAtLeast(min: Double, what: String, ratio: Double) =
        assertTrue(ratio >= min, "$what: contrast ${(ratio * 100).toInt() / 100.0} < $min")

    @Test
    fun inkOnBackgroundsMeetsAA() {
        for ((name, c) in themes) for ((bgName, bg) in listOf("bg" to c.bg, "surface" to c.surface, "elevated" to c.elevated, "overlay" to c.overlay)) {
            assertAtLeast(4.5, "$name ink1 on $bgName", contrastRatio(c.ink1, bg))
            assertAtLeast(4.5, "$name ink2 on $bgName", contrastRatio(c.ink2, bg))
        }
    }

    @Test
    fun accentButtonTextMeetsAA() {
        for ((name, c) in themes) assertAtLeast(4.5, "$name onAccent on accent", contrastRatio(c.onAccent, c.accent))
    }

    @Test
    fun statusColorsMeetAAOnSurface() {
        for ((name, c) in themes) for (bg in listOf(c.bg, c.surface, c.elevated)) {
            assertAtLeast(4.5, "$name positive", contrastRatio(c.positive, bg))
            assertAtLeast(4.5, "$name negative", contrastRatio(c.negative, bg))
        }
    }

    @Test
    fun ink3OnlyForLargeOrDecorative() {
        for ((name, c) in themes) assertAtLeast(3.0, "$name ink3 on bg", contrastRatio(c.ink3, c.bg))
        for (role in TextRole.entries) assertTrue(role.ink != Ink.INK4, "$role uses ink4 for text")
        for (role in TextRole.entries.filter { it.ink == Ink.INK3 }) assertTrue(role.large, "$role uses ink3 for small text")
    }

    @Test
    fun ink3OnSurfacesMeetsLarge() {
        for ((name, c) in themes) for ((bgName, bg) in listOf("bg" to c.bg, "surface" to c.surface, "elevated" to c.elevated))
            assertAtLeast(3.0, "$name ink3 on $bgName", contrastRatio(c.ink3, bg))
    }

    @Test
    fun progressTrackVisibleOnPage() {
        // A thin bar's empty track must stand out from the page and the card it sits on (light elevated == bg since 1.3.0).
        for ((name, c) in themes) for ((bgName, bg) in listOf("bg" to c.bg, "surface" to c.surface, "elevated" to c.elevated))
            assertAtLeast(1.15, "$name track on $bgName", contrastRatio(c.track, bg))
    }

    @Test
    fun selectedSegmentStandsOut() {
        // Bastian (27.11.2026): the selected option in segmented buttons must be told apart at a glance.
        for ((name, c) in themes) {
            val fill = c.selectedFill.compositeOver(c.bg)
            assertAtLeast(1.2, "$name selected fill on bg", contrastRatio(fill, c.bg))
            assertAtLeast(4.5, "$name ink1 on selected fill", contrastRatio(c.ink1, fill))
        }
    }

    @Test
    fun knownRatios() {
        assertAtLeast(20.9, "black on white", contrastRatio(androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.graphics.Color.White))
    }
}
