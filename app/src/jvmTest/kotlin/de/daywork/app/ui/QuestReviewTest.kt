package de.daywork.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.review.QuestReviewScreen
import de.daywork.core.model.EntityId
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class QuestReviewTest {
    private fun t(s: String) = Instant.parse(s)

    private fun UiFixture.quest(name: String, work: Boolean): EntityId {
        state.createQuest(name, "rocket", null, "", work)
        val end = System.currentTimeMillis() + 5000
        while (state.ui.value.quests.activeQuests.none { it.name == name } && System.currentTimeMillis() < end) Thread.sleep(10)
        return state.ui.value.quests.activeQuests.first { it.name == name }.id
    }

    private fun androidx.compose.ui.test.ComposeUiTest.review(f: UiFixture) = show(1000, 1400) {
        val ui by f.state.ui.collectAsState()
        QuestReviewScreen(ui, wide = true)
    }

    @Test
    fun cardsShowGoalPercent() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", false)
        f.state.addTimeEntry(null, "x", q, t("2026-11-24T08:00:00Z"), t("2026-11-24T10:06:00Z"), false)
        review(f)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        onNodeWithText("2,1 h / 20 h").assertExists()
        onNodeWithText("10 % des Ziels").assertExists()
    }

    @Test
    fun plannedSideCard() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", true)
        f.state.addPast(t("2026-11-24T08:00:00Z"), t("2026-11-24T11:00:00Z"), null)
        f.state.addTimeEntry(null, "x", q, t("2026-11-24T08:00:00Z"), t("2026-11-24T09:00:00Z"), false)
        review(f)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() && f.state.ui.value.projection.sections.isNotEmpty() }
        onNodeWithText("33 % geplant · 67 % Nebentätigkeiten").assertExists()
    }

    @Test
    fun plannedHiddenWithoutWork() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", false)
        f.state.addTimeEntry(null, "x", q, t("2026-11-24T08:00:00Z"), t("2026-11-24T09:00:00Z"), false)
        review(f)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        assertTrue(onAllNodesWithText("Geplant / Nebentätigkeiten").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun chartsHaveTextAlternative() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", false)
        f.state.addTimeEntry(null, "x", q, t("2026-11-24T08:00:00Z"), t("2026-11-24T09:00:00Z"), false)
        review(f)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        waitForIdle()
        val desc = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsProperties.ContentDescription] }
        assertTrue(desc.any { it.contains("Di: 1,0 h") }, desc.toString())
        assertTrue(desc.any { it.contains("Cast-NG: 1:00") }, desc.toString())
    }

    @Test
    fun emptyWeek() = runComposeUiTest {
        val f = UiFixture()
        review(f)
        onNodeWithText("In dieser Woche wurde keine Fokuszeit erfasst.").assertExists()
    }

    @Test
    fun tabsSwitch() = runComposeUiTest {
        val f = UiFixture()
        show(1000) { AppShell(f.state) }
        onNodeWithText("Rückblick").performClick()
        onNodeWithText("Themen", useUnmergedTree = true).let { }
        onAllNodesWithText("Themen").fetchSemanticsNodes().let { check(it.isNotEmpty()) }
        onAllNodesWithText("Themen")[onAllNodesWithText("Themen").fetchSemanticsNodes().size - 1].performClick()
        onNodeWithText("Wochenrückblick").assertExists()
    }

    /** Bastian 28.11.2026: hours above the focus bars, like „Arbeitszeit pro Tag“. */
    @Test
    fun focusBarsShowHours() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", false)
        f.state.addTimeEntry(null, "x", q, t("2026-11-24T08:00:00Z"), t("2026-11-24T10:15:00Z"), false)
        review(f)
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() }
        assertTrue(onAllNodesWithText("2:15").fetchSemanticsNodes().size >= 2)   // above the bar and in the task row
    }

    /** Bastian 28.11.2026: per task planned vs. recorded, grouped under its topic; a series appears once with (n×). */
    @Test
    fun taskTablePlannedVsRecorded() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T15:00:00Z")
        val q = f.quest("Cast-NG", false)
        val day = kotlinx.datetime.LocalDate(2026, 11, 24)
        f.state.createTask("Mapping prüfen", day, q, false)
        waitFor { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).isNotEmpty() }
        val task = de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).single()
        f.state.scheduleTask(task, de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(13, 0), kotlinx.datetime.LocalTime(14, 30)))
        f.state.addTimeEntry(task.task.id, null, q, t("2026-11-24T08:00:00Z"), t("2026-11-24T09:00:00Z"), false)
        f.state.saveRecurrence(null, "Jour fixe", q, 1, de.daywork.core.model.RepeatUnit.DAY, kotlinx.datetime.LocalDate(2026, 11, 25), kotlinx.datetime.LocalDate(2026, 11, 27), de.daywork.core.model.Pin.NONE, "", de.daywork.app.state.TimeEdit(de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(9, 0), kotlinx.datetime.LocalTime(9, 20))))
        waitFor { f.state.ui.value.projection.timers.isNotEmpty() && f.state.ui.value.quests.recurrences.isNotEmpty() }
        review(f)
        onNodeWithText("Mapping prüfen").assertExists()
        onNodeWithText("1:30").assertExists()       // planned
        onNodeWithText("−0:30").assertExists()      // recorded 1:00
        onNodeWithText("Jour fixe (3×)").assertExists()
    }
}
