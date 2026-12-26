package de.daywork.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.input.key.Key
import de.daywork.app.ui.tasks.SwipeRow
import de.daywork.app.ui.tasks.TaskCard
import de.daywork.app.ui.tasks.TaskDialog
import de.daywork.app.ui.tasks.TaskInput
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.app.ui.tasks.swipeResult
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class TaskUiTest {
    private val today = LocalDate(2026, 11, 24)

    private fun UiFixture.tasks() = Occurrences.tasksOn(state.ui.value.quests, today)

    @androidx.compose.runtime.Composable
    private fun Cards(f: UiFixture, swipe: Boolean = false) {
        val ui by f.state.ui.collectAsState()
        val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
        Column {
            TaskInput("Aufgabe hinzufügen…", requireQuest = false, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> f.state.createTask(t, today, q, top) },
                onCreateQuest = { n -> f.state.createQuest(n, "rocket", null, "", false) })
            for (t in Occurrences.tasksOn(ui.quests, today)) {
                SwipeRow(swipe, onRight = { actions.setDone(t, true) }, onLeft = { actions.moveTomorrow(t, today) }) { TaskCard(t, ui, actions) }
            }
        }
    }

    @Test
    fun cardShowsQuestChipAndTimer() = runComposeUiTest {
        val f = UiFixture()
        f.state.createQuest("Cast-NG", "rocket", null, "", true)
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        f.state.createTask("Bericht", today, f.state.ui.value.quests.activeQuests.single().id, false)
        show(500) { Cards(f) }
        waitFor { f.tasks().isNotEmpty() }
        onNodeWithText("Cast-NG").assertExists()
        onNodeWithContentDescription("Timer für „Bericht“ starten").performClick()
        waitFor { f.state.ui.value.runningTimer != null }
        assertEquals(f.state.ui.value.running != null, true)   // work quest starts work
        onNodeWithContentDescription("Timer für „Bericht“ stoppen").performClick()
        waitFor { f.state.ui.value.runningTimer == null }
    }

    @Test
    fun tapCheckMarksDone() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(500) { Cards(f) }
        waitFor { f.tasks().isNotEmpty() }
        onNodeWithContentDescription("„Mail“ als erledigt markieren").performClick()
        waitFor { f.tasks().single().task.done }
    }

    @Test
    fun hashPickerAssignsQuest() = runComposeUiTest {
        val f = UiFixture()
        f.state.createQuest("Cast-NG", "rocket", null, "", false)
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        show(500) { Cards(f) }
        onNodeWithContentDescription("Aufgabe hinzufügen…").performTextInput("Bericht #cas")
        onNodeWithText("Cast-NG").performClick()
        onNodeWithContentDescription("Aufgabe hinzufügen…").performKeyInput { pressKey(Key.Enter) }
        waitFor { f.tasks().isNotEmpty() }
        val t = f.tasks().single().task
        assertEquals("Bericht", t.title)
        assertEquals(f.state.ui.value.quests.activeQuests.single().id, t.quest)
    }

    @Test
    fun requireQuestOpensPicker() = runComposeUiTest {
        val f = UiFixture()
        f.state.createQuest("Cast-NG", "rocket", null, "", false)
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        show(500) {
            val ui by f.state.ui.collectAsState()
            TaskInput("Aufgabe zu einem Thema hinzufügen…", requireQuest = true, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> f.state.createTask(t, today, q, top) }, onCreateQuest = { })
        }
        onNodeWithContentDescription("Aufgabe zu einem Thema hinzufügen…").performTextInput("Bericht")
        onNodeWithContentDescription("Aufgabe zu einem Thema hinzufügen…").performKeyInput { pressKey(Key.Enter) }
        onNodeWithText("Wähle mit # ein Thema aus.").assertExists()
        onNodeWithText("Cast-NG").assertExists()
        assertEquals(0, f.tasks().size)
    }

    @Test
    fun menuMoveTomorrow() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(500) { Cards(f) }
        waitFor { f.tasks().isNotEmpty() }
        onNodeWithContentDescription("Aktionen für „Mail“").performClick()
        onNodeWithText("Auf morgen").performClick()
        waitFor { f.tasks().isEmpty() }
        assertEquals(1, Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).size)
    }

    @Test
    fun swipeRightMarksDone() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        show(380) { Cards(f, swipe = true) }
        waitFor { f.tasks().isNotEmpty() }
        onNodeWithText("Mail").performTouchInput { swipeRight() }
        waitFor { f.tasks().single().task.done }
    }

    @Test
    fun swipeThreshold() {
        assertEquals(1, swipeResult(140f, 380f))
        assertEquals(0, swipeResult(100f, 380f))
        assertEquals(-1, swipeResult(-200f, 380f))
    }

    @Test
    fun dialogAutosavesTitle() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        waitFor { f.tasks().isNotEmpty() }
        val ref = f.tasks().single()
        var closed = false
        show(700) {
            val ui by f.state.ui.collectAsState()
            val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
            if (!closed) TaskDialog(ref, ui, f.state, actions, {}, {}) { closed = true }
        }
        onNodeWithText("Mail").performTextReplacement("Mail an Anna")
        mainClock.advanceTimeBy(800)
        waitFor { f.tasks().single().task.title == "Mail an Anna" }
    }

    @Test
    fun hintShownAndDismissed() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        waitFor { f.tasks().isNotEmpty() }
        val t = f.tasks().single().task
        // Two concurrent changes from different devices with the same base (written into another device's folder).
        HintSeeder.concurrentTitles(f, t, "A-Titel", "B-Titel")
        waitFor { f.state.ui.value.quests.hints.isNotEmpty() }
        show(700) {
            val ui by f.state.ui.collectAsState()
            val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
            TaskDialog(f.tasks().single(), ui, f.state, actions, {}, {}) {}
        }
        onNodeWithText("Auf einem anderen Gerät gleichzeitig geändert. Überschrieben wurde: A-Titel").assertExists()
        onNodeWithText("OK").performClick()
        waitFor { f.state.ui.value.settings.seenHints.isNotEmpty() }
    }

    @Test
    fun clickablesLabelled() = runComposeUiTest {
        val f = UiFixture()
        f.state.createQuest("Cast-NG", "rocket", null, "", false)
        f.state.createTask("Mail", today, null, false)
        show(500) { Cards(f) }
        waitFor { f.tasks().isNotEmpty() }
        assertClickablesLabelled()
    }

    @Test
    fun newQuestFromHashIsAssigned() = runComposeUiTest {
        val f = UiFixture()
        show(500) {
            val ui by f.state.ui.collectAsState()
            TaskInput("Aufgabe zu einem Thema hinzufügen…", requireQuest = true, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> f.state.createTask(t, today, q, top) },
                onCreateQuest = { n -> f.state.createQuest(n, "rocket", null, "", false) })
        }
        onNodeWithContentDescription("Aufgabe zu einem Thema hinzufügen…").performTextInput("Bericht #CastNG")
        onNodeWithText("Neues Thema „CastNG“").performClick()
        onNodeWithContentDescription("Aufgabe zu einem Thema hinzufügen…").performKeyInput { pressKey(Key.Enter) }
        waitFor { f.tasks().isNotEmpty() }
        val t = f.tasks().single().task
        assertEquals("Bericht", t.title)
        assertEquals("CastNG", f.state.ui.value.quests.quest(t.quest)?.name)
    }

    /** Bastian 24.11.2026: double tap on a task opens the focus mode (phone, tablet). */
    @Test
    fun doubleTapOpensFocusOnTouchDevices() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        waitFor { f.tasks().isNotEmpty() }
        var opened = 0
        var focused = 0
        val actions = de.daywork.app.ui.tasks.TaskActions({ opened++ }, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, { focused++ })
        show(500) {
            androidx.compose.runtime.CompositionLocalProvider(de.daywork.app.platform.LocalTouch provides true) { TaskCard(f.tasks().single(), f.state.ui.value, actions) }
        }
        onNodeWithText("Mail").performTouchInput { doubleClick() }
        waitFor { focused == 1 }
        assertEquals(0, opened)
        onNodeWithText("Mail").performTouchInput { click() }
        mainClock.advanceTimeBy(1_000)
        waitFor { opened == 1 }
        assertEquals(1, focused)
    }

    @Test
    fun singleClickOpensAtOnceOnDesktop() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Mail", today, null, false)
        waitFor { f.tasks().isNotEmpty() }
        var opened = 0
        val actions = de.daywork.app.ui.tasks.TaskActions({ opened++ }, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {})
        show(500) { TaskCard(f.tasks().single(), f.state.ui.value, actions) }
        onNodeWithText("Mail").performClick()
        assertEquals(1, opened)
    }
}
