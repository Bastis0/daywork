package de.daywork.core.recurrence

import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Recurrence
import de.daywork.core.projection.Task
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

class PlannedOrderTest {
    private val day = LocalDate(2026, 12, 7)
    private fun time(h: Int, to: Int = h + 1) = PlannedTime(LocalTime(h, 0), LocalTime(to, 0))
    private fun task(id: String, order: Double, time: PlannedTime? = null, done: Boolean = false) =
        EntityId(id) to Task(EntityId(id), id, day, null, done, "", order, null, null, false, emptyList(), time)
    private fun rule(id: String, pin: Pin, time: PlannedTime?) =
        EntityId(id) to Recurrence(EntityId(id), id, null, 1, RepeatUnit.DAY, day, null, pin, "Europe/Berlin", "", false, null, time)

    private fun order(s: QuestState) = Occurrences.tasksOn(s, day).map { it.task.title }

    @Test
    fun timedTasksFirstInOrderOfTime() = assertEquals(
        listOf("early", "lateShort", "lateLong", "a", "b", "doneTimed"),
        order(QuestState(tasks = mapOf(task("a", 1.0), task("lateLong", 2.0, time(15, 17)), task("early", 3.0, time(9)), task("b", 4.0),
            task("lateShort", 5.0, time(15)), task("doneTimed", 6.0, time(8), done = true)))),
    )

    @Test
    fun pinsStayAndVirtualOnesSortIn() = assertEquals(
        listOf("top", "early", "virtual", "late", "a", "bottom"),
        order(QuestState(
            tasks = mapOf(task("a", 1.0), task("late", 2.0, time(15)), task("early", 3.0, time(9))),
            recurrences = mapOf(rule("virtual", Pin.NONE, time(11)), rule("top", Pin.TOP, null), rule("bottom", Pin.BOTTOM, time(7))),
        )),
    )
}
