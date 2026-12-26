package de.daywork.core.projection

import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.AbsenceVoided
import de.daywork.core.event.ConflictResolved
import de.daywork.core.event.Event
import de.daywork.core.event.FullDay
import de.daywork.core.event.Payload
import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.Resolution
import de.daywork.core.event.ScheduleSet
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

class ProjectorTest {
    private val a = DeviceId("Pixel-8_a3f2")
    private val b = DeviceId("Laptop_0b1c")
    private var seq = 0L
    private var n = 0

    private fun id(k: Int) = EntityId("00000000-0000-4000-8000-${k.toString().padStart(12, '0')}")
    private fun t(hhmm: String, date: String = "2026-11-24") = Instant.parse("${date}T$hhmm:00Z")

    /** Event created at [at] (default: the payload's own time) on [device]. */
    private fun ev(payload: Payload, at: Instant, device: DeviceId = a) = Event(id(1000 + ++n), device, ++seq, at, 60, payload)

    private val s1 = id(1)
    private val s2 = id(2)

    @Test
    fun startStopBuildsSection() {
        val p = Projector.project(listOf(ev(WorkStarted(s1, t("08:00"), Place.OFFICE), t("08:00")), ev(WorkStopped(s1, t("12:00")), t("12:00"))))
        val s = p.sections.single()
        assertEquals(t("08:00"), s.start)
        assertEquals(t("12:00"), s.end)
        assertEquals(Place.OFFICE, s.place)
        assertEquals(a, s.device)
        assertFalse(s.edited)
        assertNull(p.runningSection)
    }

