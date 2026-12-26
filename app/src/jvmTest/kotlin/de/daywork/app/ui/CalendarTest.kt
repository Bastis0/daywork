package de.daywork.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.calendar.CalendarScreen
import de.daywork.app.ui.calendar.LogTimeDialog
import de.daywork.app.ui.calendar.TimeEntryDialog
import de.daywork.core.model.EntityId
import kotlinx.datetime.plus
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class CalendarTest {
    private val today = LocalDate(2026, 11, 24)
    private fun t(s: String) = Instant.parse(s)

    private fun UiFixture.entry(title: String, quest: EntityId?, from: String, to: String) {
        state.addTimeEntry(null, title, quest, t(from), t(to), false)
    }

    private fun UiFixture.quest(name: String, work: Boolean = false): EntityId {
        state.createQuest(name, "rocket", null, "", work)
        val end = System.currentTimeMillis() + 5000
        while (state.ui.value.quests.activeQuests.none { it.name == name } && System.currentTimeMillis() < end) Thread.sleep(10)
        return state.ui.value.quests.activeQuests.first { it.name == name }.id
    }

    @Test
    fun weekShowsBlocksAndSums() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG")
        f.entry("Bericht", q, "2026-11-24T08:00:00Z", "2026-11-24T09:30:00Z")
        show(1200, 900) {
            val ui by f.state.ui.collectAsState()
            CalendarScreen(ui, f.state, wide = true, onEntry = {}, onLogTime = {}, onTask = {})
        }
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        onNodeWithText("1,5 h / 20 h Fokuszeit").assertExists()
        onNodeWithContentDescription("Bericht, Cast-NG, 09:00–10:30").assertExists()
        onNodeWithText("Diese Woche").assertExists()
    }

    @Test
    fun phoneShowsOneDay() = runComposeUiTest {
        val f = UiFixture()
        show(400, 800) {
            val ui by f.state.ui.collectAsState()
            CalendarScreen(ui, f.state, wide = false, onEntry = {}, onLogTime = {}, onTask = {})
        }
        onNodeWithContentDescription("Nächster Tag").performClick()
        check(onAllNodesWithText("Mi 25. Nov").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun editEntryChangesTimes() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.entry("Bericht", null, "2026-11-24T08:00:00Z", "2026-11-24T09:00:00Z")
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val timer = f.state.ui.value.projection.timers.single()
        var closed = false
        show(700) {
            val ui by f.state.ui.collectAsState()
            if (!closed) TimeEntryDialog(timer.id, ui, f.state) { closed = true }
        }
        onNodeWithText("10:00").performTextReplacement("10:30")
        onNodeWithText("Speichern").performClick()
        waitFor { f.state.ui.value.projection.timers.single().end == t("2026-11-24T09:30:00Z") }
    }

    @Test
    fun endBeforeStartDisablesSave() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.entry("Bericht", null, "2026-11-24T08:00:00Z", "2026-11-24T09:00:00Z")
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val timer = f.state.ui.value.projection.timers.single()
        show(700) {
            val ui by f.state.ui.collectAsState()
            TimeEntryDialog(timer.id, ui, f.state) {}
        }
        onNodeWithText("10:00").performTextReplacement("09:00")
        onNodeWithText("Das Ende muss nach dem Beginn liegen.").assertExists()
        onNodeWithText("Speichern").assertIsNotEnabled()
    }

    @Test
    fun logTimeCreatesDoneTask() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        var closed = false
        show(700) {
            val ui by f.state.ui.collectAsState()
            if (!closed) LogTimeDialog(ui, f.state, today) { closed = true }
        }
        onNodeWithText("Aufgabe suchen oder neu anlegen").performTextInput("Telefonat")
        onNodeWithText("Neue Aufgabe „Telefonat“ (erledigt)").performClick()
        onNodeWithText("Zeit erfassen", useUnmergedTree = true).let { }
        onNodeWithContentDescription("Zeit erfassen speichern").performClick()
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val task = f.state.ui.value.quests.visibleTasks.single()
        assertTrue(task.done)
        assertEquals("Telefonat", task.title)
        assertEquals(15, (f.state.ui.value.projection.timers.single().let { it.end!! - it.start }).inWholeMinutes)
    }

    @Test
    fun alsoWorkDisabledOnOverlap() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", work = true)
        f.state.addPast(t("2026-11-24T13:00:00Z"), t("2026-11-24T15:00:00Z"), null)
        waitFor { f.state.ui.value.projection.sections.isNotEmpty() }
        show(700) {
            val ui by f.state.ui.collectAsState()
            LogTimeDialog(ui, f.state, today) {}
        }
        onNodeWithText("Aufgabe suchen oder neu anlegen").performTextInput("Telefonat")
        onNodeWithText("Neue Aufgabe „Telefonat“ (erledigt)").performClick()
        onNodeWithText("Cast-NG").performClick()
        onNodeWithText("Überschneidet sich mit erfasster Arbeitszeit.").assertExists()
    }

    @Test
    fun deleteEntryUndo() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.entry("Bericht", null, "2026-11-24T08:00:00Z", "2026-11-24T09:00:00Z")
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val timer = f.state.ui.value.projection.timers.single()
        show(700) {
            val ui by f.state.ui.collectAsState()
            TimeEntryDialog(timer.id, ui, f.state) {}
        }
        onNodeWithText("Löschen").performClick()
        waitFor { f.state.ui.value.projection.timers.isEmpty() && f.state.ui.value.undo != null }
    }

    private fun UiFixture.task(title: String, date: LocalDate, quest: EntityId?) {
        state.createTask(title, date, quest, false)
        pollUntil { state.ui.value.quests.visibleTasks.any { it.title == title } }
    }

    private fun pollUntil(c: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!c() && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    @Test
    fun logTimeListsDayTasksByTopic() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val a = f.quest("Kunde A"); val b = f.quest("Intern")
        f.task("Angebot prüfen", today, a); f.task("Wochenbericht", today, b); f.task("Morgen-Sache", today.plus(1, kotlinx.datetime.DateTimeUnit.DAY), a)
        show(700) { val ui by f.state.ui.collectAsState(); LogTimeDialog(ui, f.state, today) {} }
        onNodeWithText("Aufgaben am ", substring = true).assertExists()
        onNodeWithText("Angebot prüfen").assertExists()
        onNodeWithText("Wochenbericht").assertExists()
        onNodeWithText("Morgen-Sache").assertDoesNotExist()
        onNodeWithText("Angebot prüfen").performClick()
        onNodeWithContentDescription("Zeit erfassen speichern").performClick()
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val timer = f.state.ui.value.projection.timers.single()
        assertEquals(f.state.ui.value.quests.visibleTasks.first { it.title == "Angebot prüfen" }.id, timer.task)
        assertEquals(a, timer.quest)
    }

    @Test
    fun logTimeListFollowsDate() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.task("Gestern-Sache", today.minus(1, kotlinx.datetime.DateTimeUnit.DAY), null)
        show(700) { val ui by f.state.ui.collectAsState(); LogTimeDialog(ui, f.state, today) {} }
        onNodeWithText("Gestern-Sache").assertDoesNotExist()
        onNodeWithText("Keine Aufgaben an diesem Tag").assertExists()
        onNodeWithText("24.11.2026").performTextReplacement("23.11.2026")
        onNodeWithText("Gestern-Sache").assertExists()
        onNodeWithText("23.11.2026").performTextReplacement("xx")
        onNodeWithText("Gestern-Sache").assertDoesNotExist()
        onNodeWithText("Keine Aufgaben an diesem Tag").assertDoesNotExist()
    }

    @Test
    fun logTimeOnRecurringOccurrence() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.state.saveRecurrence(null, "Jour fixe", null, 1, de.daywork.core.model.RepeatUnit.DAY, today, null, de.daywork.core.model.Pin.NONE, "")
        pollUntil { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        show(700) { val ui by f.state.ui.collectAsState(); LogTimeDialog(ui, f.state, today) {} }
        onNodeWithText("Jour fixe").performClick()
        onNodeWithContentDescription("Zeit erfassen speichern").performClick()
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        val task = f.state.ui.value.quests.task(f.state.ui.value.projection.timers.single().task)
        assertEquals("Jour fixe", task?.title)
        assertEquals(today, task?.date)
    }

    /** Review 28.11.2026: a task picked for one day must not be booked when the date changes. */
    @Test
    fun logTimeDateChangeClearsPick() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        f.task("Heute-Sache", today, null)
        show(700) { val ui by f.state.ui.collectAsState(); LogTimeDialog(ui, f.state, today) {} }
        onNodeWithText("Heute-Sache").performClick()
        onNodeWithText("24.11.2026").performTextReplacement("23.11.2026")
        onNodeWithContentDescription("Zeit erfassen speichern").performClick()
        onNodeWithText("Bitte eine Aufgabe wählen", substring = true).assertExists()
        assertTrue(f.state.ui.value.projection.timers.isEmpty())
    }
}
