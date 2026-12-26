package de.daywork.app.ui.layout

import de.daywork.core.model.EntityId
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Task
import de.daywork.core.recurrence.DayTask
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class UpcomingTest {
    private val today = LocalDate(2026, 11, 24)
    private fun task(title: String, day: LocalDate, h: Int?, done: Boolean = false) = DayTask(
        Task(EntityId.random(), title, day, null, done, "", 0.0, null, null, false, emptyList(), h?.let { PlannedTime(LocalTime(it, 0), LocalTime(it, 30)) }), false,
    )

    @Test
    fun upcomingOrder() {
        val tomorrow = LocalDate(2026, 11, 25)
        val byDay = mapOf(
            today to listOf(task("früh", today, 9), task("später", today, 15), task("erledigt", today, 13, done = true), task("ohne", today, null)),
            tomorrow to listOf(task("morgen", tomorrow, 9)),
        )
        val list = upcoming({ byDay[it].orEmpty() }, today, nowMin = 10 * 60)
        assertEquals(listOf("später", "morgen"), list.map { it.ref.task.title })
        assertEquals(tomorrow, list.last().date)
        assertEquals(1, upcoming({ byDay[it].orEmpty() }, today, nowMin = 10 * 60, limit = 1).size)
    }
}
