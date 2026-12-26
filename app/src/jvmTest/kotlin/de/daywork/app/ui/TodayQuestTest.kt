package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class TodayQuestTest {
    private val today = LocalDate(2026, 11, 24)

    private fun UiFixture.quest(name: String): de.daywork.core.model.EntityId {
        state.createQuest(name, "rocket", null, "", false)
        waitUntil { state.ui.value.quests.activeQuests.any { it.name == name } }
        return state.ui.value.quests.activeQuests.first { it.name == name }.id
    }

    private fun waitUntil(c: () -> Boolean) { val end = System.currentTimeMillis() + 5000; while (!c() && System.currentTimeMillis() < end) Thread.sleep(10); check(c()) }

    @Test
    fun questHoursHeader() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        val q = f.quest("Cast-NG")
        f.state.addTimeEntry(null, "Bericht", q, Instant.parse("2026-11-24T08:00:00Z"), Instant.parse("2026-11-24T09:15:00Z"), false)
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.todayQuest.isNotEmpty() }
        onNodeWithText("1,3 h heute").assertExists()
    }

    @Test
    fun filterShowsOnlyQuest() = runComposeUiTest {
        val f = UiFixture()
        val a = f.quest("Alpha")
        val b = f.quest("Beta")
        f.state.createTask("Aufgabe A", today, a, false)
        f.state.createTask("Aufgabe B", today, b, false)
        show(400) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).size == 2 }
        onNodeWithContentDescription("Themen filtern").performClick()
        onAllNodesWithText("Alpha").fetchSemanticsNodes().let { check(it.isNotEmpty()) }
        onAllNodesWithText("Alpha")[onAllNodesWithText("Alpha").fetchSemanticsNodes().size - 1].performClick()
        waitForIdle()
        onAllNodesWithText("Aufgabe B").assertCountEquals(0)
        onNodeWithText("Aufgabe A").assertExists()
    }

    @Test
    fun otherHiddenWithEye() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Privat", today, null, false)
        show(400) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithText("Privat").assertExists()
        onNodeWithContentDescription("Sonstiges ausblenden").performClick()
        waitFor { !f.state.ui.value.settings.showOther }
        onAllNodesWithText("Privat").assertCountEquals(0)
    }

    @Test
    fun doneOtherTaskHidden() = runComposeUiTest {
        val f = UiFixture()
        f.state.createTask("Privat", today, null, false)
        show(400) { AppShell(f.state) }
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).isNotEmpty() }
        onNodeWithContentDescription("„Privat“ als erledigt markieren").performClick()
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, today).single().task.done }
        onAllNodesWithText("Privat").assertCountEquals(0)
    }

    @Test
    fun questBlockInTimeline() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        val q = f.quest("Cast-NG")
        f.state.addTimeEntry(null, "Bericht", q, Instant.parse("2026-11-24T08:00:00Z"), Instant.parse("2026-11-24T08:45:00Z"), false)
        show(900) { AppShell(f.state) }
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        waitForIdle()
        val desc = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsProperties.ContentDescription] }
        assertTrue(desc.any { it.contains("Cast-NG 09:00–09:45") }, desc.toString())
    }

    @Test
    fun emptyState() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onNodeWithText("Noch keine Aufgaben für heute").assertExists()
    }
}
