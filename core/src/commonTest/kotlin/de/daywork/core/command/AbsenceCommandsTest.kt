package de.daywork.core.command

import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

class AbsenceCommandsTest {
    private val at = Instant.parse("2026-11-24T08:00:00Z")
    private val d = LocalDate.parse("2026-11-24")
    private val range = TimeRange(LocalTime(13, 0), LocalTime(15, 0))

    @Test
    fun defaultCreditedTable() {
        for (k in listOf(AbsenceKind.VACATION, AbsenceKind.SICK, AbsenceKind.OVERTIME_COMP)) {
            assertTrue(AbsenceCommands.defaultCredited(k, FullDay))
            assertTrue(AbsenceCommands.defaultCredited(k, range))
        }
        assertTrue(AbsenceCommands.defaultCredited(AbsenceKind.CHILD_SICK, FullDay))
        assertEquals(false, AbsenceCommands.defaultCredited(AbsenceKind.CHILD_SICK, range))
    }

    @Test
    fun saveCreatesThenEdits() {
        val log = TestLog()
        val created = assertIs<AbsenceSet>(AbsenceCommands.save(null, AbsenceKind.VACATION, d, d, FullDay, true, "").single())
        log.add(created, at)
        log.add(AbsenceCommands.save(created.absence, AbsenceKind.SICK, d, d.plusDays(1), FullDay, true, "Arzt"), at)
        val a = log.projection.absences.single()
        assertEquals(created.absence, a.id)
        assertEquals(AbsenceKind.SICK, a.kind)
        assertEquals("Arzt", a.note)
    }

    @Test
    fun voidRemovesAbsence() {
        val log = TestLog()
        val created = AbsenceCommands.save(null, AbsenceKind.VACATION, d, d, FullDay, true, "")
        log.add(created, at)
        log.add(AbsenceCommands.void(log.projection, (created.single() as AbsenceSet).absence), at)
        assertTrue(log.projection.absences.isEmpty())
    }

    @Test
    fun voidUnknownFails() {
        assertFailsWith<IllegalArgumentException> { AbsenceCommands.void(TestLog().projection, EntityId.random()) }
    }

    private fun LocalDate.plusDays(n: Int) = LocalDate.fromEpochDays(toEpochDays() + n)
}
