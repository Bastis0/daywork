package de.daywork.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.tasks.TaskDialog
import de.daywork.app.ui.tasks.TaskInput
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.datetime.LocalDate

/** Final review of plan 5: each test reproduces a finding. */
@OptIn(ExperimentalTestApi::class)
class ReviewFixesTest {
    private val today = LocalDate(2026, 11, 24)
    private fun UiFixture.tasks() = Occurrences.tasksOn(state.ui.value.quests, today)

    /** C1: letters typed into a task input must not switch views or act on the hovered task. */
    @Test
    fun lettersInInputAreNotShortcuts() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(1000) { AppShell(f.state) }
        waitFor { f.tasks().isNotEmpty() }
        onNodeWithText("Mail").performMouseInput { moveTo(center) }
        val input = onNodeWithContentDescription("Aufgabe hinzufügen…")
        input.performClick()
        input.performKeyInput { pressKey(Key.P); pressKey(Key.X); pressKey(Key.Spacebar) }
        waitForIdle()
        onNode(isSelectable() and hasText("Heute")).assertIsSelected()
        assertFalse(f.tasks().single().task.done)
        assertEquals(null, f.state.ui.value.runningTimer)
    }

    /** I2: closing an unedited dialog must not write its stale values over another device's change. */
    @Test
    fun dialogDoesNotRevertOtherChanges() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Alt", today, null, false)
        waitFor { f.tasks().isNotEmpty() }
        val ref = f.tasks().single()
        var open = true
        show(700) {
            val ui by f.state.ui.collectAsState()
            val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
            if (open) TaskDialog(ref, ui, f.state, actions, {}, {}) { open = false }
        }
        f.state.changeTask(ref, title = "Von anderem Gerät", description = "neu")
        waitFor { f.tasks().single().task.title == "Von anderem Gerät" }
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Schließen").performClick()
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        Thread.sleep(300)
        assertEquals("Von anderem Gerät", f.tasks().single().task.title)
        assertEquals("neu", f.tasks().single().task.description)
    }

    /** I6a: with no quests, Enter on "Mail #" must not append more `#`. */
    @Test
    fun noRepeatedHash() = runComposeUiTest {
        val f = UiFixture()
        show(500) {
            val ui by f.state.ui.collectAsState()
            TaskInput("Aufgabe zu einem Thema hinzufügen…", requireQuest = true, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> f.state.createTask(t, today, q, top) }, onCreateQuest = { })
        }
        val input = onNodeWithContentDescription("Aufgabe zu einem Thema hinzufügen…")
        input.performTextInput("Mail")
        input.performKeyInput { pressKey(Key.Enter) }
        input.performKeyInput { pressKey(Key.Enter) }
        input.performKeyInput { pressKey(Key.Enter) }
        onNodeWithText("Mail #").assertExists()
    }

    /** I6b: Enter with an unknown `#word` must not create a quest silently. */
    @Test
    fun enterDoesNotCreateQuest() = runComposeUiTest {
        val f = UiFixture()
        var created = 0
        show(500) {
            val ui by f.state.ui.collectAsState()
            TaskInput("Aufgabe hinzufügen…", requireQuest = false, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> f.state.createTask(t, today, q, top) }, onCreateQuest = { created++ })
        }
        val input = onNodeWithContentDescription("Aufgabe hinzufügen…")
        input.performTextInput("Ticket #123 prüfen")
        input.performKeyInput { pressKey(Key.Enter) }
        waitFor { f.tasks().isNotEmpty() }
        assertEquals("Ticket #123 prüfen", f.tasks().single().task.title)
        assertEquals(0, created)
    }
}
