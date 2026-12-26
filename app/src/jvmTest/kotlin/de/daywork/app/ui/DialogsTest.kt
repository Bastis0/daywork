package de.daywork.app.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.dialogs.ConflictDialog
import de.daywork.app.ui.dialogs.ForgottenStopDialog
import de.daywork.app.ui.dialogs.SectionDialog
import de.daywork.core.event.Resolution
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class DialogsTest {
    private fun t(s: String) = Instant.parse(s)

    private fun closedSection(): UiFixture {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T12:00:00Z")
        f.state.addPast(t("2026-11-24T07:00:00Z"), t("2026-11-24T11:00:00Z"), Place.OFFICE)
        Thread.sleep(300)
        return f
    }

    private fun androidx.compose.ui.test.ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label, substring = true))

    @Test
    fun sectionDialogRejectsEndBeforeStartOnSameDayButTreatsItAsNextDay() = runComposeUiTest {
        val f = closedSection()
        val s = f.state.ui.value.projection.sections.single()
        var saved: Instant? = null
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { _, e, _, _ -> saved = e }, onVoid = {}, onDismiss = {}) }
        field("Ende").performTextReplacement("7:00")   // before start → next day → in the future
        onNodeWithText("Speichern").performClick()
        onNodeWithText("Die Zeit darf nicht in der Zukunft liegen.").assertExists()
        assertNull(saved)
        field("Ende").performTextReplacement("8x")
        onNodeWithText("Speichern").performClick()
        onNodeWithText("Uhrzeit wie 8:30 oder 830 eingeben.").assertExists()
        field("Ende").performTextReplacement("11:30")
        onNodeWithText("Speichern").performClick()
        assertEquals(t("2026-11-24T10:30:00Z"), saved)
    }

    @Test
    fun voidNeedsConfirmation() = runComposeUiTest {
        val f = closedSection()
        val s = f.state.ui.value.projection.sections.single()
        var voided: String? = null
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { _, _, _, _ -> }, onVoid = { voided = it }, onDismiss = {}) }
        onNodeWithText("Stornieren …").performClick()
        assertNull(voided)
        onNodeWithText("Abschnitt stornieren?").assertExists()
        onNodeWithText("Stornieren").performClick()
        assertEquals("", voided)
    }

    @Test
    fun historyIsShown() = runComposeUiTest {
        val f = closedSection()
        val s = f.state.ui.value.projection.sections.single()
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { _, _, _, _ -> }, onVoid = {}, onDismiss = {}) }
        onNodeWithText("Verlauf").assertExists()
        onNodeWithText("gestartet Di 24. 08:00", substring = true).assertExists()
    }

    @Test
    fun forgottenStopDefaultsAndValidation() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-25T07:00:00Z")
        f.state.tick()
        Thread.sleep(300)
        val start = t("2026-11-24T15:30:00Z")   // 16:30 local
        var set: Instant? = null
        show(500) { ForgottenStopDialog(start, f.state.ui.value, onSet = { set = it }, onKeep = {}) }
        field("Ende").assertExists()
        onAllNodesWithText("23:59").fetchSemanticsNodes().let { check(it.isNotEmpty()) { "default 23:59 expected" } }
        field("Datum").performTextReplacement("25.11.2026")
        field("Ende").performTextReplacement("9:00")
        onNodeWithText("Ende setzen").performClick()
        onNodeWithText("Die Zeit darf nicht in der Zukunft liegen.").assertExists()
        field("Datum").performTextReplacement("24.11.2026")
        field("Ende").performTextReplacement("17:45")
        onNodeWithText("Ende setzen").performClick()
        assertEquals(t("2026-11-24T16:45:00Z"), set)
    }

    @Test
    fun conflictDialogOffersThreeChoices() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T12:00:00Z")
        f.state.addPast(t("2026-11-24T07:00:00Z"), t("2026-11-24T10:00:00Z"), Place.OFFICE)
        f.state.addPast(t("2026-11-24T09:00:00Z"), t("2026-11-24T11:00:00Z"), Place.HOME)
        Thread.sleep(400)
        val c = f.state.ui.value.projection.conflicts.single()
        var got: Pair<Resolution, Any?>? = null
        show(500) { ConflictDialog(c, f.state.ui.value, onResolve = { r, k -> got = r to k }, onDismiss = {}) }
        onNodeWithText("Zusammenführen").assertExists()
        onNodeWithText("So lassen").assertExists()
        onNodeWithText("Einen behalten").performClick()
        onNodeWithText("Speichern").performClick()
        assertEquals(Resolution.KEEP_FIRST, got!!.first)
        assertEquals(f.state.ui.value.projection.sections.minBy { it.start }.id, got!!.second)
    }

    @Test
    fun dialogsCloseWithEscape() = runComposeUiTest {
        val f = closedSection()
        val s = f.state.ui.value.projection.sections.single()
        var closed = false
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { _, _, _, _ -> }, onVoid = {}, onDismiss = { closed = true }) }
        field("Ende").performClick()
        field("Ende").performKeyInput { pressKey(Key.Escape) }
        assertTrue(closed)
    }

    @Test
    fun editingPlaceOfLongSectionKeepsTimes() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = t("2026-11-26T12:00:00Z")
        f.state.addPast(t("2026-11-23T15:30:00Z"), t("2026-11-25T09:00:00Z"), Place.OFFICE)   // Mon 16:30 → Wed 10:00
        f.state.tick()
        Thread.sleep(400)
        val s = f.state.ui.value.projection.sections.single()
        var saved: List<Any?>? = null
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { a, b, p, c -> saved = listOf(a, b, p, c) }, onVoid = {}, onDismiss = {}) }
        onNodeWithText("Homeoffice").performClick()
        onNodeWithText("Speichern").performClick()
        assertEquals(listOf(null, null, Place.HOME, false), saved)
    }

    @Test
    fun savingWithoutChangesWritesNothing() = runComposeUiTest {
        val f = closedSection()
        val s = f.state.ui.value.projection.sections.single()
        var called = false
        var closed = false
        show(500) { SectionDialog(s, f.state.ui.value, onSave = { _, _, _, _ -> called = true }, onVoid = {}, onDismiss = { closed = true }) }
        onNodeWithText("Speichern").performClick()
        assertEquals(false, called)
        assertTrue(closed)
    }
}
