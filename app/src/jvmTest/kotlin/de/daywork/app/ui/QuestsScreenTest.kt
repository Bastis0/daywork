package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.quests.QuestDialog
import de.daywork.app.ui.quests.QuestsScreen
import de.daywork.app.ui.quests.parseCustomColor
import de.daywork.core.model.QuestColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class QuestsScreenTest {
    private fun UiFixture.quest(name: String, work: Boolean = false) {
        state.createQuest(name, "rocket", null, "", work)
    }

    @Test
    fun metricsAndTiles() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T12:00:00Z")
        f.quest("Alpha"); f.quest("Beta"); f.quest("Gamma")
        waitFor { f.state.ui.value.quests.activeQuests.size == 3 }
        val alpha = f.state.ui.value.quests.activeQuests.first { it.name == "Alpha" }.id
        f.state.completeQuest(f.state.ui.value.quests.activeQuests.first { it.name == "Gamma" }.id)
        f.state.addTimeEntry(null, "x", alpha, Instant.parse("2026-11-24T08:00:00Z"), Instant.parse("2026-11-24T09:30:00Z"), false)
        waitFor { f.state.ui.value.quests.doneQuests.size == 1 && f.state.ui.value.projection.timers.isNotEmpty() }
        show(900) { QuestsScreen(f.state.ui.value, f.state) {} }
        onNodeWithText("Aktiv · 2").assertExists()
        onNodeWithText("Abgeschlossen · 1").assertExists()
        onAllNodesWithText("1,5 h").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        onNodeWithText("Alpha").assertExists()
        onNodeWithText("Abgeschlossen · 1").performClick()
        onNodeWithText("Gamma").assertExists()
    }

    @Test
    fun createQuestWithWorkSwitch() = runComposeUiTest {
        val f = UiFixture()
        var done = false
        show(700) { if (!done) QuestDialog(null, f.state.ui.value, f.state) { done = true } }
        onNodeWithText("Name").performTextInput("Cast-NG")
        onNodeWithText("Zählt als Arbeit").performClick()
        onNodeWithText("Thema erstellen").performClick()
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        val q = f.state.ui.value.quests.activeQuests.single()
        assertEquals("Cast-NG", q.name)
        assertTrue(q.countsAsWork)
        assertEquals(QuestColor.Palette(0), q.color)
    }

    @Test
    fun customColorValidated() {
        assertNull(parseCustomColor("#12345"))
        assertNull(parseCustomColor("12a4ef0"))
        assertEquals(QuestColor.Custom("#12a4ef"), parseCustomColor("#12a4ef"))
        assertEquals(QuestColor.Custom("#12a4ef"), parseCustomColor("12A4EF"))
    }

    @Test
    fun completeMovesToDoneSegment() = runComposeUiTest {
        val f = UiFixture()
        f.quest("Alpha")
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        val q = f.state.ui.value.quests.activeQuests.single()
        show(700) { QuestDialog(q, f.state.ui.value, f.state) {} }
        onNodeWithText("Thema abschließen").performClick()
        waitFor { f.state.ui.value.quests.doneQuests.isNotEmpty() }
    }

    @Test
    fun deleteShowsUndo() = runComposeUiTest {
        val f = UiFixture()
        f.quest("Alpha")
        waitFor { f.state.ui.value.quests.activeQuests.isNotEmpty() }
        val q = f.state.ui.value.quests.activeQuests.single()
        show(700) { QuestDialog(q, f.state.ui.value, f.state) {} }
        onNodeWithText("Thema löschen").performClick()
        waitFor { f.state.ui.value.undo != null }
        assertTrue(f.state.ui.value.quests.activeQuests.isEmpty())
    }

    @Test
    fun emptyState() = runComposeUiTest {
        val f = UiFixture()
        show(700) { QuestsScreen(f.state.ui.value, f.state) {} }
        onNodeWithText("Noch keine Themen").assertExists()
    }

    @Test
    fun clickablesLabelled() = runComposeUiTest {
        val f = UiFixture()
        f.quest("Alpha"); f.quest("Beta")
        waitFor { f.state.ui.value.quests.activeQuests.size == 2 }
        show(900) { QuestsScreen(f.state.ui.value, f.state) {} }
        assertClickablesLabelled()
        onNodeWithContentDescription("„Alpha“ nach hinten").assertExists()
    }
}
