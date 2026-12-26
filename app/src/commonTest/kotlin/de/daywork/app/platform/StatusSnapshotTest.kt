package de.daywork.app.platform

import de.daywork.app.Fixture
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class StatusSnapshotTest {
    private fun t(s: String) = Instant.parse(s)
    private fun TestScope.settle() { runCurrent(); advanceTimeBy(1); runCurrent() }

    @Test
    fun snapshotTexts() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T07:02:00Z")   // 08:02 Berlin
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-24T12:42:00Z")   // 13:42 → 5:40
        f.state.tick(); settle()
        val s = statusSnapshot(f.state.ui.value)
        assertEquals(true, s.running)
        assertEquals(Place.OFFICE, s.place)
        assertEquals(340, s.todayIstMinutes)
        assertEquals("● Arbeit 5:40 / 8:00 · −2:20", s.tooltip)
        assertEquals("Woche 5:40 / 16:00 −10:20", s.weekLine)
        assertEquals("Nov 5:40 / 136:00 −130:20", s.monthLine)
        assertEquals("Arbeit läuft · Büro", notificationTitle(s))
        assertEquals("Heute 5:40 / 8:00 −2:20 · Woche 5:40 / 16:00 −10:20", notificationText(s))
    }

    @Test
    fun stoppedTooltipHasNoDot() = runTest {
        val f = Fixture(this)
        val s = statusSnapshot(f.state.ui.value)
        assertEquals("Arbeit 0:00 / 8:00 · −8:00", s.tooltip)
        assertEquals("Arbeitszeit gestoppt", notificationTitle(s))
    }

    @Test
    fun snapshotAtMidnight() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T21:00:00Z")
        f.state.start(null); settle()
        f.clock.now = t("2026-11-24T23:30:00Z")
        f.state.tick(); settle()
        val s = statusSnapshot(f.state.ui.value)
        assertEquals(LocalDate(2026, 11, 25), s.date)
        assertEquals(30, s.todayIstMinutes)
        assertEquals("Arbeit läuft", notificationTitle(s))
    }

    @Test
    fun chronometerBaseShowsTodayIst() = runTest {
        val f = Fixture(this)
        val s = statusSnapshot(f.state.ui.value).copy(closedTodayMinutes = 340, runningSinceToday = null)
        assertEquals(1_000_000L - 20_400_000L, chronometerBase(s, 1_000_000L, t("2026-11-24T12:00:00Z")))
        assertEquals(t("2026-11-24T12:00:00Z").toEpochMilliseconds() - 20_400_000L, chronometerWallBase(s, t("2026-11-24T12:00:00Z")))
    }

    @Test
    fun chronometerBaseIsStableWhileRunning() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T06:00:00Z")
        f.state.addPast(t("2026-11-24T06:00:00Z").minus(kotlin.time.Duration.parse("90m")), t("2026-11-24T06:00:00Z"), null); settle()
        f.clock.now = t("2026-11-24T07:00:30Z")
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-24T07:10:50Z"); f.state.tick(); settle()
        val s1 = statusSnapshot(f.state.ui.value)
        val b1 = chronometerWallBase(s1, f.clock.now)
        f.clock.now = t("2026-11-24T07:12:20Z"); f.state.tick(); settle()
        val s2 = statusSnapshot(f.state.ui.value)
        assertEquals(b1, chronometerWallBase(s2, f.clock.now))
        // 90 min closed + running since 07:00:30 → base = 07:00:30 − 90 min
        assertEquals(t("2026-11-24T05:30:30Z").toEpochMilliseconds(), b1)
    }
}
