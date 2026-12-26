package de.daywork.app.ui

import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import de.daywork.app.TEST_CREDS
import de.daywork.app.ui.work.WorkCard
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class WorkCardTest {
    @Test
    fun showsWeekAndMonthTiles() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T07:00:00Z")
        f.state.start(Place.OFFICE)
        waitFor { f.state.ui.value.running != null }
        f.clock.now = Instant.parse("2026-11-24T09:00:00Z")
        f.state.stop()
        waitFor { f.state.ui.value.running == null && f.state.ui.value.week.istMinutes == 120 }
        show(1000) { AppShell(f.state) }
        // Whole week's Soll (Mon–Fri 8 h), the difference only up to today (Mon + Tue = 16:00), one sentence for screen readers.
        onNodeWithContentDescription("Woche: 2:00 von 40:00, bis heute −14:00, 5 Prozent geschafft").assertExists()
        // November 2026: 21 workdays = 168:00, 17 of them up to the 24th = 136:00.
        onNodeWithContentDescription("Monat: 2:00 von 168:00, bis heute −134:00, 1 Prozent geschafft").assertExists()
    }

    @Test
    fun tileWithZeroSollShowsEmptyBar() = runComposeUiTest {
        assertEquals(0f, de.daywork.app.ui.work.tileProgress(90, 0))
        assertEquals(0f, de.daywork.app.ui.work.tileProgress(0, 0))
        assertEquals(1f, de.daywork.app.ui.work.tileProgress(500, 480))
        assertEquals(0.5f, de.daywork.app.ui.work.tileProgress(240, 480))
        show(400) { de.daywork.app.ui.work.PeriodTile("Woche", 90, 0, 0, de.daywork.app.settings.HourFormat.CLOCK) }
        onNodeWithContentDescription("Woche: 1:30 von 0:00, bis heute ±0:00, 0 Prozent geschafft", substring = true).assertExists()
        val bar = onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f, bar.current)
    }

    @Test
    fun cardShowsStartButtonsWhenStopped() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onNodeWithContentDescription("Arbeit im Büro starten").assertExists()
        onNodeWithContentDescription("Arbeit im Homeoffice starten").performClick()
        waitFor { f.state.ui.value.running != null }
        assertEquals(Place.HOME, f.state.ui.value.running!!.place)
        onNodeWithContentDescription("Arbeit stoppen").assertExists()
        onNodeWithText("läuft seit 08:00 · Homeoffice").assertExists()
    }

    @Test
    fun stopEndsSection() = runComposeUiTest {
        val f = UiFixture()
        f.state.start(Place.OFFICE)
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.running != null }
        f.clock.now = Instant.parse("2026-11-24T09:00:00Z")
        onNodeWithContentDescription("Arbeit stoppen").performClick()
        waitFor { f.state.ui.value.running == null }
        assertEquals(120, f.state.ui.value.today.workMinutes)
    }

    @Test
    fun cardDiffHasSignNotOnlyColor() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onAllNodesWithText("−8:00").fetchSemanticsNodes().isNotEmpty().let { check(it) { "signed diff missing" } }
    }

    @Test
    fun pendingDisablesButtons() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveCredentials(TEST_CREDS)
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.sync.configured && !f.state.ui.value.sync.running }
        f.remote.delayMillis = 1500
        onNodeWithContentDescription("Arbeit im Büro starten").performClick()
        waitFor { f.state.ui.value.pending }
        onNodeWithContentDescription("Arbeit im Homeoffice starten").assertIsNotEnabled()
        waitFor(20_000) { !f.state.ui.value.pending }
        assertEquals(1, f.state.ui.value.projection.sections.size)
    }

    @Test
    fun touchTargetsAtLeast48dp() = runComposeUiTest {
        val f = UiFixture()
        show(400) { WorkCard(f.state.ui.value, collapsed = false, onStart = {}, onStop = {}, onOpenDay = {}, onAddWork = {}) }
        onNodeWithContentDescription("Arbeit im Büro starten").assertHeightIsAtLeast(48.dp)
        onNodeWithContentDescription("Arbeit im Homeoffice starten").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun lateReminderBannerOffersStop() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T17:00:00Z")
        f.state.start(Place.OFFICE)
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.running != null }
        f.clock.now = Instant.parse("2026-11-24T21:10:00Z")
        f.state.tick()
        waitFor { f.state.ui.value.banner != null }
        onNodeWithText("Arbeitest du noch?").assertExists()
        onNodeWithText("Ja, weiter").performClick()
        waitFor { f.state.ui.value.banner == null }
    }

    @Test
    fun todayShowsTimeline() = runComposeUiTest {
        val f = UiFixture()
        f.state.start(Place.OFFICE)
        f.clock.now = Instant.parse("2026-11-24T09:15:00Z")
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.running != null }
        f.state.tick()
        waitForIdle()
        onNodeWithContentDescription("Arbeit seit 08:00", substring = true).assertExists()
        assertClickablesLabelled()
    }

    @Test
    fun addWorkOpensDialogAndNeedsNoTopic() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-24T16:30:00Z")
        f.state.tick()
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.now == f.clock.now }
        onNodeWithText("+ Arbeit nachtragen").performClick()
        onNodeWithText("24.11.2026").assertExists()
        onNodeWithText("Beginn").performTextInput("13")
        onNodeWithText("Ende").performTextInput("17")
        onNodeWithText("Speichern").performClick()
        waitFor { f.state.ui.value.projection.sections.size == 1 }
        assertEquals(240, f.state.ui.value.today.workMinutes)
        assertEquals(0, f.state.ui.value.quests.visibleTasks.size)
    }

    @Test
    fun collapsedCardHasNoAddWork() = runComposeUiTest {
        val f = UiFixture()
        show(400) { WorkCard(f.state.ui.value, collapsed = true, onStart = {}, onStop = {}, onOpenDay = {}, onAddWork = {}) }
        onNodeWithText("+ Arbeit nachtragen").assertDoesNotExist()
    }

    @Test
    fun addWorkFitsOnNarrowPhone() = runComposeUiTest {
        val f = UiFixture()
        show(320) { WorkCard(f.state.ui.value, collapsed = false, onStart = {}, onStop = {}, onOpenDay = {}, onAddWork = {}) }
        onNodeWithText("+ Arbeit nachtragen").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val b = onNodeWithText("+ Arbeit nachtragen").getUnclippedBoundsInRoot()
        check(b.left >= 0.dp && b.right <= 320.dp) { "$b" }
    }
}
