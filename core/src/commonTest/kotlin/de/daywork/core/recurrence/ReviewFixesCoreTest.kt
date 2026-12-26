package de.daywork.core.recurrence

import de.daywork.core.command.TaskCommands
import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.Projector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class ReviewFixesCoreTest {
    private val a = DeviceId("Pixel-8_a3f2")
    private val b = DeviceId("Laptop_0b1c")
    private val events = mutableListOf<Event>()
    private var minute = 0
    private val day = LocalDate(2026, 11, 26)
    private fun now() = Instant.parse("2026-11-26T08:00:00Z") + minute.minutes
    private fun add(ps: List<Payload>, device: DeviceId = a): List<Event> {
        minute++
        return ps.map { Event(EntityId.random(), device, events.size + 1L, now(), 60, it) }.also { events += it }
    }
    private val p get() = Projector.project(events)

    /** I3: a timer on a merged (aliased) task belongs to the task it was merged into. */
    @Test
    fun timerOfAliasedTaskFollowsMerge() {
        add(TaskCommands.setRecurrence(null, "Mail", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", ""))
        val r = p.quests.recurrences.keys.single()
        val before = p.quests
        val (idA, psA) = TaskCommands.materialize(before, r, day)
        val (idB, psB) = TaskCommands.materialize(before, r, day)
        add(psA, a)
        add(psB, b)
        add(listOf(TaskTimerStarted(EntityId.random(), idB, null, now())), b)
        assertEquals(idA, p.runningTimer?.task)
        assertEquals(idA, p.timers.single().task)
    }

    /** I4: two devices edit the same rule concurrently → hint, not silent. */
    @Test
    fun concurrentRuleEditsGiveHint() {
        add(TaskCommands.setRecurrence(null, "Mail", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", ""))
        val rule = p.quests.recurrences.values.single()
        val s = p.quests
        add(TaskCommands.setRecurrence(rule.id, "Mail A", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", s), a)
        add(TaskCommands.setRecurrence(rule.id, "Mail B", null, 2, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", s), b)
        assertEquals("Mail B", p.quests.recurrences.getValue(rule.id).title)
        assertTrue(p.quests.hints.any { it.entity == rule.id }, p.quests.hints.toString())
    }

    /** I4: an edit that did not know about a delete brings the rule back, but not silently. */
    @Test
    fun editAfterDeleteGivesHint() {
        add(TaskCommands.setRecurrence(null, "Mail", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", ""))
        val rule = p.quests.recurrences.values.single()
        val s = p.quests
        add(TaskCommands.deleteRecurrence(s, rule.id), a)
        add(TaskCommands.setRecurrence(rule.id, "Mail neu", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", s), b)
        assertTrue(p.quests.hints.any { it.entity == rule.id })
    }
}
