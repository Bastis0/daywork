package de.daywork.app.desktop

import de.daywork.app.ui.tasks.ReminderRow
import de.daywork.app.ui.tasks.minutesUntil
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.FakeClock
import de.daywork.app.platform.TaskReminderCenter
import de.daywork.app.ui.AppShell
import de.daywork.app.ui.UiFixture
import de.daywork.app.ui.show
import de.daywork.app.ui.waitFor
import de.daywork.core.command.TaskReminders
import de.daywork.core.model.EntityId
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Projection
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Task
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class TaskReminderCenterTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val day = LocalDate(2026, 12, 7)
    private val call = PlannedTime(LocalTime(15, 30), LocalTime(17, 0), 10)   // reminder 14:20Z, start 14:30Z, end 16:00Z
    private val clock = FakeClock()
    private var saved: Set<String> = emptySet()

    private fun at(t: String) { clock.now = Instant.parse("2026-12-07T${t}:00Z") }
    private fun p(time: PlannedTime? = call, done: Boolean = false, date: LocalDate = day) = Projection.EMPTY.copy(
        quests = QuestState(tasks = mapOf(EntityId("a") to Task(EntityId("a"), "Call", date, null, done, "", 1.0, null, null, false, emptyList(), time))),
    )
    private fun center() = TaskReminderCenter(clock, { saved }) { saved = it }

    @Test
    fun eachOnlyOnce() {
        at("14:00"); val c = center()
        c.tick(p(), zone)
        assertEquals(0, c.active.value.size)
        at("14:20"); assertEquals(1, c.tick(p(), zone).size)
        at("14:21"); assertEquals(0, c.tick(p(), zone).size)
        assertEquals(1, c.active.value.size)
        c.close(c.active.value.single())
        c.tick(p(), zone)
        assertEquals(0, c.active.value.size)
        // Not again after a restart either.
        val again = center()
        assertEquals(0, again.tick(p(), zone).size)
    }

    @Test
    fun missedWhileAsleepOrClosed() {
        at("14:00"); val c = center()
        at("14:25"); assertEquals(1, c.tick(p(), zone).size)
        saved = emptySet()
        assertEquals(1, center().tick(p(), zone).size)
    }

    /** Planned on another device inside the lead time, or synced after it. */
    @Test
    fun broughtLateBySync() {
        at("14:00"); val c = center()
        at("14:25"); assertEquals(0, c.tick(Projection.EMPTY, zone).size)
        assertEquals(1, c.tick(p(), zone).size)
    }

    @Test
    fun shownKeysArePruned() {
        at("14:20"); val old = "x|2026-11-01T00:00:00Z"
        saved = setOf(old); center().tick(p(), zone)
        assertEquals(1, saved.size)
        assertEquals(false, old in saved)
    }

    @Test
    fun pastStartIsDropped() {
        at("14:00"); val c = center()
        at("14:31"); assertEquals(0, c.tick(p(), zone).size)
    }

    @Test
    fun disappearsWhenDoneChangedMovedOrOver() {
        for (next in listOf(p(done = true), p(time = null), p(time = call.copy(end = LocalTime(18, 0))), p(date = LocalDate(2026, 12, 8)))) {
            saved = emptySet()
            at("14:00"); val c = center()
            at("14:20"); c.tick(p(), zone)
            c.tick(next, zone)
            assertEquals(0, c.active.value.size)
        }
        saved = emptySet()
        at("14:00"); val c = center()
        at("14:20"); c.tick(p(), zone)
        at("15:59"); c.tick(p(), zone); assertEquals(1, c.active.value.size)
        at("16:00"); c.tick(p(), zone); assertEquals(0, c.active.value.size)
    }

    @Test
    fun clockSetBack() {
        at("14:00"); val c = center()
        at("14:20"); c.tick(p(), zone)
        at("13:00"); c.tick(p(), zone)
        at("14:20"); c.tick(p(), zone)
        assertEquals(1, c.active.value.size)
    }

    @Test
    fun minutesAreRoundedUp() {
        val s = Instant.parse("2026-12-07T14:30:00Z")
        assertEquals(listOf(10, 1, 0, 0), listOf("14:20:00", "14:29:01", "14:30:00", "14:40:00").map { minutesUntil(s, Instant.parse("2026-12-07T${it}Z")) })
        assertEquals(java.awt.Point(1920 - 340 - 24, 24), reminderPosition(340, java.awt.Rectangle(0, 0, 1920, 1040)))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun rowShowsTimeAndOpens() = runComposeUiTest {
        val f = UiFixture()
        val r = TaskReminders.due(p(), Instant.parse("2026-12-07T14:00:00Z"), Instant.parse("2026-12-07T14:20:00Z"), zone).single()
        var opened = 0; var closed = 0
        show(400, 118) { ReminderRow(r, f.state.ui.value, Instant.parse("2026-12-07T14:20:00Z"), Modifier, { opened++ }, { closed++ }, {}) }
        onNodeWithText("Call").assertExists()
        onNodeWithText("15:30–17:00, in 10 Minuten").assertExists()
        onNodeWithText("Öffnen").performClick()
        onNodeWithText("Schließen").performClick()
        assertEquals(1 to 1, opened to closed)
    }

    /** "Öffnen" shows the task in the main window, also over another open task. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun requestOpensTheTask() = runComposeUiTest {
        val f = UiFixture()
        val today = LocalDate(2026, 11, 24)
        for (t in listOf("Eins", "Zwei")) {
            f.state.createTask(t, today, null, false)
            waitFor { f.state.ui.value.quests.visibleTasks.any { it.title == t } }
        }
        show(700, 900) { AppShell(f.state) }
        fun id(t: String) = f.state.ui.value.quests.visibleTasks.first { it.title == t }.id
        f.state.requestTask(id("Eins"), today)
        waitFor { onAllNodes(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("Eins")).fetchSemanticsNodes().isNotEmpty() }
        f.state.requestTask(id("Zwei"), today)
        waitFor { onAllNodes(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("Zwei")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(null, f.state.taskRequest.value)
    }
}
