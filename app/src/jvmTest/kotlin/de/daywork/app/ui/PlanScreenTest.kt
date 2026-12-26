package de.daywork.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import de.daywork.app.ui.plan.PlanScreen
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalTestApi::class)
class PlanScreenTest {
    private val today = LocalDate(2026, 11, 24)

    private fun androidx.compose.ui.test.ComposeUiTest.plan(f: UiFixture, onRecurring: () -> Unit = {}) = show(1100) {
        val ui by f.state.ui.collectAsState()
        val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
        PlanScreen(ui, f.state, actions, wide = true, onRecurring = onRecurring)
    }

    @Test
    fun todayColumnMarked() = runComposeUiTest {
        val f = UiFixture()
        plan(f)
        onNodeWithContentDescription("Di 24. Nov, heute, 0 Aufgaben").assertExists()
    }

    @Test
    fun addTaskInColumn() = runComposeUiTest {
        val f = UiFixture()
        plan(f)
        onNodeWithContentDescription("Aufgabe hinzufügen am Mi 25.").performTextInput("Plan-Aufgabe")
        onNodeWithContentDescription("Aufgabe hinzufügen am Mi 25.").performKeyInput { pressKey(Key.Enter) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).isNotEmpty() }
    }

    @Test
    fun virtualRecurringShown() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveRecurrence(null, "Wochenbericht", null, 1, RepeatUnit.DAY, today, null, Pin.NONE, "")
        plan(f)
        waitFor { f.state.ui.value.quests.recurrences.isNotEmpty() }
        onAllNodesWithText("Wochenbericht").fetchSemanticsNodes().let { check(it.size >= 2) }
    }

    @Test
    fun recurringButtonOpens() = runComposeUiTest {
        val f = UiFixture()
        var opened = false
        plan(f) { opened = true }
        onNodeWithText("Wiederkehrende Aufgaben").performClick()
        waitFor { opened }
    }

    @Test
    fun dragMovesToNextDay() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Zieh mich", today, null, false)
        plan(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        waitForIdle()
        val width = de.daywork.app.ui.plan.planColumnWidth((1100 - 24).dp, 8.dp).value + 8   // column + spacing
        onNodeWithText("Zieh mich").performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(width * density / 2, 0f)); moveBy(Offset(width * density / 2, 0f))
            up()
        }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).isNotEmpty() }
        assertEquals(0, Occurrences.tasksOn(f.state.ui.value.quests, today).size)
    }

    @Test
    fun doneGroupCollapsed() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Fertig", today, null, false)
        plan(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        f.state.setDone(Occurrences.tasksOn(f.state.ui.value.quests, today).single(), true)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).single().task.done }
        onNodeWithText("Erledigt · 1").assertExists()
        onAllNodesWithText("Fertig").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        onNodeWithText("Erledigt · 1").performClick()
        onNodeWithText("Fertig").assertExists()
    }

    /** Bastian 22.11.2026: with the mouse, dragging did nothing; desktop drags at the handle right away. */
    @Test
    fun mouseDragAtHandle() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Zieh mich", today, null, false)
        plan(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        waitForIdle()
        val width = de.daywork.app.ui.plan.planColumnWidth((1100 - 24).dp, 8.dp).value + 8
        onNodeWithContentDescription("„Zieh mich“ verschieben").performMouseInput {
            moveTo(center); press(); moveBy(Offset(width * density / 2, 0f)); moveBy(Offset(width * density / 2, 0f)); release()
        }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).isNotEmpty() }
    }

    /** Bastian 28.11.2026: the whole week Mo–So, weekdays always in the same place; arrows by week. */
    @Test
    fun wideShowsMondayToSunday() = runComposeUiTest {
        val f = UiFixture()
        plan(f)
        for (d in listOf("Mo 23. Nov", "Di 24. Nov, heute", "So 29. Nov")) onNode(androidx.compose.ui.test.hasContentDescription(d, substring = true)).assertIsDisplayed()
        onNode(androidx.compose.ui.test.hasContentDescription("So 22. Nov", substring = true)).assertDoesNotExist()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 30. Nov", substring = true)).assertDoesNotExist()
        onNodeWithContentDescription("Spätere Tage").performClick()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 30. Nov", substring = true)).assertIsDisplayed()
        onNodeWithContentDescription("Spätere Tage").performClick()
        onNodeWithText("Diese Woche").performClick()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 23. Nov", substring = true)).assertIsDisplayed()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 7. Dez", substring = true)).assertDoesNotExist()
    }

    @Test
    fun phoneOpensTodayStepsMondays() = runComposeUiTest {
        val f = UiFixture()
        show(400) {
            val ui by f.state.ui.collectAsState()
            val actions = rememberTaskActions(f.state, { f.state.ui.value }, {}, {}, {}, {})
            PlanScreen(ui, f.state, actions, wide = false, onRecurring = {})
        }
        onNode(androidx.compose.ui.test.hasContentDescription("Di 24. Nov, heute", substring = true)).assertIsDisplayed()
        onNodeWithContentDescription("Spätere Tage").performClick()
        waitForIdle()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 30. Nov", substring = true)).assertIsDisplayed()
        onNodeWithContentDescription("Frühere Tage").performClick()
        waitForIdle()
        onNode(androidx.compose.ui.test.hasContentDescription("Mo 23. Nov", substring = true)).assertIsDisplayed()
    }

    /** Review 28.11.2026: columns of a week shown before stayed registered, a drop could land in another week. */
    @Test
    fun dragAfterWeekStepLandsInShownWeek() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Zieh mich", today, null, false)
        plan(f)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithContentDescription("Spätere Tage").performClick(); waitForIdle()
        onNodeWithContentDescription("Frühere Tage").performClick(); waitForIdle()
        val width = de.daywork.app.ui.plan.planColumnWidth((1100 - 24).dp, 8.dp).value + 8
        onNodeWithContentDescription("„Zieh mich“ verschieben").performMouseInput {
            moveTo(center); press(); moveBy(Offset(width * density / 2, 0f)); moveBy(Offset(width * density / 2, 0f)); release()
        }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isEmpty() }
        assertEquals(1, Occurrences.tasksOn(f.state.ui.value.quests, LocalDate(2026, 11, 25)).size)
    }

    /** Review 28.11.2026: narrow cards must keep the topic name and the conflict marker. */
    @Test
    fun narrowCardShowsTopicAndHint() = runComposeUiTest {
        val f = UiFixture()
        f.state.createQuest("Kunde A", "rocket", null, "", false)
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        f.state.createTask("Mail", today, f.state.ui.value.quests.activeQuests.single().id, false)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        HintSeeder.concurrentTitles(f, Occurrences.tasksOn(f.state.ui.value.quests, today).single().task, "A-Titel", "B-Titel")
        waitFor { f.state.ui.value.quests.hints.isNotEmpty() }
        plan(f)
        onNodeWithText("Kunde A").assertExists()
        onNodeWithContentDescription("Auf einem anderen Gerät", substring = true).assertExists()
    }
}
