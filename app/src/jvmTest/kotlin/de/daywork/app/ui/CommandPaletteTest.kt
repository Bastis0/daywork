package de.daywork.app.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class CommandPaletteTest {
    private val today = LocalDate(2026, 11, 24)

    @Test
    fun ctrlKOpensAndEnterRuns() = runComposeUiTest {
        val f = UiFixture()
        show(1000) { AppShell(f.state) }
        waitForIdle()
        onRoot().performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.K); keyUp(Key.CtrlLeft) }
        onNodeWithContentDescription("Befehl oder Aufgabe suchen").performTextInput("plan")
        onNodeWithContentDescription("Befehl oder Aufgabe suchen").performKeyInput { pressKey(Key.Enter) }
        onNode(isSelectable() and hasText("Planen")).assertIsSelected()
    }

    @Test
    fun searchFindsTask() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Steuererklärung", today.plusDays(3), null, false)
        show(1000) { AppShell(f.state) }
        waitFor { f.state.ui.value.quests.visibleTasks.isNotEmpty() }
        onNodeWithContentDescription("Suchen und Befehle").performClick()
        onNodeWithContentDescription("Befehl oder Aufgabe suchen").performTextInput("steuer")
        onNodeWithText("Steuererklärung").performClick()
        onNodeWithText("Titel").assertExists()   // task dialog
    }

    @Test
    fun undoSnackbarRestoresTask() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(1000) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        f.state.deleteTask(Occurrences.tasksOn(f.state.ui.value.quests, today).single())
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isEmpty() }
        onNodeWithText("Rückgängig").performClick()
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
    }

    @Test
    fun keyXMarksHoveredTaskDone() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(1000) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithText("Mail").performMouseInput { moveTo(center) }
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.X) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).single().task.done }
    }

    @Test
    fun plusMenuOnPhone() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onNodeWithContentDescription("Neu anlegen").performClick()
        onNodeWithText("Neue Aufgabe").performClick()
        onNodeWithContentDescription("Neue Aufgabe für heute").performTextInput("Vom Plus")
        onNodeWithContentDescription("Neue Aufgabe für heute").performKeyInput { pressKey(Key.Enter) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
    }

    private fun LocalDate.plusDays(n: Int) = LocalDate.fromEpochDays(toEpochDays() + n)
}
