package de.daywork.app.platform

import de.daywork.app.Fixture
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class StatusSnapshotQuestTest {
    private fun t(s: String) = Instant.parse(s)
    private fun TestScope.settle() { runCurrent(); advanceTimeBy(1); runCurrent() }
    private val today = LocalDate(2026, 11, 24)

    @Test
    fun tooltipWithTask() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T07:00:00Z")
        f.state.createQuest("Cast-NG", "rocket", null, "", countsAsWork = true); settle()
        f.state.createTask("Bericht", today, f.state.ui.value.quests.activeQuests.single().id, false); settle()
        f.state.startTimer(Occurrences.tasksOn(f.state.ui.value.quests, today).single()); settle()
        f.clock.now = t("2026-11-24T07:42:00Z")
        f.state.tick(); settle()
        val s = statusSnapshot(f.state.ui.value)
        assertEquals("● Arbeit 0:42 / 8:00 · −7:18 · Cast-NG 0:42", s.tooltip)
        assertEquals("Heute 0:42 / 8:00 −7:18 · Woche 0:42 / 16:00 −15:18 · Cast-NG 0:42", notificationText(s))
    }

    @Test
    fun tooltipTaskOnly() = runTest {
        val f = Fixture(this)
        f.state.createTask("Mail an Anna", today, null, false); settle()
        f.state.startTimer(Occurrences.tasksOn(f.state.ui.value.quests, today).single()); settle()
        f.clock.now = t("2026-11-24T07:12:00Z")
        f.state.tick(); settle()
        assertEquals("Arbeit 0:00 / 8:00 · −8:00 · Mail an Anna 0:12", statusSnapshot(f.state.ui.value).tooltip)
    }

    @Test
    fun longTitleShortened() {
        assertEquals("Ein sehr langer Titel fü…", taskLabel("Ein sehr langer Titel für eine Aufgabe"))
        assertEquals("Kurz", taskLabel("Kurz"))
    }

    @Test
    fun noTaskNoSuffix() = runTest {
        val f = Fixture(this)
        val s = statusSnapshot(f.state.ui.value)
        assertNull(s.taskLabel)
    }
}
