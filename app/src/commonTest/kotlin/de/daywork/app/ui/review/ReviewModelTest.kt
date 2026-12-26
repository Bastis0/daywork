package de.daywork.app.ui.review

import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.Payload
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.Event
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projector
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.number

class ReviewModelTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val now = LocalDateTime.parse("2026-11-24T18:00").toInstant(zone)
    private val today = LocalDate(2026, 11, 24)
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(zone)

    private fun projection(vararg payloads: Payload) =
        Projector.project(payloads.mapIndexed { i, p -> Event(EntityId.random(), DeviceId("x_0001"), i + 1L, now, 60, p) })

    private fun work(from: String, to: String): Array<Payload> {
        val id = EntityId.random()
        return arrayOf(WorkStarted(id, at(from), null), WorkStopped(id, at(to)))
    }

    private fun month(vararg payloads: Payload) = PeriodReport.of(projection(*payloads), PeriodKind.MONTH, today, zone, now)

    @Test
    fun groupByWeekNewestFirstAndHidesFuture() {
        val groups = groupByWeek(month(*work("2026-11-23T08:00", "2026-11-23T16:00"), *work("2026-11-24T08:00", "2026-11-24T13:00")), today)
        val first = groups.first()
        assertEquals(LocalDate(2026, 11, 23), first.from)
        assertEquals(LocalDate(2026, 11, 29), first.to)
        assertEquals(listOf(LocalDate(2026, 11, 24), LocalDate(2026, 11, 23)), first.days.map { it.date })
        assertEquals(13 * 60, first.ist)
        assertEquals(16 * 60, first.soll)
        assertEquals(-3 * 60, first.diff)
        assertTrue(groups.none { g -> g.days.any { it.date > today } })
    }

    @Test
    fun weekClippedToMonthStart() {
        val groups = groupByWeek(month(), today)
        val last = groups.last()
        assertEquals(LocalDate(2026, 11, 1), last.days.single().date)
        assertEquals(LocalDate(2026, 11, 1), last.from)
    }

    @Test
    fun barKinds() {
        val p = month(
            AbsenceSet(EntityId.random(), AbsenceKind.VACATION, LocalDate(2026, 11, 18), LocalDate(2026, 11, 18), FullDay, true),
            *work("2026-11-19T07:50", "2026-11-19T17:18"),
        )
        fun day(d: Int) = p.days.first { it.date.day == d }
        assertEquals(BarKind.ABSENCE, bar(day(18), today))
        assertEquals(BarKind.OK, bar(day(19), today))
        assertEquals(BarKind.LOW, bar(day(20), today))
        assertEquals(BarKind.WEEKEND, bar(day(22), today))
        assertEquals(BarKind.FUTURE, bar(day(26), today))
    }

    @Test
    fun remarks() {
        val p = month(
            AbsenceSet(EntityId.random(), AbsenceKind.CHILD_SICK, LocalDate(2026, 11, 20), LocalDate(2026, 11, 20), TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false),
            *work("2026-11-22T10:00", "2026-11-22T11:30"),
        )
        val fri = remarks(p.days.first { it.date.day == 20 })
        assertEquals(listOf(Remark.AbsenceRemark(AbsenceKind.CHILD_SICK, TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false)), fri)
        assertEquals(listOf(Remark.ExtraWork), remarks(p.days.first { it.date.day == 22 }))
        val newYear = PeriodReport.of(projection(), PeriodKind.MONTH, LocalDate(2026, 1, 1), zone, now).days.first()
        assertEquals(listOf(Remark.Holiday(newYear.holiday!!)), remarks(newYear))
    }

    @Test
    fun yearMonthRows() {
        val y = PeriodReport.of(projection(*work("2026-11-24T08:00", "2026-11-24T13:00")), PeriodKind.YEAR, today, zone, now)
        val months = monthRows(y, today)
        assertEquals(11, months.size)   // Jan..Nov, future months hidden, newest first
        assertEquals(11, months.first().month)
        assertEquals(5 * 60, months.first().ist)
    }

    @Test
    fun yearMonthsStates() {
        val march = (1..31).map { LocalDate(2026, 3, it) }.filter { it.dayOfWeek.ordinal < 5 }
            .flatMap { d -> work("${d}T08:00", "${d}T16:00").toList() }.toTypedArray()
        val y = PeriodReport.of(projection(*march), PeriodKind.YEAR, today, zone, now)
        val m = yearMonths(y, today)
        assertEquals((1..12).toList(), m.map { it.month })
        assertEquals(MonthState.REACHED, m[2].state)
        assertEquals(m[2].soll, m[2].ist)
        assertEquals(MonthState.MISSED, m[1].state)
        assertEquals(0, m[1].ist)
        val nov = m[10]
        assertEquals(MonthState.RUNNING_MISSED, nov.state)
        assertEquals(y.days.filter { it.date.month.number == 11 && it.date <= today }.sumOf { it.sollMinutes }, nov.soll)
        val dec = m[11]
        assertEquals(MonthState.FUTURE, dec.state)
        assertEquals(null, dec.ist)
        assertEquals(null, dec.diff)
        assertEquals(y.days.filter { it.date.month.number == 12 }.sumOf { it.sollMinutes }, dec.soll)
        assertTrue(dec.soll > 0)
        val past = yearMonths(PeriodReport.of(projection(), PeriodKind.YEAR, LocalDate(2025, 6, 1), zone, now), today)
        assertTrue(past.none { it.state == MonthState.FUTURE || it.state == MonthState.RUNNING_MISSED || it.state == MonthState.RUNNING_REACHED })
        val future = yearMonths(PeriodReport.of(projection(), PeriodKind.YEAR, LocalDate(2027, 6, 1), zone, now), today)
        assertTrue(future.all { it.state == MonthState.FUTURE })
    }
}
