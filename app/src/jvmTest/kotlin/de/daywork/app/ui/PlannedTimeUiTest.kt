package de.daywork.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.plan.RepeatEditor
import de.daywork.app.ui.plan.RepeatInput
import de.daywork.app.ui.tasks.PlannedTimeForm
import de.daywork.app.ui.tasks.TaskDialog
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.app.state.TimeEdit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

@OptIn(ExperimentalTestApi::class)
class PlannedTimeUiTest {
    private val today = LocalDate(2026, 11, 24)
    private val call = PlannedTime(LocalTime(15, 30), LocalTime(17, 0), 10)

    private fun UiFixture.task(): DayTask = Occurrences.tasksOn(state.ui.value.quests, today).single()

    private fun withTask(time: PlannedTime? = null, block: ComposeUiTest.(UiFixture) -> Unit) = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        if (time != null) {
            f.state.scheduleTask(f.task(), time)
            waitFor { f.task().task.time == time }
        }
        val ref = f.task()
        show(700, 1400) {
            val ui by f.state.ui.collectAsState()
            val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
            TaskDialog(ref, ui, f.state, actions, {}, {}) {}
        }
        block(f)
    }

    private fun ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label)).performScrollTo()

    private fun ComposeUiTest.saved(f: UiFixture, time: PlannedTime?) {
        mainClock.advanceTimeBy(800)
        waitFor { f.task().task.time == time }
    }

    @Test
    fun fieldsSaveBothWithReminder() = withTask { f ->
        field("von").performTextReplacement("1530")
        field("bis").performTextReplacement("17")
        saved(f, call)
    }

    @Test
    fun onlyFromProposesOneHour() = withTask { f ->
        field("von").performTextReplacement("9")
        saved(f, PlannedTime(LocalTime(9, 0), LocalTime(10, 0), 10))
        field("von").performTextReplacement("2330")   // the proposal follows
        saved(f, PlannedTime(LocalTime(23, 30), LocalTime(23, 59), 10))
    }

    @Test
    fun ownEndIsNotReplaced() = withTask(call) { f ->
        field("von").performTextReplacement("16")
        saved(f, call.copy(start = LocalTime(16, 0)))
    }

    @Test
    fun endBeforeStartShowsError() = withTask(call) { f ->
        field("bis").performTextReplacement("15")
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Das Ende muss nach dem Beginn liegen.").assertExists()
        assertEquals(call, f.task().task.time)
    }

    @Test
    fun clearRemovesTime() = withTask(call) { f ->
        onNodeWithText("Uhrzeit entfernen").performScrollTo().performClick()
        saved(f, null)
        onNodeWithText("Erinnern").assertDoesNotExist()
    }

    @Test
    fun reminderOffStaysOffWhenTimeChanges() = withTask(call) { f ->
        onNode(isToggleable() and hasText("Erinnern")).performScrollTo().performClick()
        saved(f, call.copy(reminderMinutes = null))
        field("bis").performTextReplacement("18")
        saved(f, PlannedTime(LocalTime(15, 30), LocalTime(18, 0), null))
    }

    @Test
    fun choicesAreExactlyFour() = withTask(call) { f ->
        onNode(hasContentDescription("Vorher: 10 Minuten")).performScrollTo().performClick()
        for (t in listOf("15 Minuten", "30 Minuten", "1 Stunde")) onNodeWithText(t).assertExists()
        onNodeWithText("30 Minuten").performClick()
        saved(f, call.copy(reminderMinutes = 30))
        assertClickablesLabelled()
    }

    @Test
    fun unknownReminderIsKept() = withTask { f ->
        val odd = call.copy(reminderMinutes = 45)
        f.state.scheduleTask(f.task(), odd)
        waitFor { f.task().task.time == odd }
        mainClock.advanceTimeBy(1_000)
        assertEquals(odd, f.task().task.time)
    }

    /** The dialog was opened before another device changed the time: closing it changes nothing. */
    @Test
    fun staleDialogDoesNotOverwrite() = withTask(call) { f ->
        val other = call.copy(end = LocalTime(18, 0))
        f.state.scheduleTask(f.task(), other)
        waitFor { f.task().task.time == other }
        onNode(hasSetTextAction() and hasText("Call")).performScrollTo().performTextReplacement("Call neu")
        mainClock.advanceTimeBy(1_000)
        waitFor { f.task().task.title == "Call neu" }
        assertEquals(other, f.task().task.time)
    }

    @Test
    fun ruleWithTime() = runComposeUiTest {
        var saved: RepeatInput? = null
        show(500, 1400) { Column(Modifier.verticalScroll(rememberScrollState())) { RepeatEditor(null, today, null, { saved = it }, null) {} } }
        field("von").performTextReplacement("10")
        onNodeWithText("Speichern").performClick()
        assertEquals(PlannedTime(LocalTime(10, 0), LocalTime(11, 0), 10), saved!!.time?.time)
    }

    @Test
    fun ruleWithBadTimeIsNotSaved() = runComposeUiTest {
        var saved: RepeatInput? = null
        show(500, 1400) { RepeatEditor(null, today, call, { saved = it }, null) {} }
        field("bis").performTextReplacement("12")
        onNodeWithText("Speichern").performClick()
        assertEquals(null, saved)
    }

    @Test
    fun ruleTimeReachesOccurrencesAndChangedTaskTime() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "", TimeEdit(call))
        waitFor { f.state.ui.value.quests.activeRecurrences.isNotEmpty() }
        assertEquals(call, f.task().task.time)
        // Own time for one occurrence: it becomes a task of its own.
        val own = PlannedTime(LocalTime(8, 0), LocalTime(9, 0), null)
        f.state.scheduleTask(f.task(), own)
        waitFor { f.task().task.time == own }
        assertEquals(false, f.task().virtual)
        assertEquals(call, Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).single().task.time)
    }

    @Test
    fun makingATaskRecurringWithAnotherTime() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        f.state.makeRecurring(f.task(), 1, RepeatUnit.WEEK, null, Pin.NONE, TimeEdit(call))
        waitFor { f.state.ui.value.quests.activeRecurrences.isNotEmpty() }
        assertEquals(call, f.task().task.time)
        assertEquals(call, Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 12, 1)).single().task.time)
    }

    /** The repeat dialog opens before a time typed just now is stored: it must not clear it. */
    @Test
    fun makingATaskRecurringKeepsATimeThatArrivedMeanwhile() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        val shown = f.task()                       // without a time
        f.state.scheduleTask(shown, call)
        f.state.makeRecurring(shown, 1, RepeatUnit.WEEK, null, Pin.NONE)
        waitFor { f.state.ui.value.quests.activeRecurrences.isNotEmpty() }
        assertEquals(call, f.task().task.time)
        assertEquals(call, Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 12, 1)).single().task.time)
    }

    /** A rule dialog opened before another change: unchanged time stays, a changed one gives a hint. */
    @Test
    fun staleRuleDialogNeverOverwritesSilently() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "", TimeEdit(call))
        waitFor { f.state.ui.value.quests.activeRecurrences.isNotEmpty() }
        fun rule() = f.state.ui.value.quests.activeRecurrences.single()
        val opened = rule()
        val theirs = PlannedTime(LocalTime(11, 0), LocalTime(12, 0), null)
        f.state.saveRecurrence(opened.id, opened.title, null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "", TimeEdit(theirs, opened.timeEvent))
        waitFor { rule().time == theirs }
        f.state.saveRecurrence(opened.id, opened.title, null, 2, RepeatUnit.DAY, today, null, Pin.NONE, "")
        waitFor { rule().every == 2 }
        assertEquals(theirs, rule().time)
        val mine = PlannedTime(LocalTime(8, 0), LocalTime(9, 0), null)
        f.state.saveRecurrence(opened.id, opened.title, null, 2, RepeatUnit.DAY, today, null, Pin.NONE, "", TimeEdit(mine, opened.timeEvent))
        waitFor { rule().time == mine }
        assertEquals(true, f.state.ui.value.quests.hints.any { it.field == "time" })
    }

    @Test
    fun formValues() {
        assertEquals<Any>(PlannedTimeForm.Value.Ok(null), PlannedTimeForm(null).value)
        assertEquals<Any>(PlannedTimeForm.Value.Ok(call), PlannedTimeForm(call).value)
    }

    // ---- showing ----

    @Test
    fun cardShowsTime12And24() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        f.state.scheduleTask(f.task(), call)
        waitFor { f.task().task.time == call }
        show(500) {
            val ui by f.state.ui.collectAsState()
            de.daywork.app.ui.tasks.TaskCard(Occurrences.tasksOn(ui.quests, today).single(), ui, de.daywork.app.ui.tasks.TaskActions.NONE)
        }
        onNode(hasContentDescription("geplant 15:30–17:00")).assertExists()
        f.state.updateSettings { it.copy(clock24h = false) }
        waitFor { f.state.ui.value.settings.clock24h.not() }
        onNode(hasContentDescription("geplant 3:30 PM–5:00 PM")).assertExists()
    }

    private fun ComposeUiTest.calendar(f: UiFixture, wide: Boolean = true, opened: (DayTask) -> Unit = {}) = show(if (wide) 1200 else 400, 1200) {
        val ui by f.state.ui.collectAsState()
        de.daywork.app.ui.calendar.CalendarScreen(ui, f.state, wide, onEntry = {}, onLogTime = {}, onTask = opened)
    }

    @Test
    fun calendarShowsPlannedBlockAndOpensTask() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        f.state.scheduleTask(f.task(), call)
        waitFor { f.task().task.time == call }
        var opened: DayTask? = null
        calendar(f) { opened = it }
        onNode(hasContentDescription("Geplant: Call, 15:30–17:00")).performScrollTo().performClick()
        assertEquals("Call", opened!!.task.title)
        assertEquals(0, onAllNodes(hasText("In diesem Zeitraum ist noch keine Zeit erfasst", substring = true)).fetchSemanticsNodes().size)
        assertClickablesLabelled()
    }

    @Test
    fun virtualOccurrenceOpensFromCalendar() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "", TimeEdit(call))
        waitFor { f.state.ui.value.quests.activeRecurrences.isNotEmpty() }
        var opened: DayTask? = null
        calendar(f, wide = false) { opened = it }
        onNode(hasContentDescription("Geplant: Jour fixe, 15:30–17:00")).performScrollTo().performClick()
        assertEquals(true, opened!!.virtual)
    }

    /** Planned and recorded time at the same hour stand side by side, both can be opened. */
    @Test
    fun overlapsSideBySide() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = kotlin.time.Instant.parse("2026-11-24T17:00:00Z")
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        f.state.scheduleTask(f.task(), call)
        waitFor { f.task().task.time == call }
        f.state.addTimeEntry(null, "Echt", null, kotlin.time.Instant.parse("2026-11-24T14:30:00Z"), kotlin.time.Instant.parse("2026-11-24T16:00:00Z"), false)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        calendar(f)
        val a = onNode(hasContentDescription("Geplant: Call, 15:30–17:00")).fetchSemanticsNode().boundsInRoot
        val b = onNode(hasContentDescription("Echt, Sonstiges, 15:30–17:00", substring = true) or hasContentDescription("Echt", substring = true)).fetchSemanticsNode().boundsInRoot
        check(a.right <= b.left + 1 || b.right <= a.left + 1) { "$a $b" }
    }

    @Test
    fun timedTasksAreNotReordered() = runComposeUiTest {
        val f = UiFixture()
        for (t in listOf("Call", "A", "B")) {
            f.state.createTask(t, today, null, false)
            waitFor { f.state.ui.value.quests.visibleTasks.any { it.title == t } }
        }
        fun list() = Occurrences.tasksOn(f.state.ui.value.quests, today)
        fun titles() = list().map { it.task.title }
        f.state.scheduleTask(list().first { it.task.title == "Call" }, call)
        waitFor { list().first().task.time != null }
        assertEquals(listOf("Call", "A", "B"), titles())
        f.state.reorderTask(list()[0], null)                           // the timed one stays
        f.state.reorderTask(list()[2], list()[0].task.id)              // B before the timed one: first of the others
        waitFor { titles() == listOf("Call", "B", "A") }
    }

    @Test
    fun moveToOtherDayKeepsTime() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Call", today, null, false)
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        f.state.scheduleTask(f.task(), call)
        waitFor { f.task().task.time == call }
        f.state.moveTask(f.task(), LocalDate(2026, 12, 7))
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 12, 7)).singleOrNull()?.task?.time == call }
    }
}
