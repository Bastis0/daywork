package de.daywork.core.command

import de.daywork.core.event.ConflictResolved
import de.daywork.core.event.Resolution
import de.daywork.core.model.Place
import de.daywork.core.model.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class WorkCommandsPlan4Test {
    private fun t(hhmm: String) = Instant.parse("2026-11-24T$hhmm:00Z")

    @Test
    fun addPastCreatesClosedSection() {
        val log = TestLog()
        log.add(WorkCommands.addPast(log.projection, t("08:00"), t("12:00"), Place.OFFICE, now = t("13:00")), t("13:00"))
        val s = log.projection.sections.single()
        assertEquals(t("08:00"), s.start)
        assertEquals(t("12:00"), s.end)
        assertEquals(Place.OFFICE, s.place)
        assertNull(log.projection.runningSection)
    }

    @Test
    fun addPastRejectsEndBeforeStartOrInFuture() {
        val p = TestLog().projection
        assertFailsWith<IllegalArgumentException> { WorkCommands.addPast(p, t("08:00"), t("08:00"), null, t("13:00")) }
        assertFailsWith<IllegalArgumentException> { WorkCommands.addPast(p, t("09:00"), t("08:00"), null, t("13:00")) }
        assertFailsWith<IllegalArgumentException> { WorkCommands.addPast(p, t("12:00"), t("14:00"), null, t("13:00")) }
    }

    @Test
    fun addPastOverlappingIsFlaggedAsConflict() {
        val log = TestLog()
        log.add(WorkCommands.addPast(log.projection, t("08:00"), t("12:00"), null, t("13:00")), t("13:00"))
        log.add(WorkCommands.addPast(log.projection, t("11:00"), t("13:00"), null, t("13:00")), t("13:00"))
        assertEquals(1, log.projection.conflicts.size)
    }

    @Test
    fun voidHidesSectionButKeepsHistory() {
        val log = TestLog()
        log.add(WorkCommands.addPast(log.projection, t("08:00"), t("12:00"), null, t("13:00")), t("13:00"))
        val id = log.projection.sections.single().id
        log.add(WorkCommands.void(log.projection, id, "test"), t("13:05"))
        assertTrue(log.projection.sections.isEmpty())
        assertEquals(id, log.projection.voided.single().id)
    }

    @Test
    fun voidUnknownSectionFails() {
        assertFailsWith<IllegalArgumentException> { WorkCommands.void(TestLog().projection, EntityId.random(), "") }
    }

    @Test
    fun resolveEmitsSortedSectionsAndClearsConflict() {
        val log = TestLog()
        log.add(WorkCommands.addPast(log.projection, t("09:00"), t("12:00"), null, t("13:00")), t("13:00"))
        log.add(WorkCommands.addPast(log.projection, t("08:00"), t("10:00"), null, t("13:00")), t("13:00"))
        val p = log.projection
        val conflict = p.conflicts.single()
        val r = assertIs<ConflictResolved>(WorkCommands.resolve(p, conflict, Resolution.MERGE).single())
        assertEquals(p.sections.sortedBy { it.start }.map { it.id }, r.sections)
        log.add(r, t("13:10"))
        assertTrue(log.projection.conflicts.isEmpty())
    }

    @Test
    fun keepFirstListsChosenSectionFirst() {
        val log = TestLog()
        log.add(WorkCommands.addPast(log.projection, t("08:00"), t("10:00"), null, t("13:00")), t("13:00"))
        log.add(WorkCommands.addPast(log.projection, t("09:00"), t("12:00"), null, t("13:00")), t("13:00"))
        val p = log.projection
        val later = p.sections.maxBy { it.start }
        val r = assertIs<ConflictResolved>(WorkCommands.resolve(p, p.conflicts.single(), Resolution.KEEP_FIRST, keep = later.id).single())
        assertEquals(later.id, r.sections.first())
        log.add(r, t("13:10"))
        assertEquals(later.id, log.projection.sections.single().id)
    }

    @Test
    fun resolveUnknownConflictFails() {
        val p = TestLog().projection
        assertFailsWith<IllegalArgumentException> {
            WorkCommands.resolve(p, de.daywork.core.projection.Conflict(setOf(EntityId.random())), Resolution.MERGE)
        }
    }
}
