package de.daywork.app.platform

import de.daywork.app.settings.HourFormat
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class WidgetModelTest {
    private val base = StatusSnapshot(
        running = false, runningSince = null, place = null, todayIstMinutes = 340, todaySollMinutes = 480, todayDiffMinutes = -140,
        todayLine = "Heute 5:40 / 8:00 −2:20", weekLine = "Woche 31:15 / 32:00 −0:45", monthLine = "Nov 121:30 / 128:00 −6:30",
        tooltip = "", date = LocalDate(2026, 11, 24), syncConfigured = false,
    )

    @Test
    fun stoppedShowsTwoStarts() {
        val m = widgetModel(base, HourFormat.CLOCK)
        assertEquals(listOf(WidgetButton.START_OFFICE, WidgetButton.START_HOME), m.buttons)
        assertEquals("/ 8:00", m.sollText)
        assertEquals("−2:20", m.diffText)
        assertEquals(false, m.diffPositive)
        assertEquals("Woche 31:15 / 32:00 −0:45", m.weekLine)
        assertEquals("5:40", m.istText)
    }

    @Test
    fun runningShowsStopOnly() {
        val m = widgetModel(base.copy(running = true, runningSince = Instant.parse("2026-11-24T07:02:00Z"), place = Place.HOME), HourFormat.CLOCK)
        assertEquals(listOf(WidgetButton.STOP), m.buttons)
        assertEquals(true, m.chronometer)
    }

    @Test
    fun decimalFormat() {
        assertEquals("/ 8,0 h", widgetModel(base, HourFormat.DECIMAL).sollText)
    }
}
