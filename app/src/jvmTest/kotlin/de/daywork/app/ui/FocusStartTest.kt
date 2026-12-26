package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** „Fokus starten“ from a reminder or the widget (plan 10, task 1). */
@OptIn(ExperimentalTestApi::class)
class FocusStartTest {
    private val today = LocalDate(2026, 11, 24)

    private fun UiFixture.await(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            Thread.sleep(20)
        }
    }

    private fun UiFixture.timerEvents() = state.ui.value.projection.timers.size

    @Test
    fun startFocusOnAVirtualOccurrenceCreatesItOnce() {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "")
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).any { it.virtual } }
        val virtual = Occurrences.tasksOn(f.state.ui.value.quests, today).single { it.virtual }
        val first = runBlocking { f.state.startFocus(virtual).await() }
        val second = runBlocking { f.state.startFocus(virtual).await() }
        assertNotNull(first)
        assertEquals(first, second)
        val real = f.state.ui.value.quests.visibleTasks.filter { it.recurrence != null && it.occurrence == today }
        assertEquals(1, real.size)
        assertEquals(first, f.state.ui.value.runningTimer?.task)
        assertEquals(1, f.timerEvents())
    }

    @Test
    fun startFocusKeepsARunningTimer() {
        val f = UiFixture()
        f.state.createTask("Bericht", today, null, false)
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        val t = Occurrences.tasksOn(f.state.ui.value.quests, today).single()
        runBlocking { f.state.startFocus(t).await() }
        val started = f.state.ui.value.runningTimer
        assertEquals(t.task.id, runBlocking { f.state.startFocus(t).await() })
        assertEquals(started, f.state.ui.value.runningTimer)
        assertEquals(1, f.timerEvents())
    }

    @Test
    fun startFocusStopsAnotherTimer() {
        val f = UiFixture()
        f.state.createTask("Erste", today, null, false)
        f.state.createTask("Zweite", today, null, false)
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).size == 2 }
        val (a, b) = Occurrences.tasksOn(f.state.ui.value.quests, today).sortedBy { it.task.title }
        runBlocking { f.state.startFocus(a).await() }
        assertEquals(b.task.id, runBlocking { f.state.startFocus(b).await() })
        assertEquals(b.task.id, f.state.ui.value.runningTimer?.task)
        assertEquals(2, f.timerEvents())
    }

    @Test
    fun focusRequestOpensTheFocusView() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Angebot schreiben", today, null, false)
        show(1000) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        f.state.requestFocus(Occurrences.tasksOn(f.state.ui.value.quests, today).single())
        waitFor { f.state.focusRequest.value == null }
        onNodeWithText("PAUSIERT").assertExists()
        onNodeWithText("Starten").assertExists()
    }

    @Test
    fun reminderRowOffersFocus() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Teams-Call", today, null, false)
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        f.state.scheduleTask(Occurrences.tasksOn(f.state.ui.value.quests, today).single(),
            de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(15, 30), kotlinx.datetime.LocalTime(17, 0), 10))
        f.await { f.state.ui.value.quests.visibleTasks.single().time != null }
        val u = f.state.ui.value
        val start = kotlin.time.Instant.parse("2026-11-24T14:30:00Z")   // 15:30 in Berlin
        val r = de.daywork.core.command.TaskReminders.due(u.projection, start - kotlin.time.Duration.parse("20m"), start, u.zone).single()
        var focused = 0
        show(400, 140) { de.daywork.app.ui.tasks.ReminderRow(r, u, start, androidx.compose.ui.Modifier, {}, {}, { focused++ }) }
        onNodeWithText("Fokus starten").performClick()
        waitFor { focused == 1 }
    }

    /** Phone lock screen: a reminder of a task finished meanwhile (e.g. on another device) closes itself. */
    @Test
    fun reminderScreenClosesWhenTheTaskIsDone() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Teams-Call", today, null, false)
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        val t = Occurrences.tasksOn(f.state.ui.value.quests, today).single()
        f.state.scheduleTask(t, de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(15, 30), kotlinx.datetime.LocalTime(17, 0), 10))
        f.await { f.state.ui.value.quests.visibleTasks.single().time != null }
        var gone = 0
        show(400, 400) { de.daywork.app.ui.tasks.ReminderScreen(f.state, t.task.id, today, { gone++ }, {}, {}, {}) }
        onNodeWithText("Teams-Call").assertExists()
        assertEquals(0, gone)
        f.state.setDone(Occurrences.tasksOn(f.state.ui.value.quests, today).single(), true)
        waitFor { gone == 1 }
    }

    /** Review: a second start while the first is still pending was dropped silently (startStop guard). */
    @Test
    fun startFocusWhilePendingStillStarts() {
        // Sync with every action against a slow server: the first start is still pending when the second comes.
        val f = UiFixture(remote = de.daywork.app.FakeRemoteFs(delayMillis = 150), secrets = de.daywork.app.MemorySecretStore().also { it.stored = de.daywork.app.TEST_CREDS })
        f.state.createTask("Erste", today, null, false)
        f.state.createTask("Zweite", today, null, false)
        f.await(20_000) { Occurrences.tasksOn(f.state.ui.value.quests, today).size == 2 }
        val (a, b) = Occurrences.tasksOn(f.state.ui.value.quests, today).sortedBy { it.task.title }
        val first = f.state.startFocus(a)
        val second = f.state.startFocus(b)
        runBlocking { first.await() }
        assertEquals(b.task.id, runBlocking { second.await() })
        assertEquals(b.task.id, f.state.ui.value.runningTimer?.task)
    }

    /** Review: a stale reminder or widget row of a task done meanwhile must not start a timer. */
    @Test
    fun startFocusIgnoresADoneTask() {
        val f = UiFixture()
        f.state.createTask("Bericht", today, null, false)
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        val t = Occurrences.tasksOn(f.state.ui.value.quests, today).single()
        runBlocking { f.state.setDone(t, true).await() }
        assertEquals(null, runBlocking { f.state.startFocus(t).await() })
        assertEquals(0, f.timerEvents())
    }

    /** Review: a stale virtual occurrence whose task was created and deleted meanwhile must not come back. */
    @Test
    fun startFocusDoesNotBringBackADeletedOccurrence() {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "")
        f.await { Occurrences.tasksOn(f.state.ui.value.quests, today).any { it.virtual } }
        val virtual = Occurrences.tasksOn(f.state.ui.value.quests, today).single { it.virtual }
        runBlocking { f.state.startFocus(virtual).await() }
        runBlocking { f.state.stopTimer().await() }
        val real = Occurrences.tasksOn(f.state.ui.value.quests, today).single()
        runBlocking { f.state.deleteTask(real).await() }
        assertEquals(null, runBlocking { f.state.startFocus(virtual).await() })
        assertEquals(1, f.state.ui.value.quests.tasks.size)
        assertEquals(null, f.state.ui.value.runningTimer)
    }
}
