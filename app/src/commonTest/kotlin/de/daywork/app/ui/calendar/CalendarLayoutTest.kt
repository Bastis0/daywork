package de.daywork.app.ui.calendar

import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarLayoutTest {
    @Test
    fun overlappingEntriesGetLanes() {
        val placed = layoutEntries(listOf("a" to (60 to 120), "b" to (90 to 150), "c" to (200 to 230), "d" to (100 to 110)))
        val byId = placed.associateBy { it.id }
        assertEquals(0, byId.getValue("a").lane)
        assertEquals(1, byId.getValue("b").lane)
        assertEquals(2, byId.getValue("d").lane)
        assertEquals(3, byId.getValue("a").lanes)
        assertEquals(0, byId.getValue("c").lane)
        assertEquals(1, byId.getValue("c").lanes)
    }

    @Test
    fun touchingEntriesShareLane() {
        val placed = layoutEntries(listOf("a" to (60 to 120), "b" to (120 to 180)))
        assertEquals(listOf(0, 0), placed.map { it.lane })
        assertEquals(listOf(1, 1), placed.map { it.lanes })
    }
}
