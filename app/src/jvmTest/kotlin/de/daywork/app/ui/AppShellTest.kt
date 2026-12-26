package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.TEST_CREDS
import de.daywork.core.sync.RemoteException
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class AppShellTest {
    private val areas = listOf("Heute", "Planen", "Kalender", "Themen", "Rückblick")

    @Test
    fun phoneShowsFiveAreas() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        for (a in areas) onNode(isSelectable() and hasText(a)).assertExists()
        onNode(isSelectable() and hasText("Heute")).assertIsSelected()
        onNode(isSelectable() and hasText("Planen")).performClick()
        onNode(isSelectable() and hasText("Planen")).assertIsSelected()
        onNodeWithText("Woche planen").assertExists()
    }

    @Test
    fun wideShowsRailAndSelects() = runComposeUiTest {
        val f = UiFixture()
        show(1200) { AppShell(f.state) }
        for (a in areas) onNode(isSelectable() and hasText(a)).assertExists()
        onNode(isSelectable() and hasText("Rückblick")).performClick()
        onNode(isSelectable() and hasText("Rückblick")).assertIsSelected()
    }

    @Test
    fun syncIndicatorNotConfigured() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onNodeWithContentDescription("Sync nicht eingerichtet").assertExists()   // phone: dot with label
    }

    @Test
    fun nachtragenPreselectsEachKind() = runComposeUiTest {
        val got = mutableListOf<DialogRequest>()
        val day = kotlinx.datetime.LocalDate(2026, 11, 28)
        show(500) { NachtragenMenu(expanded = true, onDismiss = {}, today = day, open = { got += it }) }
        onNodeWithText("Arbeit").assertExists()
        onNodeWithText("Fokus").assertExists()
        onNodeWithText("Abwesenheit").assertExists()
        for (label in listOf("Arbeitszeit", "Fokuszeit", "Urlaub", "Krank", "Kind krank", "Überstunden-Ausgleich")) onNodeWithText(label).performClick()
        kotlin.test.assertEquals(
            listOf(DialogRequest.AddWork(), DialogRequest.LogTime(day), DialogRequest.Absence(initialKind = de.daywork.core.model.AbsenceKind.VACATION), DialogRequest.Absence(initialKind = de.daywork.core.model.AbsenceKind.SICK),
                DialogRequest.Absence(initialKind = de.daywork.core.model.AbsenceKind.CHILD_SICK), DialogRequest.Absence(initialKind = de.daywork.core.model.AbsenceKind.OVERTIME_COMP)),
            got,
        )
    }

    @Test
    fun wideNachtragenButtonOpensAbsenceWithKind() = runComposeUiTest {
        val f = UiFixture()
        show(1200) { AppShell(f.state) }
        onNodeWithText("Erfassen").performClick()
        onNodeWithText("Krank").performClick()
        onNode(isSelectable() and hasText("Krank")).assertIsSelected()
    }

    @Test
    fun phoneMenuHasNachtragen() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        onNodeWithContentDescription("Menü").performClick()
        onNodeWithText("Arbeit nachtragen").assertDoesNotExist()
        onNodeWithText("Abwesenheit eintragen").assertDoesNotExist()
        onNodeWithText("Zeit erfassen", substring = true).assertDoesNotExist()
        onNodeWithText("Erfassen").performClick()
        onNodeWithText("Kind krank").assertExists()
    }

    @Test
    fun indicatorClickSyncsRightAway() {
        for (w in listOf(400, 1200)) runComposeUiTest {
            val f = UiFixture()
            f.state.saveCredentials(TEST_CREDS)
            show(w) { AppShell(f.state) }
            waitFor { f.state.ui.value.sync.status?.lastSuccess != null }
            val before = f.remote.calls.size
            onNode(androidx.compose.ui.test.SemanticsMatcher("click label") { androidx.compose.ui.semantics.SemanticsActions.OnClick in it.config && it.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].label == "Jetzt synchronisieren" }).performClick()
            waitFor { f.remote.calls.size > before }
            onNodeWithText("Synchronisation").assertDoesNotExist()   // no dialog
        }
    }

    @Test
    fun indicatorWithoutSyncOpensDetails() = runComposeUiTest {
        val f = UiFixture()
        show(1200) { AppShell(f.state) }
        onNodeWithText("Sync nicht eingerichtet").performClick()
        onNodeWithText("Synchronisation").assertExists()
    }

    @Test
    fun menuHasSyncDetails() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveCredentials(TEST_CREDS)
        show(400) { AppShell(f.state) }
        onNodeWithContentDescription("Menü").performClick()
        onNodeWithText("Jetzt synchronisieren").assertDoesNotExist()
        onNodeWithText("Sync-Details").performClick()
        onNodeWithText("Synchronisation").assertExists()
    }

    @Test
    fun syncIndicatorOffline() = runComposeUiTest {
        val f = UiFixture()
        f.remote.failWith = RemoteException("down", offline = true)
        f.state.saveCredentials(TEST_CREDS)
        show(400) { AppShell(f.state) }
        waitFor { f.state.ui.value.sync.status?.offline == true }
        onNodeWithContentDescription("Offline – wird nachgeholt").assertExists()
        f.remote.failWith = null
        onNodeWithContentDescription("Offline – wird nachgeholt").performClick()   // tries again right away
        waitFor { f.state.ui.value.sync.status?.offline == false }
        onNodeWithText("Synchronisation").assertDoesNotExist()
    }

    @Test
    fun iconButtonsHaveContentDescriptions() = runComposeUiTest {
        val f = UiFixture()
        show(400) { AppShell(f.state) }
        assertClickablesLabelled()
    }
}
