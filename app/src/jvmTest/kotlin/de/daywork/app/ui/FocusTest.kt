package de.daywork.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.focus.FocusScreen
import de.daywork.app.ui.focus.focusTask
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class FocusTest {
    private val today = LocalDate(2026, 11, 24)

    private fun androidx.compose.ui.test.ComposeUiTest.focus(f: UiFixture, onClose: () -> Unit = {}) = show(800) {
        val ui by f.state.ui.collectAsState()
        val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
        val start = focusTask(ui.quests, ui.runningTimer, ui.today.date)
        FocusScreen(start, ui, f.state, actions, onClose)
    }

    @Test
    fun startPauseResume() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Bericht", today, null, false)
        focus(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithText("PAUSIERT").assertExists()
        onNodeWithText("Starten").performClick()
        waitFor { f.state.ui.value.runningTimer != null }
        onNodeWithText("LÄUFT").assertExists()
        onNodeWithText("Pausieren").performClick()
        waitFor { f.state.ui.value.runningTimer == null }
        onNodeWithText("Fortsetzen").assertExists()
    }

    /** Bastian 23.11.2026: after a pause the focus screen showed 0:00, and the card started again at 0:00. */
    @Test
    fun timeContinuesAfterPause() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Bericht", today, null, false)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        val task = Occurrences.tasksOn(f.state.ui.value.quests, today).single()
        f.state.startTimer(task)
        waitFor { f.state.ui.value.runningTimer != null }
        f.clock.now += 12.minutes
        f.state.stopTimer()
        waitFor { f.state.ui.value.runningTimer == null }
        focus(f)
        onNodeWithText("12:00").assertExists()
        onNodeWithText("Fortsetzen").performClick()
        waitFor { f.state.ui.value.runningTimer != null }
        f.clock.now += 3.minutes
        f.state.tick()
        waitFor { f.state.ui.value.runningTimer!!.let { f.state.ui.value.now - it.start } >= 3.minutes }
        waitFor { onAllNodes(hasText("15:0", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun completeJumpsToNext() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Erste", today, null, false)
        f.state.createTask("Zweite", today, null, false)
        focus(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).size == 2 }
        onNodeWithText("Erste").assertExists()
        onNodeWithText("Starten").performClick()
        waitFor { f.state.ui.value.runningTimer != null }
        onNodeWithText("Abschließen").performClick()
        waitFor { f.state.ui.value.runningTimer == null && Occurrences.tasksOn(f.state.ui.value.quests, today).any { it.task.done } }
        onNodeWithText("Zweite").assertExists()
        onNodeWithText("PAUSIERT").assertExists()
    }

    @Test
    fun allDone() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Einzige", today, null, false)
        focus(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithText("Abschließen").performClick()
        onNodeWithText("Alles erledigt").assertExists()
    }

    @Test
    fun escCloses() = runComposeUiTest {
        val f = UiFixture()
        var closed = false
        focus(f) { closed = true }
        onNodeWithText("Keine offene Aufgabe für heute").assertExists()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitFor { closed }
        assertTrue(closed)
    }
}
