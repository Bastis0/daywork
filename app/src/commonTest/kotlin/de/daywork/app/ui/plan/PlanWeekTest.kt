package de.daywork.app.ui.plan

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class PlanWeekTest {
    @Test
    fun mondayOfAnyDay() {
        assertEquals(LocalDate(2026, 11, 23), mondayOf(LocalDate(2026, 11, 28)))
        assertEquals(LocalDate(2026, 11, 23), mondayOf(LocalDate(2026, 11, 23)))
        assertEquals(LocalDate(2026, 11, 23), mondayOf(LocalDate(2026, 11, 29)))
        assertEquals(LocalDate(2026, 12, 28), mondayOf(LocalDate(2027, 1, 1)))
    }

    @Test
    fun weekDaysMondayToSunday() {
        val d = weekDays(LocalDate(2026, 11, 23))
        assertEquals(7, d.size)
        assertEquals(LocalDate(2026, 11, 23), d.first())
        assertEquals(LocalDate(2026, 11, 29), d.last())
    }

    @Test
    fun columnsFitOrStayReadable() {
        val w = planColumnWidth(1400.dp, 8.dp)
        assertTrue(kotlin.math.abs(w.value - (1400f - 48f) / 7f) < 0.1f, "got $w")
        assertEquals(120.dp, planColumnWidth(700.dp, 8.dp))
    }
}
