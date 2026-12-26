package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assert
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import de.daywork.app.settings.AppLayout
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LayoutsTest {
    private val areas = listOf("Heute", "Planen", "Kalender", "Themen", "Rückblick")

    @Test
    fun classicIsDefault() = runComposeUiTest {
        val f = UiFixture()
        assertEquals(AppLayout.CLASSIC, f.state.ui.value.settings.layout)
        show(1200) { AppShell(f.state) }
        for (a in areas) onNode(isSelectable() and hasText(a)).assertExists()
    }

    @Test
    fun bandShowsBlocks() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = kotlin.time.Instant.parse("2026-11-24T11:00:00Z")
        f.state.addPast(kotlin.time.Instant.parse("2026-11-24T07:00:00Z"), kotlin.time.Instant.parse("2026-11-24T09:00:00Z"), de.daywork.core.model.Place.OFFICE)
        val day = kotlinx.datetime.LocalDate(2026, 11, 24)
        f.state.createTask("Testlauf", day, null, false)
        waitFor { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).isNotEmpty() }
        f.state.scheduleTask(de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).single(),
            de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(13, 0), kotlinx.datetime.LocalTime(14, 30)))
        waitFor { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).single().task.time != null && f.state.ui.value.today.workMinutes == 120 }
        show(1000) { de.daywork.app.ui.layout.DayBand(f.state.ui.value, compact = false, onEntry = {}) }
        onNode(androidx.compose.ui.test.hasContentDescription("Arbeit 08:00–10:00", substring = true)).assertExists()
        onNode(androidx.compose.ui.test.hasContentDescription("Testlauf geplant 13:00–14:30", substring = true)).assertExists()
    }

    @Test
    fun tagesbandWideShowsTabsAndBand() = runComposeUiTest {
        val f = UiFixture()
        f.state.updateSettings { it.copy(layout = AppLayout.TAGESBAND) }
        waitFor { f.state.ui.value.settings.layout == AppLayout.TAGESBAND }
        show(1200) { AppShell(f.state) }
        val tab = androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)
        onNode(hasText("Planen") and tab).assertExists()
        onNode(hasText("Tagesverlauf")).assertExists()
        onNode(hasText("Jetzt und als Nächstes")).assertExists()
        onNode(hasText("Planen") and tab).performClick()
        onNode(hasText("Woche planen")).assertExists()
    }

    private fun tagesband(f: UiFixture, place: de.daywork.core.model.Place? = null) {
        f.state.updateSettings { it.copy(layout = AppLayout.TAGESBAND, lastPlace = place ?: it.lastPlace) }
    }

    @Test
    fun tagesbandPhoneCentreButton() = runComposeUiTest {
        val f = UiFixture()
        tagesband(f, de.daywork.core.model.Place.OFFICE)
        waitFor { f.state.ui.value.settings.layout == AppLayout.TAGESBAND }
        show(400) { AppShell(f.state) }
        // Bastian 28.11.2026: the centre button asks for the place; the card has no start/stop buttons (no duplicates).
        onNode(androidx.compose.ui.test.hasContentDescription("Arbeit im Büro starten")).assertDoesNotExist()
        val centre = onNode(androidx.compose.ui.test.hasTestTag("tagesband-start-stop"))
        centre.assert(androidx.compose.ui.test.hasContentDescription("Arbeit starten")).performClick()
        onNodeWithText("Büro").assertExists()
        onNodeWithText("Homeoffice").performClick()
        waitFor { f.state.ui.value.running != null }
        assertEquals(de.daywork.core.model.Place.HOME, f.state.ui.value.running!!.place)
        onAllNodes(androidx.compose.ui.test.hasContentDescription("Arbeit stoppen")).assertCountEquals(1)   // only the centre button
        centre.assert(androidx.compose.ui.test.hasContentDescription("Arbeit stoppen")).performClick()
        waitFor { f.state.ui.value.running == null }
    }

    @Test
    fun tagesbandPhoneFitsAt320() = runComposeUiTest {
        val f = UiFixture()
        tagesband(f)
        waitFor { f.state.ui.value.settings.layout == AppLayout.TAGESBAND }
        show(320) { AppShell(f.state) }
        for (label in listOf("Heute", "Planen", "Themen", "Mehr")) {
            val n = onNode(hasText(label) and androidx.compose.ui.test.hasClickAction())
            n.assertIsDisplayed()
            check(n.getUnclippedBoundsInRoot().height >= 48.dp) { "$label too small" }
        }
        onNode(androidx.compose.ui.test.hasTestTag("tagesband-start-stop")).assertIsDisplayed()
        onNode(hasText("Mehr") and androidx.compose.ui.test.hasClickAction()).performClick()
        onNode(hasText("Kalender")).assertExists()
        onNode(hasText("Rückblick")).performClick()
        onNode(hasText("Arbeitszeit")).assertExists()
    }

    @Test
    fun ringWithoutSoll() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = kotlin.time.Instant.parse("2026-11-29T10:00:00Z")   // Sunday
        f.state.tick()
        waitFor { f.state.ui.value.today.date == kotlinx.datetime.LocalDate(2026, 11, 29) }
        show(400) { de.daywork.app.ui.layout.DayRing(f.state.ui.value, 150.dp) }
        onNode(hasText("kein Soll"), useUnmergedTree = true).assertExists()
        onNode(androidx.compose.ui.test.hasContentDescription("0 Prozent", substring = true)).assertExists()
    }

    @Test
    fun cockpitSidebarPages() = runComposeUiTest {
        val f = UiFixture()
        f.state.updateSettings { it.copy(layout = AppLayout.COCKPIT) }
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(1280, 900) { AppShell(f.state) }
        onNode(hasText("ZEIT")).assertExists()
        onNode(hasText("AUFGABEN")).assertExists()
        val tab = androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)
        val items = onAllNodes(tab).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString() }
        assertEquals(listOf("Heute", "Kalender", "Arbeitszeit", "Planen", "Themen", "Rückblick"), items)
        onNode(hasText("ÜBERBLICK")).assertExists()
        onNode(hasText("Arbeitszeit") and tab).performClick()
        onNode(hasText("Monat") and isSelectable()).assertIsSelected()

    }

    @Test
    fun shortcutsWorkInEveryLayout() {
        for (layout in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            f.state.updateSettings { it.copy(layout = layout) }
            waitFor { f.state.ui.value.settings.layout == layout }
            show(1280, 900) { AppShell(f.state) }
            waitForIdle()
            onRoot().performKeyInput { pressKey(Key.P) }
            onNode(hasText("Woche planen")).assertExists()
            onRoot().performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.K); keyUp(Key.CtrlLeft) }
            onNodeWithContentDescription("Befehl oder Aufgabe suchen").assertExists()
        }
    }

    @Test
    fun cockpitPhoneFitsAt320() = runComposeUiTest {
        val f = UiFixture()
        f.state.updateSettings { it.copy(layout = AppLayout.COCKPIT) }
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(320) { AppShell(f.state) }
        for (label in listOf("Zeit", "Aufgaben", "Mehr")) {
            val n = onNode(hasText(label) and isSelectable())
            n.assertIsDisplayed()
            check(n.getUnclippedBoundsInRoot().height >= 48.dp) { "$label too small" }
        }
        onNode(androidx.compose.ui.test.hasContentDescription("von 8:00", substring = true)).assertExists()
        onNode(hasText("Mehr") and isSelectable()).performClick()
        onNode(hasText("Planen")).performClick()
        onNode(hasText("Woche planen")).assertExists()
    }

    private fun layout(f: UiFixture, l: AppLayout) {
        f.state.updateSettings { it.copy(layout = l) }
    }

    @Test
    fun topBarFitsAt800() {
        for (l in listOf(AppLayout.TAGESBAND, AppLayout.COCKPIT)) runComposeUiTest {
            val f = UiFixture()
            layout(f, l)
            waitFor { f.state.ui.value.settings.layout == l }
            show(800) { AppShell(f.state) }
            for (desc in listOf("Menü", "Erfassen")) {
                val n = onNode(androidx.compose.ui.test.hasContentDescription(desc) or hasText(desc))
                n.assertIsDisplayed()
                val b = n.getUnclippedBoundsInRoot()
                check(b.right - b.left >= 40.dp) { "$l: $desc is ${b.right - b.left} wide" }
            }
        }
    }

    @Test
    fun cockpitShortcutLeavesWeek() = runComposeUiTest {
        val f = UiFixture()
        layout(f, AppLayout.COCKPIT)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(1280, 900) { AppShell(f.state) }
        onNode(hasText("Arbeitszeit") and isSelectable()).performClick()
        onRoot().performKeyInput { pressKey(Key.H) }
        onNode(hasText("Heute") and isSelectable()).assertIsSelected()
    }

    @Test
    fun cockpitShowsMarkers() = runComposeUiTest {
        val f = UiFixture()
        layout(f, AppLayout.COCKPIT)
        val day = kotlinx.datetime.LocalDate(2026, 11, 24)
        f.state.saveAbsence(null, de.daywork.core.model.AbsenceKind.VACATION, day, day, de.daywork.core.event.FullDay, true, "")
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT && f.state.ui.value.today.absences.isNotEmpty() }
        show(1280, 900) { AppShell(f.state) }
        onNode(hasText("Urlaub · ", substring = true)).assertExists()
    }

    @Test
    fun cockpitPhoneMoreIsWide() = runComposeUiTest {
        val f = UiFixture()
        layout(f, AppLayout.COCKPIT)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(320) { AppShell(f.state) }
        val b = onNode(hasText("Mehr") and isSelectable()).getUnclippedBoundsInRoot()
        check(b.right - b.left >= 48.dp) { "Mehr is ${b.right - b.left} wide" }
    }

    @Test
    fun cockpitPolish() = runComposeUiTest {
        val f = UiFixture()
        layout(f, AppLayout.COCKPIT)
        f.state.saveAbsence(null, de.daywork.core.model.AbsenceKind.VACATION, kotlinx.datetime.LocalDate(2026, 12, 1), kotlinx.datetime.LocalDate(2026, 12, 1), de.daywork.core.event.FullDay, true, "")
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT && f.state.ui.value.projection.absences.isNotEmpty() }
        show(1280, 900) { AppShell(f.state) }
        onNode(hasText("gutgeschr.", substring = true)).assertExists()
        onNode(hasText("Einstellungen") and androidx.compose.ui.test.SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected)).assertExists()
        onNode(androidx.compose.ui.test.hasContentDescription("Woche", substring = true) and androidx.compose.ui.test.hasContentDescription("Mo ", substring = true)).assertExists()
    }

    @Test
    fun timerOfAnotherDayKeepsPause() = runComposeUiTest {
        val f = UiFixture()
        layout(f, AppLayout.TAGESBAND)
        val yesterday = kotlinx.datetime.LocalDate(2026, 11, 23)
        f.state.createTask("Altlast", yesterday, null, false)
        waitFor { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, yesterday).isNotEmpty() }
        f.state.startTimer(de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, yesterday).single())
        waitFor { f.state.ui.value.runningTimer != null && f.state.ui.value.settings.layout == AppLayout.TAGESBAND }
        show(1280, 900) { AppShell(f.state) }
        onNode(androidx.compose.ui.test.hasContentDescription("Altlast", substring = true) and androidx.compose.ui.test.hasClickAction()).assertExists()
    }

    private fun anyText(t: String) = hasText(t) or androidx.compose.ui.test.hasContentDescription(t)

    @Test
    fun erfassenMenuHasFocusTime() {
        for (l in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            layout(f, l)
            waitFor { f.state.ui.value.settings.layout == l }
            show(1400) { AppShell(f.state) }
            onAllNodes(anyText("Erfassen") and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
            for (t in listOf("Arbeitszeit", "Fokuszeit", "Urlaub")) onAllNodes(hasText(t)).onLast().assertExists()
            onNodeWithText("Fokuszeit").performClick()
            onNodeWithText("Fokuszeit erfassen").assertExists()
        }
    }

    @Test
    fun moreMenuWithoutLogTime() {
        for (l in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            layout(f, l)
            waitFor { f.state.ui.value.settings.layout == l }
            show(1400) { AppShell(f.state) }
            onNodeWithContentDescription("Menü").performClick()
            onNodeWithText("Sync-Details").assertExists()
            onNodeWithText("Zeit erfassen").assertDoesNotExist()
        }
    }

    @Test
    fun calendarLogTimeOnlyClassic() {
        for (l in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            layout(f, l)
            waitFor { f.state.ui.value.settings.layout == l }
            show(1400) { AppShell(f.state) }
            onAllNodes(hasText("Kalender") and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
            onNodeWithText("Diese Woche").assertExists()
            if (l == AppLayout.CLASSIC) onNodeWithText("Zeit erfassen").assertExists() else onNodeWithText("Zeit erfassen").assertDoesNotExist()
        }
    }

    private fun ComposeUiTestCockpit(f: UiFixture) {
        layout(f, AppLayout.COCKPIT)
    }

    @Test
    fun cockpitWorkAndReviewHaveNoSwitch() = runComposeUiTest {
        val f = UiFixture(); ComposeUiTestCockpit(f)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(1280, 900) { AppShell(f.state) }
        onNode(hasText("Arbeitszeit") and isSelectable()).performClick()
        for (k in listOf("Woche", "Monat", "Jahr")) onNode(hasText(k) and isSelectable()).assertExists()
        onNode(hasText("Themen") and isSelectable() and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab).not()).assertDoesNotExist()
        onNode(hasText("Rückblick") and isSelectable()).performClick()
        onAllNodes(hasText("Arbeitszeit") and isSelectable()).assertCountEquals(1)   // only the sidebar item
    }

    @Test
    fun cockpitTilesOpenWorkKind() = runComposeUiTest {
        val f = UiFixture(); ComposeUiTestCockpit(f)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(1280, 900) { AppShell(f.state) }
        onNodeWithText("Woche öffnen", substring = true).performClick()
        onNode(hasText("Woche") and isSelectable()).assertIsSelected()
        onNode(hasText("Heute") and isSelectable()).performClick()
        onAllNodes(androidx.compose.ui.test.hasContentDescription("November", substring = true) and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
        onNode(hasText("Monat") and isSelectable()).assertIsSelected()
        onNode(hasText("Heute") and isSelectable()).performClick()
        onNodeWithText("Woche öffnen", substring = true).performClick()
        onNode(hasText("Woche") and isSelectable()).assertIsSelected()
    }

    @Test
    fun cockpitMoreHasNoSettings() = runComposeUiTest {
        val f = UiFixture(); ComposeUiTestCockpit(f)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(1280, 900) { AppShell(f.state) }
        onNodeWithContentDescription("Menü").performClick()
        onNodeWithText("Sync-Details").assertExists()
        onAllNodes(hasText("Einstellungen")).assertCountEquals(1)   // the sidebar row only
    }

    @Test
    fun cockpitPhoneMore() = runComposeUiTest {
        val f = UiFixture(); ComposeUiTestCockpit(f)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT }
        show(400, 800) { AppShell(f.state) }
        onNode(hasText("Mehr") and isSelectable()).performClick()
        for (t in listOf("Arbeitszeit", "Planen", "Kalender", "Themen", "Rückblick", "Einstellungen")) onNodeWithText(t).assertExists()
        onNodeWithText("Arbeitszeit").performClick()
        onNode(hasText("Monat") and isSelectable()).assertIsSelected()
    }

    @Test
    fun leanLayoutsDropDuplicates() {
        for (l in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            layout(f, l)
            waitFor { f.state.ui.value.settings.layout == l }
            show(1400, 900) { AppShell(f.state) }
            val classic = l == AppLayout.CLASSIC
            if (l == AppLayout.TAGESBAND) onNode(anyText("Sync nicht eingerichtet")).assertExists()   // text from 1200 dp, the test window is narrower
            if (classic) onNodeWithText("+ Arbeit nachtragen").assertExists() else onNodeWithText("+ Arbeit nachtragen").assertDoesNotExist()
            onAllNodes(hasText("Themen") and androidx.compose.ui.test.hasClickAction()).onFirst().performClick()
            onAllNodes(hasText("Neues Thema", substring = true)).assertCountEquals(if (classic) 2 else 1)
        }
    }

    @Test
    fun barValuesWhenWide() = runComposeUiTest {
        val week = (1..7).map { de.daywork.app.ui.review.Bar("T$it", 480, 480, de.daywork.app.ui.review.BarKind.OK, "d$it", "8:00") }
        val month = (1..31).map { de.daywork.app.ui.review.Bar("$it", 420, 480, de.daywork.app.ui.review.BarKind.LOW, "m$it", "7:00") }
        show(600) { androidx.compose.foundation.layout.Column { de.daywork.app.ui.review.DayBars(week); androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(360.dp)) { de.daywork.app.ui.review.DayBars(month) } } }
        onAllNodes(hasText("8:00")).assertCountEquals(7)
        onAllNodes(hasText("7:00")).assertCountEquals(0)
    }

    /** Bastian 28.11.2026: a later day shows its date, „Fr 27.11.“, not only the weekday. */
    @Test
    fun nextShowsDateOfLaterDay() = runComposeUiTest {
        val f = UiFixture()
        val day = kotlinx.datetime.LocalDate(2026, 11, 27)
        f.state.createTask("Retro", day, null, false)
        waitFor { de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).isNotEmpty() }
        f.state.scheduleTask(de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).single(),
            de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(8, 30), kotlinx.datetime.LocalTime(9, 0)))
        layout(f, AppLayout.COCKPIT)
        waitFor { f.state.ui.value.settings.layout == AppLayout.COCKPIT && de.daywork.core.recurrence.Occurrences.tasksOn(f.state.ui.value.quests, day).single().task.time != null }
        show(1280, 900) { AppShell(f.state) }
        onNodeWithText("Fr 27.11.").assertExists()
        onNodeWithText("08:30").assertExists()
    }
}
