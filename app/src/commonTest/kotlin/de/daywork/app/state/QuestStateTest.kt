package de.daywork.app.state

import de.daywork.app.Fixture
import de.daywork.app.settings.DeviceSettings
import de.daywork.app.settings.PlanLayout
import de.daywork.core.event.TaskChanged
import de.daywork.core.model.Place
import de.daywork.core.model.RepeatUnit
import de.daywork.core.model.Pin
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class QuestStateTest {
    private fun TestScope.settle() { runCurrent(); advanceTimeBy(1); runCurrent() }
    private val today = LocalDate(2026, 11, 24)
    private fun Fixture.ui() = state.ui.value
    private fun Fixture.dayTasks(d: LocalDate = today) = Occurrences.tasksOn(ui().quests, d)

    @Test
    fun createTaskAndQuest() = runTest {
        val f = Fixture(this)
        f.state.createQuest("Cast-NG", "rocket", null, "", countsAsWork = true); settle()
        val q = f.ui().quests.activeQuests.single()
        assertTrue(q.countsAsWork)
        f.state.createTask("Bericht", today, q.id, top = false); settle()
        assertEquals(q.id, f.dayTasks().single().task.quest)
    }

    @Test
    fun invalidTitleShowsMessage() = runTest {
        val f = Fixture(this)
        f.state.createTask("   ", today, null, top = false); settle()
        assertEquals(UserMessage.INVALID_INPUT, f.ui().message)
    }

    @Test
    fun startTimerOnWorkQuestStartsWork() = runTest {
        val f = Fixture(this)
        f.state.updateSettings { it.copy(lastPlace = Place.HOME) }; settle()
        f.state.createQuest("Cast-NG", "rocket", null, "", countsAsWork = true); settle()
        f.state.createTask("Bericht", today, f.ui().quests.activeQuests.single().id, top = false); settle()
        f.state.startTimer(f.dayTasks().single()); settle()
        assertNotNull(f.ui().runningTimer)
        assertEquals(Place.HOME, f.ui().running?.place)
        assertEquals("Bericht", f.ui().runningTask?.title)
    }

    @Test
    fun startTimerOnVirtualOccurrenceMaterializes() = runTest {
        val f = Fixture(this)
        f.state.saveRecurrence(null, "Mail", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, ""); settle()
        val virtual = f.dayTasks().single()
        assertTrue(virtual.virtual)
        f.state.startTimer(virtual); settle()
        val real = f.dayTasks().single()
        assertFalse(real.virtual)
        assertEquals(real.task.id, f.ui().runningTimer?.task)
        assertNull(f.ui().running)   // no quest → no work
    }

    @Test
    fun stopWorkStopsTimer() = runTest {
        val f = Fixture(this)
        f.state.createQuest("Cast-NG", "rocket", null, "", countsAsWork = true); settle()
        f.state.createTask("Bericht", today, f.ui().quests.activeQuests.single().id, top = false); settle()
        f.state.startTimer(f.dayTasks().single()); settle()
        f.clock.now = f.clock.now + 600.seconds
        f.state.stop(); settle()
        assertNull(f.ui().runningTimer)
        assertNull(f.ui().running)
    }

    @Test
    fun deleteTaskThenUndoRestores() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.deleteTask(f.dayTasks().single()); settle()
        assertTrue(f.dayTasks().isEmpty())
        assertEquals(UndoKind.TASK_DELETED, f.ui().undo?.kind)
        f.state.undo(); settle()
        assertEquals("Mail", f.dayTasks().single().task.title)
        assertNull(f.ui().undo)
    }

    @Test
    fun moveThenUndoMovesBack() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.moveTask(f.dayTasks().single(), today.plusDays(1)); settle()
        assertEquals(UndoKind.MOVED_TOMORROW, f.ui().undo?.kind)
        f.state.undo(); settle()
        assertEquals(1, f.dayTasks().size)
    }

    @Test
    fun undoExpiresAfterTenSeconds() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.deleteTask(f.dayTasks().single()); settle()
        f.clock.now = f.clock.now + 11.seconds
        f.state.tick(); settle()
        assertNull(f.ui().undo)
        f.state.undo(); settle()
        assertTrue(f.dayTasks().isEmpty())
    }

    @Test
    fun otherActionClearsUndo() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.deleteTask(f.dayTasks().single()); settle()
        f.state.createTask("Neu", today, null, top = false); settle()
        assertNull(f.ui().undo)
    }

    @Test
    fun addTimeEntryWithNewTitleCreatesDoneTask() = runTest {
        val f = Fixture(this)
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        f.state.addTimeEntry(null, "Telefonat", null, Instant.parse("2026-11-24T09:00:00Z"), Instant.parse("2026-11-24T09:30:00Z"), alsoWork = false); settle()
        val t = f.dayTasks().single().task
        assertTrue(t.done)
        assertEquals("Telefonat", t.title)
        assertEquals(t.id, f.ui().projection.timers.single().task)
    }

    @Test
    fun alsoWorkAddsSectionOrRejectsOverlap() = runTest {
        val f = Fixture(this)
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        f.state.createTask("Mail", today, null, top = false); settle()
        val task = f.dayTasks().single().task.id
        f.state.addTimeEntry(task, null, null, Instant.parse("2026-11-24T09:00:00Z"), Instant.parse("2026-11-24T09:30:00Z"), alsoWork = true); settle()
        assertEquals(1, f.ui().projection.sections.size)
        f.state.addTimeEntry(task, null, null, Instant.parse("2026-11-24T09:15:00Z"), Instant.parse("2026-11-24T09:45:00Z"), alsoWork = true); settle()
        assertEquals(UserMessage.OVERLAPS_WORK, f.ui().message)
        assertEquals(1, f.ui().projection.timers.size)
    }

    @Test
    fun deleteTimeEntryUndo() = runTest {
        val f = Fixture(this)
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        f.state.addTimeEntry(null, "Telefonat", null, Instant.parse("2026-11-24T09:00:00Z"), Instant.parse("2026-11-24T09:30:00Z"), alsoWork = false); settle()
        f.state.deleteTimeEntry(f.ui().projection.timers.single().id); settle()
        assertTrue(f.ui().projection.timers.isEmpty())
        assertEquals(UndoKind.ENTRY_DELETED, f.ui().undo?.kind)
        f.state.undo(); settle()
        assertEquals(1, f.ui().projection.timers.size)
    }

    @Test
    fun settingsSanitized() {
        val s = DeviceSettings(weekGoalHours = 0, uiScale = 3f).sanitized()
        assertEquals(1, s.weekGoalHours)
        assertEquals(1.3f, s.uiScale)
        assertEquals(PlanLayout.NORMAL, DeviceSettings().planLayout)
        assertEquals(20, DeviceSettings().weekGoalHours)
    }

    @Test
    fun dismissHintPersists() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.dismissHint(de.daywork.core.model.EntityId("e1")); settle()
        assertTrue("e1" in f.ui().settings.seenHints)
    }

    @Test
    fun weekQuestMinutesInUi() = runTest {
        val f = Fixture(this)
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        f.state.createQuest("A", "rocket", null, "", countsAsWork = false); settle()
        val q = f.ui().quests.activeQuests.single().id
        f.state.addTimeEntry(null, "x", q, Instant.parse("2026-11-24T09:00:00Z"), Instant.parse("2026-11-24T10:15:00Z"), alsoWork = false); settle()
        assertEquals(75, f.ui().todayQuest[q])
        assertEquals(75, f.ui().weekQuestMinutes)
    }

    private fun LocalDate.plusDays(n: Int) = LocalDate.fromEpochDays(toEpochDays() + n)

    @Test
    fun deleteRuleThenUndo() = runTest {
        val f = Fixture(this)
        f.state.saveRecurrence(null, "Mail", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, ""); settle()
        val id = f.ui().quests.activeRecurrences.single().id
        f.state.deleteRecurrence(id); settle()
        assertTrue(f.ui().quests.activeRecurrences.isEmpty())
        assertEquals(UndoKind.RULE_DELETED, f.ui().undo?.kind)
        f.state.undo(); settle()
        assertEquals("Mail", f.ui().quests.activeRecurrences.single().title)
        assertTrue(f.ui().quests.hints.isEmpty())   // undo builds on the delete: no conflict hint
    }

    @Test
    fun doneStopsRunningTimer() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail", today, null, top = false); settle()
        f.state.startTimer(f.dayTasks().single()); settle()
        assertNotNull(f.ui().runningTimer)
        f.state.setDone(f.dayTasks().single(), true); settle()
        assertNull(f.ui().runningTimer)
    }
}
