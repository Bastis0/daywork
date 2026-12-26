package de.daywork.app.platform

import androidx.compose.ui.graphics.toArgb
import de.daywork.app.ui.quests.QuestColors
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.QuestColor
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.Quest
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Recurrence
import de.daywork.core.projection.Task
import de.daywork.core.projection.Timer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/** The focus widget (plan 10, task 3): today's open tasks by topic, running or paused focus time on top. */
class FocusWidgetModelTest {
    private val day = LocalDate(2026, 11, 26)
    private val since = Instant.parse("2026-11-26T09:00:00Z")

    private fun quest(id: String, order: Double) =
        EntityId(id) to Quest(EntityId(id), id, "", QuestColor.Palette(0), "", false, order, false, false, emptyList())
    private fun task(id: String, quest: String?, order: Double, date: LocalDate = day, done: Boolean = false, deleted: Boolean = false) =
        EntityId(id) to Task(EntityId(id), "T-$id", date, quest?.let { EntityId(it) }, done, "", order, null, null, deleted, emptyList(), null)
    private fun s(tasks: List<Pair<EntityId, Task>>, quests: List<Pair<EntityId, Quest>> = listOf(quest("A", 1.0), quest("B", 2.0)), rules: List<Pair<EntityId, Recurrence>> = emptyList()) =
        QuestState(quests = quests.toMap(), tasks = tasks.toMap(), recurrences = rules.toMap())
    private fun timer(task: String, quest: String? = null) = Timer(EntityId("timer"), EntityId(task), quest?.let { EntityId(it) }, since, null)

    private fun FocusWidgetModel.titles() = groups.map { g -> (g.topic ?: "-") to g.rows.map { it.title } }

    @Test
    fun groupsByTopicInFocusOrder() = assertEquals(
        listOf("B" to listOf("T-1", "T-3"), "A" to listOf("T-2")),
        focusWidgetModel(s(listOf(task("1", "B", 1.0), task("2", "A", 2.0), task("3", "B", 3.0))), null, day, null).titles(),
    )

    @Test
    fun otherTasksLast() = assertEquals(
        listOf("A" to listOf("T-2"), "-" to listOf("T-1")),
        focusWidgetModel(s(listOf(task("1", null, 1.0), task("2", "A", 2.0))), null, day, null).titles(),
    )

    @Test
    fun runningTaskIsTheHeadNotARow() {
        val m = focusWidgetModel(s(listOf(task("1", "A", 1.0), task("2", "A", 2.0))), timer("1", "A"), day, null)
        assertEquals(FocusWidgetModel.Head.Running(EntityId("1"), "T-1", "A", m.groups.single().color, since), m.head)
        assertEquals(listOf("A" to listOf("T-2")), m.titles())
    }

    @Test
    fun pausedOnlyWhileOpenAndNothingRuns() {
        val tasks = listOf(task("1", "A", 1.0), task("2", null, 2.0))
        val paused = focusWidgetModel(s(tasks), null, day, EntityId("1"))
        val colorA = QuestColors.PALETTE_DARK[0].toArgb()
        assertEquals(FocusWidgetModel.Head.Paused(EntityId("1"), day, "T-1", "A", colorA), paused.head)
        assertEquals(listOf("-" to listOf("T-2")), paused.titles())
        assertEquals(EntityId("2"), (focusWidgetModel(s(tasks), timer("2"), day, EntityId("1")).head as FocusWidgetModel.Head.Running).task)
        assertNull(focusWidgetModel(s(listOf(task("1", "A", 1.0, done = true))), null, day, EntityId("1")).head)
        assertNull(focusWidgetModel(s(listOf(task("1", "A", 1.0, deleted = true))), null, day, EntityId("1")).head)
    }

    @Test
    fun virtualOccurrenceIsListed() {
        val rule = EntityId("r") to Recurrence(EntityId("r"), "Jour fixe", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", false, null, null)
        val row = focusWidgetModel(s(emptyList(), rules = listOf(rule)), null, day, null).groups.single().rows.single()
        assertEquals("Jour fixe", row.title)
        assertEquals(day, row.date)
    }

    @Test
    fun doneTasksAndOtherDaysAreNotListed() = assertEquals(
        listOf("A" to listOf("T-2")),
        focusWidgetModel(s(listOf(task("1", "A", 1.0, done = true), task("2", "A", 2.0), task("3", "A", 3.0, date = LocalDate(2026, 11, 27)))), null, day, null).titles(),
    )

    @Test
    fun emptyDay() = assertEquals(FocusWidgetModel(null, emptyList()), focusWidgetModel(s(emptyList()), null, day, null))

    /** Review: a pause remembered by the widget ends as soon as any timer runs (app, notification, other device). */
    @Test
    fun anyRunningTimerEndsTheWidgetPause() {
        assertEquals(EntityId("1"), keepWidgetPause(EntityId("1"), null))
        assertNull(keepWidgetPause(EntityId("1"), timer("2")))
        assertNull(keepWidgetPause(EntityId("1"), timer("1")))
        assertNull(keepWidgetPause(null, null))
    }
}
