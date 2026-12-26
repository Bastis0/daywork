package de.daywork.core.command

import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.model.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class TimeEntryTest {
    private fun t(hhmm: String) = Instant.parse("2026-11-24T$hhmm:00Z")
    private val task = EntityId.random()
    private val quest = EntityId.random()
    private val now = t("18:00")

    @Test
    fun addPastEntry() {
        val log = TestLog().add(TimeEntryCommands.add(TestLog().projection, task, quest, t("09:00"), t("09:45"), now), now)
        val timer = log.projection.timers.single()
        assertEquals(t("09:00"), timer.start)
        assertEquals(t("09:45"), timer.end)
        assertEquals(quest, timer.quest)
    }

    @Test
    fun correctEntryMarksEdited() {
        val log = TestLog().add(TimeEntryCommands.add(TestLog().projection, task, null, t("09:00"), t("09:45"), now), now)
        val id = log.projection.timers.single().id
        log.add(TimeEntryCommands.correct(log.projection, id, quest = quest, end = t("10:00")), now)
        val timer = log.projection.timers.single()
        assertEquals(t("10:00"), timer.end)
        assertEquals(quest, timer.quest)
        assertTrue(timer.edited)
        log.add(TimeEntryCommands.correct(log.projection, id, clearQuest = true), now)
        assertNull(log.projection.timers.single().quest)
    }

    @Test
    fun voidAndRestore() {
        val log = TestLog().add(TimeEntryCommands.add(TestLog().projection, task, null, t("09:00"), t("09:45"), now), now)
        val id = log.projection.timers.single().id
        log.add(TimeEntryCommands.void(log.projection, id), now)
        assertTrue(log.projection.timers.isEmpty())
        assertEquals(id, log.projection.voidedTimers.single().id)
        log.add(TimeEntryCommands.restore(log.projection, id), now)
        assertEquals(id, log.projection.timers.single().id)
    }

    @Test
    fun addRejectsFuture() {
        assertFailsWith<IllegalArgumentException> { TimeEntryCommands.add(TestLog().projection, task, null, t("17:00"), t("19:00"), now) }
        assertFailsWith<IllegalArgumentException> { TimeEntryCommands.add(TestLog().projection, task, null, t("10:00"), t("10:00"), now) }
    }

    @Test
    fun correctRejectsEndBeforeStart() {
        val log = TestLog().add(TimeEntryCommands.add(TestLog().projection, task, null, t("09:00"), t("09:45"), now), now)
        assertFailsWith<IllegalArgumentException> { TimeEntryCommands.correct(log.projection, log.projection.timers.single().id, end = t("08:00")) }
    }

    @Test
    fun voidedRunningTimerIsNotRunning() {
        val id = EntityId.random()
        val log = TestLog().add(TaskTimerStarted(id, task, null, t("09:00")), t("09:00"))
        log.add(TimeEntryCommands.void(log.projection, id), t("09:10"))
        assertNull(log.projection.runningTimer)
    }

    @Test
    fun addDoesNotStartWork() {
        val log = TestLog().add(QuestCountsAsWork(quest, true), t("08:00"))
        log.add(TimeEntryCommands.add(log.projection, task, quest, t("09:00"), t("09:45"), now), now)
        assertTrue(log.projection.sections.isEmpty())
    }
}
