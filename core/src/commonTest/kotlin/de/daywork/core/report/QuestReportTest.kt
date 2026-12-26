package de.daywork.core.report

import de.daywork.core.command.TestLog
import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.QuestCreated
import de.daywork.core.event.QuestDeleted
import de.daywork.core.model.EntityId
import de.daywork.core.model.QuestColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class QuestReportTest {
    private val zone = TimeZone.of("Europe/Berlin")
    /** Local time in Berlin (winter, UTC+1). */
    private fun t(hhmm: String, date: String = "2026-11-24") =
        Instant.parse("${date}T$hhmm:00+01:00")
    private val qa = EntityId.random()
    private val qb = EntityId.random()
    private val day = LocalDate(2026, 11, 24)
    private val now = t("20:00")

    private fun TestLog.entry(quest: EntityId?, from: Instant, to: Instant?): TestLog {
        val id = EntityId.random()
        add(TaskTimerStarted(id, EntityId.random(), quest, from), from)
        if (to != null) add(TaskTimerStopped(id, to), to)
        return this
    }

    @Test
    fun dayMinutesByQuest() {
        val log = TestLog().entry(qa, t("09:00"), t("09:30")).entry(qa, t("10:00"), t("10:45")).entry(null, t("11:00"), t("11:10"))
        assertEquals(mapOf(qa to 75, null to 10), QuestReport.dayMinutes(log.projection, day, zone, now))
    }

    @Test
    fun timerAcrossMidnightSplits() {
        val log = TestLog().entry(qa, t("23:30"), t("00:30", "2026-11-25"))
        assertEquals(mapOf<EntityId?, Int>(qa to 30), QuestReport.dayMinutes(log.projection, day, zone, t("12:00", "2026-11-25")))
        assertEquals(mapOf<EntityId?, Int>(qa to 30), QuestReport.dayMinutes(log.projection, LocalDate(2026, 11, 25), zone, t("12:00", "2026-11-25")))
    }

    @Test
    fun runningTimerCountsToNow() {
        val log = TestLog().entry(qa, t("19:00"), null)
        assertEquals(mapOf<EntityId?, Int>(qa to 60), QuestReport.dayMinutes(log.projection, day, zone, now))
    }

    @Test
    fun weekSumsMondayToSunday() {
        val log = TestLog().entry(qa, t("09:00", "2026-11-23"), t("10:00", "2026-11-23"))
            .entry(qb, t("09:00", "2026-11-29"), t("09:30", "2026-11-29"))
            .entry(null, t("09:00", "2026-11-25"), t("09:15", "2026-11-25"))
            .entry(qa, t("09:00", "2026-11-30"), t("10:00", "2026-11-30"))
        val w = QuestReport.weekMinutes(log.projection, day, zone, t("20:00", "2026-11-30"))
        assertEquals(LocalDate(2026, 11, 23), w.days.first().first)
        assertEquals(7, w.days.size)
        assertEquals(90, w.questMinutes)
        assertEquals(15, w.otherMinutes)
        assertEquals(mapOf(qa to 60, qb to 30), w.totalByQuest)
    }

    @Test
    fun sparklineEightWeeks() {
        val log = TestLog().entry(qa, t("09:00", "2026-11-23"), t("10:00", "2026-11-23"))
            .entry(qa, t("09:00", "2026-11-16"), t("09:30", "2026-11-16"))
        val s = QuestReport.sparkline(log.projection, qa, 8, day, zone, now)
        assertEquals(8, s.size)
        assertEquals(listOf(30, 60), s.takeLast(2))
        assertEquals(0, s.first())
    }

    @Test
    fun plannedOnlyInsideWork() {
        val w = EntityId.random()
        val log = TestLog().add(QuestCountsAsWork(qa, true), t("08:00"))
            .add(WorkStarted(w, t("09:00"), null), t("09:00")).add(WorkStopped(w, t("12:00")), t("12:00"))
            .entry(qa, t("11:00"), t("13:00"))
        assertEquals(PlannedSide(180, 60, 120), QuestReport.plannedVsSide(log.projection, day, day, zone, now))
    }

    @Test
    fun sideActivitiesNeverNegative() {
        val w = EntityId.random()
        val log = TestLog().add(QuestCountsAsWork(qa, true), t("08:00"))
            .add(WorkStarted(w, t("09:00"), null), t("09:00")).add(WorkStopped(w, t("10:00")), t("10:00"))
            .entry(qa, t("09:00"), t("10:00")).entry(qa, t("09:00"), t("10:00"))
        val r = QuestReport.plannedVsSide(log.projection, day, day, zone, now)
        assertEquals(60, r.plannedMinutes)
        assertEquals(0, r.sideMinutes)
    }

    @Test
    fun privateQuestNotPlanned() {
        val w = EntityId.random()
        val log = TestLog().add(WorkStarted(w, t("09:00"), null), t("09:00")).add(WorkStopped(w, t("10:00")), t("10:00"))
            .entry(qb, t("09:00"), t("09:30"))
        assertEquals(PlannedSide(60, 0, 60), QuestReport.plannedVsSide(log.projection, day, day, zone, now))
    }

    @Test
    fun deletedQuestTimeStillCounted() {
        val log = TestLog().add(QuestCreated(qa, "A", "rocket", QuestColor.Palette(0), 1.0), t("08:00"))
            .entry(qa, t("09:00"), t("10:00")).add(QuestDeleted(qa), t("11:00"))
        assertEquals(mapOf(qa to 60), QuestReport.questTotals(log.projection, now))
    }

    @Test
    fun lastWeeksOldestFirst() {
        val log = TestLog().entry(qa, t("09:00", "2026-11-16"), t("10:00", "2026-11-16"))
        val l = QuestReport.lastWeeks(log.projection, 6, day, zone, now)
        assertEquals(6, l.size)
        assertEquals(LocalDate(2026, 11, 23), l.last().first)
        assertEquals(60, l[4].second)
    }
}
