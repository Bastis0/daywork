package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.dialogs.AbsenceDialog
import de.daywork.app.ui.dialogs.AbsenceInput
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

@OptIn(ExperimentalTestApi::class)
class AbsenceDialogTest {
    private val today = LocalDate(2026, 11, 24)
    private fun androidx.compose.ui.test.ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label, substring = true))
    private fun androidx.compose.ui.test.ComposeUiTest.credited() = onNode(isToggleable() and hasText("gutgeschrieben", substring = true))

    @Test
    fun absencePreselectsInitialKind() = runComposeUiTest {
        show(500) { AbsenceDialog(null, today, initialKind = de.daywork.core.model.AbsenceKind.CHILD_SICK, onSave = {}, onVoid = {}, onDismiss = {}) }
        onNode(androidx.compose.ui.test.isSelectable() and hasText("Kind krank")).assertIsSelected()
        credited().assertIsOn()
    }

    @Test
    fun creditedFollowsKindUntilTouched() = runComposeUiTest {
        show(500) { AbsenceDialog(null, today, onSave = {}, onVoid = {}, onDismiss = {}) }
        credited().assertIsOn()
        onNodeWithText("Kind krank").performClick()
        onNodeWithText("Uhrzeit").performClick()
        credited().assertIsOff()
        onNodeWithText("ganzer Tag").performClick()
        credited().assertIsOn()
        credited().performClick()
        credited().assertIsOff()
        onNodeWithText("Urlaub").performClick()
        credited().assertIsOff()
    }

    @Test
    fun rejectsToBeforeFrom() = runComposeUiTest {
        var saved: AbsenceInput? = null
        show(500) { AbsenceDialog(null, today, onSave = { saved = it }, onVoid = {}, onDismiss = {}) }
        field("bis").performTextReplacement("23.11.2026")
        onNodeWithText("Speichern").performClick()
        onNodeWithText("„bis“ darf nicht vor „von“ liegen.").assertExists()
        assertNull(saved)
    }

    @Test
    fun rejectsTimeRangeEndBeforeStart() = runComposeUiTest {
        var saved: AbsenceInput? = null
        show(500) { AbsenceDialog(null, today, onSave = { saved = it }, onVoid = {}, onDismiss = {}) }
        onNodeWithText("Uhrzeit").performClick()
        field("Beginn").performTextReplacement("15:00")
        field("Ende").performTextReplacement("13:00")
        onNodeWithText("Speichern").performClick()
        onNodeWithText("Das Ende muss nach dem Beginn liegen.").assertExists()
        assertNull(saved)
    }

    @Test
    fun saveCallsWithScope() = runComposeUiTest {
        var saved: AbsenceInput? = null
        show(500) { AbsenceDialog(null, today, onSave = { saved = it }, onVoid = {}, onDismiss = {}) }
        onNodeWithText("Krank").performClick()
        onNodeWithText("Uhrzeit").performClick()
        field("Beginn").performTextReplacement("13:00")
        field("Ende").performTextReplacement("15:00")
        field("Notiz").performTextReplacement("Arzt")
        onNodeWithText("Speichern").performClick()
        assertEquals(AbsenceInput(null, AbsenceKind.SICK, today, today, TimeRange(LocalTime(13, 0), LocalTime(15, 0)), true, "Arzt"), saved)
    }

    @Test
    fun voidNeedsConfirmation() = runComposeUiTest {
        val existing = de.daywork.core.projection.Absence(de.daywork.core.model.EntityId.random(), AbsenceKind.VACATION, today, today, FullDay, true, "")
        var voided = false
        show(500) { AbsenceDialog(existing, today, onSave = {}, onVoid = { voided = true }, onDismiss = {}) }
        onNodeWithText("Stornieren …").performClick()
        assertEquals(false, voided)
        onNodeWithText("Stornieren").performClick()
        assertEquals(true, voided)
    }
}
