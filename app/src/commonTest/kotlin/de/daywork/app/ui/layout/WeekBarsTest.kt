package de.daywork.app.ui.layout

import de.daywork.core.event.Event
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projector
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeekBarsTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(zone)

    @Test
    fun weekBarsShape() {
        val today = LocalDate(2026, 11, 24)
        val id = EntityId.random()
        val now = at("2026-11-24T18:00")
        val p = Projector.project(listOf(WorkStarted(id, at("2026-11-23T08:00"), null), WorkStopped(id, at("2026-11-23T16:05")))
            .mapIndexed { i, x -> Event(EntityId.random(), DeviceId("x_0001"), i + 1L, now, 60, x) })
        val week = PeriodReport.of(p, PeriodKind.WEEK, today, zone, now)
        val bars = weekBars(week, today)
        assertEquals(7, bars.size)
        assertEquals(LocalDate(2026, 11, 23), bars.first().date)
        assertEquals(485, bars[0].ist)
        assertTrue(bars[1].today && !bars[1].future)
        assertTrue(bars.drop(2).all { it.future })
        assertTrue(barScale(bars) >= 485)
        assertEquals(60, barScale(bars.map { it.copy(ist = 0, soll = 0) }))
    }
}