    @Test
    fun correctionKeepsHistoryAndMarksEdited() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00")),
            ev(WorkStopped(s1, t("14:00", "2026-11-25")), t("14:00", "2026-11-25")),   // 30 h
            ev(WorkCorrected(s1, end = t("16:30")), t("15:00", "2026-11-25")),
        )
        val s = Projector.project(events).sections.single()
        assertEquals(t("16:30"), s.end)
        assertEquals(t("08:00"), s.start)
        assertTrue(s.edited)
        assertEquals(3, s.history.size)
    }

    @Test
    fun correctionCanClearPlace() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), Place.HOME), t("08:00")),
            ev(WorkCorrected(s1, clearPlace = true), t("09:00")),
        )
        assertNull(Projector.project(events).sections.single().place)
    }

    @Test
    fun voidedSectionMovesToVoided() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00")),
            ev(WorkStopped(s1, t("09:00")), t("09:00")),
            ev(WorkVoided(s1, "test"), t("10:00")),
        )
        val p = Projector.project(events)
        assertTrue(p.sections.isEmpty())
        assertEquals(s1, p.voided.single().id)
        assertEquals(3, p.voided.single().history.size)
    }

    @Test
    fun runningSectionHasNoEnd() {
        val p = Projector.project(listOf(ev(WorkStarted(s1, t("08:00"), null), t("08:00"))))
        assertEquals(s1, p.runningSection?.id)
        assertNull(p.sections.single().end)
    }

    @Test
    fun secondStopDoesNotExtend() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00")),
            ev(WorkStopped(s1, t("12:00")), t("12:00"), a),
            ev(WorkStopped(s1, t("13:00")), t("13:00"), b),
        )
        val s = Projector.project(events).sections.single()
        assertEquals(t("12:00"), s.end)
        assertEquals(3, s.history.size)
    }

    @Test
    fun stopOrderedBeforeStartStillApplies() {
        // clocks of two devices differ: stop event created "before" the start event
        val events = listOf(
            ev(WorkStopped(s1, t("12:00")), t("07:59"), b),
            ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a),
        )
        assertEquals(t("12:00"), Projector.project(events).sections.single().end)
    }

    private fun overlapping() = listOf(
        ev(WorkStarted(s1, t("08:00"), Place.OFFICE), t("08:00"), a),
        ev(WorkStopped(s1, t("12:00")), t("12:00"), a),
        ev(WorkStarted(s2, t("09:00"), Place.HOME), t("09:00"), b),
        ev(WorkStopped(s2, t("10:00")), t("10:00"), b),
    )

    @Test
    fun overlapFromTwoDevicesIsConflict() {
        val p = Projector.project(overlapping())
        assertEquals(listOf(Conflict(setOf(s1, s2))), p.conflicts)
        assertEquals(2, p.sections.size)
    }

    @Test
    fun touchingSectionsAreNoConflict() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00")), ev(WorkStopped(s1, t("12:00")), t("12:00")),
            ev(WorkStarted(s2, t("12:00"), null), t("12:00")), ev(WorkStopped(s2, t("13:00")), t("13:00")),
        )
        assertTrue(Projector.project(events).conflicts.isEmpty())
    }

    @Test
    fun runningSectionOverlapsLaterStart() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a),
            ev(WorkStarted(s2, t("09:00"), null), t("09:00"), b),
        )
        assertEquals(listOf(Conflict(setOf(s1, s2))), Projector.project(events).conflicts)
    }

    @Test
    fun mergeResolutionYieldsOneSection() {
        val p = Projector.project(overlapping() + ev(ConflictResolved(listOf(s1, s2), Resolution.MERGE), t("13:00")))
        val s = p.sections.single()
        assertEquals(t("08:00"), s.start)
        assertEquals(t("12:00"), s.end)
        assertEquals(Place.OFFICE, s.place)
        assertTrue(s.edited)
        assertTrue(p.conflicts.isEmpty())
    }

    @Test
    fun keepFirstVoidsLaterSection() {
        val p = Projector.project(overlapping() + ev(ConflictResolved(listOf(s1, s2), Resolution.KEEP_FIRST), t("13:00")))
        assertEquals(listOf(s1), p.sections.map { it.id })
        assertEquals(listOf(s2), p.voided.map { it.id })
        assertTrue(p.conflicts.isEmpty())
    }

    @Test
    fun keepAsIsClearsConflict() {
        val p = Projector.project(overlapping() + ev(ConflictResolved(listOf(s2, s1), Resolution.KEEP_AS_IS), t("13:00")))
        assertEquals(2, p.sections.size)
        assertTrue(p.conflicts.isEmpty())
    }

    @Test
    fun keepAsIsReturnsWhenAThirdSectionOverlaps() {
        val s3 = id(3)
        val p = Projector.project(
            overlapping() + ev(ConflictResolved(listOf(s1, s2), Resolution.KEEP_AS_IS), t("13:00")) +
                ev(WorkStarted(s3, t("11:00"), null), t("13:01")) + ev(WorkStopped(s3, t("11:30")), t("13:02")),
        )
        assertEquals(listOf(Conflict(setOf(s1, s2, s3))), p.conflicts)
    }

    private val vac = id(10)

    @Test
    fun absenceSetReplacesPrevious() {
        val events = listOf(
            ev(AbsenceSet(vac, AbsenceKind.VACATION, LocalDate(2026, 12, 21), LocalDate(2026, 12, 23), FullDay, true), t("08:00")),
            ev(AbsenceSet(vac, AbsenceKind.VACATION, LocalDate(2026, 12, 21), LocalDate(2026, 12, 30), FullDay, true, "länger"), t("09:00")),
        )
        val abs = Projector.project(events).absences.single()
        assertEquals(LocalDate(2026, 12, 30), abs.toDate)
        assertEquals("länger", abs.note)
    }

    @Test
    fun absenceVoidedRemoved() {
        val events = listOf(
            ev(AbsenceSet(vac, AbsenceKind.CHILD_SICK, LocalDate(2026, 12, 1), LocalDate(2026, 12, 1), TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false), t("08:00")),
            ev(AbsenceVoided(vac), t("09:00")),
        )
        assertTrue(Projector.project(events).absences.isEmpty())
    }

    @Test
    fun scheduleSortedByValidFrom() {
        val events = listOf(
            ev(ScheduleSet(LocalDate(2027, 1, 1), listOf(360, 360, 360, 360, 360, 0, 0), State.NW), t("08:00")),
            ev(ScheduleSet(LocalDate(2025, 1, 1), listOf(480, 480, 480, 480, 480, 0, 0), State.NW), t("09:00")),
        )
        assertEquals(listOf(LocalDate(2025, 1, 1), LocalDate(2027, 1, 1)), Projector.project(events).schedule.map { it.validFrom })
    }

    @Test
    fun scheduleWithSameValidFromIsReplaced() {
        val events = listOf(
            ev(ScheduleSet(LocalDate(2027, 1, 1), listOf(360, 360, 360, 360, 360, 0, 0), State.NW), t("08:00")),
            ev(ScheduleSet(LocalDate(2027, 1, 1), listOf(420, 420, 420, 420, 420, 0, 0), State.BY), t("09:00")),
        )
        val rule = Projector.project(events).schedule.single()
        assertEquals(420, rule.minutesMonToSun[0])
        assertEquals(State.BY, rule.state)
    }

    @Test
    fun questCountsAsWorkToggle() {
        val q = id(20)
        val q2 = id(21)
        val events = listOf(
            ev(QuestCountsAsWork(q, true), t("08:00")),
            ev(QuestCountsAsWork(q2, true), t("08:01")),
            ev(QuestCountsAsWork(q, false), t("09:00")),
        )
        assertEquals(setOf(q2), Projector.project(events).workQuests)
    }

    @Test
    fun runningTimer() {
        val t1 = id(30)
        val t2 = id(31)
        val events = listOf(
            ev(TaskTimerStarted(t1, id(40), id(20), t("08:00")), t("08:00")),
            ev(TaskTimerStopped(t1, t("09:00")), t("09:00")),
            ev(TaskTimerStarted(t2, id(41), null, t("09:30")), t("09:30")),
        )
        val p = Projector.project(events)
        assertEquals(2, p.timers.size)
        assertEquals(t2, p.runningTimer?.id)
        assertEquals(t("09:00"), p.timers.first { it.id == t1 }.end)
    }
    @Test
    fun mergeWithRunningSectionCanBeStopped() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a), ev(WorkStopped(s1, t("12:00")), t("12:00"), a),
            ev(WorkStarted(s2, t("11:00"), null), t("11:00"), b),
            ev(ConflictResolved(listOf(s1, s2), Resolution.MERGE), t("13:00")),
        )
        val merged = Projector.project(events)
        val running = merged.runningSection!!
        val stopped = Projector.project(events + ev(WorkStopped(running.id, t("17:00")), t("17:00")))
        assertNull(stopped.runningSection)
        assertEquals(t("17:00"), stopped.sections.single().end)
    }

    @Test
    fun laterStopOfMergedMemberEndsMergedSection() {
        val events = listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a), ev(WorkStopped(s1, t("12:00")), t("12:00"), a),
            ev(WorkStarted(s2, t("11:00"), null), t("11:00"), b),
            ev(ConflictResolved(listOf(s1, s2), Resolution.MERGE), t("13:00")),
            ev(WorkStopped(s2, t("16:00")), t("16:00"), b),
        )
        assertEquals(t("16:00"), Projector.project(events).sections.single().end)
    }

    @Test
    fun correctionAfterMergeApplies() {
        val events = overlapping() + ev(ConflictResolved(listOf(s1, s2), Resolution.MERGE), t("13:00")) +
            ev(WorkCorrected(s1, end = t("09:30")), t("14:00"))
        assertEquals(t("09:30"), Projector.project(events).sections.single().end)
    }

    @Test
    fun voidAfterMergeVoidsWholeSection() {
        val events = overlapping() + ev(ConflictResolved(listOf(s1, s2), Resolution.MERGE), t("13:00")) +
            ev(WorkVoided(s1), t("14:00"))
        val p = Projector.project(events)
        assertTrue(p.sections.isEmpty())
        assertEquals(1, p.voided.size)
    }

    @Test
    fun keepFirstKeepsTheListedSection() {
        val p = Projector.project(overlapping() + ev(ConflictResolved(listOf(s2, s1), Resolution.KEEP_FIRST), t("13:00")))
        assertEquals(listOf(s2), p.sections.map { it.id })
        assertEquals(listOf(s1), p.voided.map { it.id })
    }

    @Test
    fun timerStopOrderedBeforeStartStillApplies() {
        val timer = id(30)
        val events = listOf(
            ev(TaskTimerStopped(timer, t("09:00")), t("07:59"), b),
            ev(TaskTimerStarted(timer, id(40), null, t("08:00")), t("08:00"), a),
        )
        val p = Projector.project(events)
        assertNull(p.runningTimer)
        assertEquals(t("09:00"), p.timers.single().end)
    }

    private fun startedStopped(): List<Event> = listOf(
        ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a),
        ev(WorkStopped(s1, t("15:00")), t("15:00"), a),
    )

    @Test
    fun concurrentCorrectionsAreConflict() {
        val base = startedStopped()
        val ca = ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:00"), a)
        val cb = ev(WorkCorrected(s1, end = t("17:00"), base = base.last().id), t("18:05"), b)
        val p = Projector.project(base + ca + cb)
        assertEquals(listOf(CorrectionConflict(s1, listOf(ca.id, cb.id))), p.correctionConflicts)
        assertEquals(t("17:00"), p.sections.single().end)
    }

    @Test
    fun sameValueIsNoConflict() {
        val base = startedStopped()
        val p = Projector.project(base +
            ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:00"), a) +
            ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:05"), b))
        assertTrue(p.correctionConflicts.isEmpty())
    }

    @Test
    fun differentFieldsAreNoConflict() {
        val base = startedStopped()
        val p = Projector.project(base +
            ev(WorkCorrected(s1, start = t("07:30"), base = base.last().id), t("18:00"), a) +
            ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:05"), b))
        assertTrue(p.correctionConflicts.isEmpty())
        assertEquals(t("07:30"), p.sections.single().start)
        assertEquals(t("16:00"), p.sections.single().end)
    }

    @Test
    fun placeAndClearPlaceConflict() {
        val base = startedStopped()
        val p = Projector.project(base +
            ev(WorkCorrected(s1, place = Place.HOME, base = base.last().id), t("18:00"), a) +
            ev(WorkCorrected(s1, clearPlace = true, base = base.last().id), t("18:05"), b))
        assertEquals(1, p.correctionConflicts.size)
    }

    @Test
    fun laterCorrectionResolvesConflict() {
        val base = startedStopped()
        val cb = ev(WorkCorrected(s1, end = t("17:00"), base = base.last().id), t("18:05"), b)
        val ca = ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:00"), a)
        val p = Projector.project(base + ca + cb +
            ev(WorkCorrected(s1, end = t("16:30"), base = cb.id, known = listOf(ca.id, cb.id)), t("19:00"), a))
        assertTrue(p.correctionConflicts.isEmpty())
        assertEquals(t("16:30"), p.sections.single().end)
    }

    @Test
    fun sequentialCorrectionsAreNoConflict() {
        val base = startedStopped()
        val ca = ev(WorkCorrected(s1, end = t("16:00"), base = base.last().id), t("18:00"), a)
        val p = Projector.project(base + ca + ev(WorkCorrected(s1, end = t("17:00"), base = ca.id), t("18:05"), b))
        assertTrue(p.correctionConflicts.isEmpty())
    }

    @Test
    fun endBeforeStartIsInvalid() {
        val p = Projector.project(listOf(
            ev(WorkStarted(s1, t("08:00"), null), t("08:00"), a),
            ev(WorkStopped(s1, t("07:50")), t("07:50"), b),
        ))
        assertEquals(setOf(s1), p.invalidSections)
        assertEquals(1, p.sections.size)
    }
    @Test
    fun ownSecondCorrectionDoesNotHideConflict() {
        val base = startedStopped()
        val cb = ev(WorkCorrected(s1, end = t("11:30"), base = base.last().id), t("18:00"), b)
        val ca = ev(WorkCorrected(s1, end = t("12:00"), base = base.last().id), t("18:05"), a)
        val ca2 = ev(WorkCorrected(s1, start = t("07:45"), base = ca.id, known = listOf(ca.id)), t("18:10"), a)
        assertEquals(1, Projector.project(base + cb + ca + ca2).correctionConflicts.size)
    }

    @Test
    fun voidedAbsencesAreRememberedUntilSetAgain() {
        val id = EntityId("abs")
        val set = de.daywork.core.event.AbsenceSet(id, de.daywork.core.model.AbsenceKind.SICK, kotlinx.datetime.LocalDate(2026, 11, 2),
            kotlinx.datetime.LocalDate(2026, 11, 2), de.daywork.core.event.FullDay, true)
        val log = de.daywork.core.command.TestLog().add(set, Instant.parse("2026-11-02T08:00:00Z"))
        assertEquals(emptyList(), log.projection.voidedAbsences)
        log.add(de.daywork.core.event.AbsenceVoided(id), Instant.parse("2026-11-02T09:00:00Z"))
        assertEquals(listOf(id), log.projection.voidedAbsences.map { it.id })
        log.add(set, Instant.parse("2026-11-02T10:00:00Z"))
        assertEquals(emptyList(), log.projection.voidedAbsences)
    }
}
