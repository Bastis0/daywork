package de.daywork.app.ui.focus

import de.daywork.core.model.EntityId
import de.daywork.core.model.QuestColor
import de.daywork.core.projection.Quest
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Task
import de.daywork.core.projection.Timer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class FocusLogicTest {
    private val day = LocalDate(2026, 11, 24)
    private val q = EntityId("q")
    private fun task(id: String, order: Double, quest: EntityId? = null, done: Boolean = false, date: LocalDate = day) =
        Task(EntityId(id), id, date, quest, done, "", order, null, null, false, emptyList())
    private val state = QuestState(
        quests = mapOf(q to Quest(q, "Q", "rocket", QuestColor.Palette(0), "", false, 1.0, false, false, emptyList())),
        tasks = listOf(task("other", 1.0), task("quest1", 2.0, q), task("quest2", 3.0, q, done = true), task("quest3", 4.0, q),
            task("tomorrow", 1.0, q, date = LocalDate(2026, 11, 25))).associateBy { it.id },
    )

    @Test
    fun runningTaskFirst() {
        val running = Timer(EntityId("t"), EntityId("other"), null, Instant.parse("2026-11-24T08:00:00Z"), null)
        assertEquals("other", focusTask(state, running, day)?.task?.title)
        assertEquals("quest1", focusTask(state, null, day)?.task?.title)
    }

    @Test
    fun nextSkipsDone() {
        assertEquals("quest3", nextOpenTask(state, day, EntityId("quest1"))?.task?.title)
        assertEquals("other", nextOpenTask(state, day, EntityId("quest3"))?.task?.title)
        assertNull(nextOpenTask(state.copy(tasks = state.tasks.filterKeys { it.value == "quest1" }), day, EntityId("quest1")))
    }
}
