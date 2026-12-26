package de.daywork.app.ui.plan

import de.daywork.app.ui.tasks.columnAt
import de.daywork.app.ui.tasks.dropIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DropTargetTest {
    @Test
    fun dropIndexBetweenItems() {
        // items with tops 0, 60, 120 and height 50: centers 25, 85, 145
        val tops = listOf(0f to 50f, 60f to 110f, 120f to 170f)
        assertEquals(0, dropIndex(tops, 10f))
        assertEquals(1, dropIndex(tops, 40f))
        assertEquals(2, dropIndex(tops, 100f))
        assertEquals(3, dropIndex(tops, 400f))
        assertEquals(0, dropIndex(emptyList(), 10f))
    }

    @Test
    fun columnAtX() {
        val cols = listOf(0f..240f, 250f..490f, 500f..740f)
        assertEquals(0, columnAt(cols, 10f))
        assertEquals(1, columnAt(cols, 247f))   // gap counts to the nearer column
        assertEquals(2, columnAt(cols, 700f))
        assertNull(columnAt(cols, 900f))
        assertNull(columnAt(emptyList(), 10f))
    }

    /** Bastian 22.11.2026: the dragged card was drawn away from the pointer (root vs. plan coordinates). */
    @Test
    fun overlayStaysUnderPointer() {
        val o = de.daywork.app.ui.tasks.overlayOffset(
            cardTopLeft = androidx.compose.ui.geometry.Offset(820f, 320f), startPointer = androidx.compose.ui.geometry.Offset(838f, 348f),
            pointer = androidx.compose.ui.geometry.Offset(938f, 548f), container = androidx.compose.ui.geometry.Offset(80f, 190f),
        )
        assertEquals(androidx.compose.ui.geometry.Offset(840f, 330f), o)
    }
}
