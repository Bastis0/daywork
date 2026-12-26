package de.daywork.core.command

import de.daywork.core.event.Event
import de.daywork.core.event.EventCodec
import de.daywork.core.event.Payload
import de.daywork.core.event.RecurrenceScheduled
import de.daywork.core.event.RecurrenceSet
import de.daywork.core.event.TaskCreated
import de.daywork.core.event.TaskScheduled
import de.daywork.core.event.schemaOf
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Projector
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Task
import de.daywork.core.recurrence.Occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

class PlannedTimeTest {
    private val a = DeviceId("A_0001")
    private val b = DeviceId("B_0002")
    private var clock = Instant.parse("2026-11-24T08:00:00Z")
    private val seq = mutableMapOf<DeviceId, Long>()
    private val events = mutableListOf<Event>()
    private val day = LocalDate(2026, 12, 7)
    private val call = PlannedTime(LocalTime(15, 30), LocalTime(17, 0), 10)

    private val p get() = Projector.project(events)
    private val s: QuestState get() = p.quests

    private fun add(l: List<Payload>, d: DeviceId = a) = l.forEach {
        clock += 1.minutes
        seq[d] = (seq[d] ?: 0) + 1
        events += Event(EntityId.random(), d, seq.getValue(d), clock, 60, it)
    }

    private fun task(title: String = "Call"): EntityId {
        add(TaskCommands.create(s, title, day, null, top = false))
        return s.visibleTasks.first { it.title == title }.id
    }

    private fun get(id: EntityId): Task = s.task(id)!!

    private fun rule(): EntityId {
        add(TaskCommands.setRecurrence(null, "Jour fixe", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", ""))
        return s.activeRecurrences.single().id
    }

    @Test
    fun timeSetChangedAndCleared() {
        val t = task()
        assertNull(get(t).time)
        add(TaskCommands.schedule(s, t, call))
        assertEquals(call, get(t).time)
        assertEquals(emptyList(), TaskCommands.schedule(s, t, call))
        val later = call.copy(start = LocalTime(16, 0), reminderMinutes = null)
        add(TaskCommands.schedule(s, t, later))
        assertEquals(later, get(t).time)
        add(TaskCommands.schedule(s, t, null))
        assertNull(get(t).time)
    }

    @Test
    fun invalidRangeIsRefused() {
        val t = EntityId("t")
        val h = { x: Int -> LocalTime(x, 0) }
        for (f in listOf<() -> Payload>(
            { TaskScheduled(t, h(10), h(10)) }, { TaskScheduled(t, h(11), h(10)) }, { TaskScheduled(t, h(10), null) }, { TaskScheduled(t, null, h(10)) },
            { TaskScheduled(t, null, null, 10) }, { TaskScheduled(t, h(9), h(10), 0) }, { RecurrenceScheduled(t, h(11), h(10)) },
        )) assertFailsWith<IllegalArgumentException> { f() }
        val id = task()
        assertFailsWith<IllegalArgumentException> { TaskCommands.schedule(s, id, call.copy(reminderMinutes = 7)) }
    }

    /** Minutes another version wrote are shown and may stay. */
    @Test
    fun unknownReminderIsKept() {
        val t = task()
        add(listOf(TaskScheduled(t, call.start, call.end, 45)))
        assertEquals(45, get(t).time!!.reminderMinutes)
        add(TaskCommands.schedule(s, t, get(t).time!!.copy(end = LocalTime(18, 0))))
        assertEquals(45, get(t).time!!.reminderMinutes)
    }

    @Test
    fun moveKeepsTime() {
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        add(TaskCommands.move(s, t, LocalDate(2026, 12, 9)))
        assertEquals(call, get(t).time)
        assertEquals(LocalDate(2026, 12, 9), get(t).date)
    }

    @Test
    fun deletedAndRestoredKeepsTime() {
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        add(TaskCommands.delete(s, t))
        add(TaskCommands.restore(s, t))
        assertEquals(call, get(t).time)
    }

    @Test
    fun occurrenceTakesTimeOfRule() {
        val r = rule()
        add(TaskCommands.scheduleRecurrence(s, r, call))
        assertEquals(call, Occurrences.tasksOn(s, day).single().task.time)
        val (id, l) = TaskCommands.materialize(s, r, day)
        add(l)
        assertEquals(call, get(id).time)
    }

    @Test
    fun ownTimeOfOccurrenceWins() {
        val r = rule()
        add(TaskCommands.scheduleRecurrence(s, r, call))
        val (id, l) = TaskCommands.materialize(s, r, day)
        add(l)
        val own = PlannedTime(LocalTime(9, 0), LocalTime(10, 0), 15)
        add(TaskCommands.schedule(s, id, own))
        add(TaskCommands.scheduleRecurrence(s, r, call.copy(end = LocalTime(18, 0))))
        assertEquals(own, get(id).time)
        assertEquals(LocalTime(18, 0), Occurrences.tasksOn(s, LocalDate(2026, 12, 8)).single().task.time!!.end)
    }

    @Test
    fun ruleChangeNeverAltersExistingOccurrences() {
        val r = rule()
        val (id, l) = TaskCommands.materialize(s, r, day)   // rule without a time
        add(l)
        add(TaskCommands.scheduleRecurrence(s, r, call))
        assertNull(get(id).time)
        add(TaskCommands.scheduleRecurrence(s, r, null))
        assertNull(Occurrences.tasksOn(s, LocalDate(2026, 12, 8)).single().task.time)
    }

    @Test
    fun clearedOccurrenceStaysCleared() {
        val r = rule()
        add(TaskCommands.scheduleRecurrence(s, r, call))
        val (id, l) = TaskCommands.materialize(s, r, day)
        add(l)
        add(TaskCommands.schedule(s, id, null))
        add(TaskCommands.scheduleRecurrence(s, r, call.copy(reminderMinutes = 30)))
        assertNull(get(id).time)
    }

    @Test
    fun editingTheRuleKeepsItsTime() {
        val r = rule()
        add(TaskCommands.scheduleRecurrence(s, r, call))
        add(TaskCommands.setRecurrence(r, "Neu", null, 2, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", s))
        assertEquals("Neu" to call, s.recurrences.getValue(r).let { it.title to it.time })
        assertEquals(emptyList(), s.hints)
    }

    /** An app without times edits the rule: its base is the last rule event, no false conflict. */
    @Test
    fun oldAppEditingTheRuleGivesNoHint() {
        val r = rule()
        val base = s.recurrences.getValue(r).lastEvent
        add(TaskCommands.scheduleRecurrence(s, r, call))
        add(listOf(RecurrenceSet(r, "Alt", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin", "", base)), b)
        assertEquals(emptyList(), s.hints)
        assertEquals(call, s.recurrences.getValue(r).time)
    }

    @Test
    fun makeRecurringTakesTheTime() {
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        add(TaskCommands.makeRecurring(s, t, 1, RepeatUnit.WEEK, null, Pin.NONE, "Europe/Berlin"))
        assertEquals(call, get(t).time)
        assertEquals(call, Occurrences.tasksOn(s, LocalDate(2026, 12, 14)).single().task.time)
    }

    @Test
    fun concurrentTimesGiveHint() {
        val t = task()
        val before = s
        val other = PlannedTime(LocalTime(9, 0), LocalTime(10, 0), 10)
        add(TaskCommands.schedule(before, t, call), a)
        add(TaskCommands.schedule(before, t, other), b)
        assertEquals(other, get(t).time)
        val h = s.hints.single()
        assertEquals(listOf("time", "09:00–10:00", "15:30–17:00"), listOf(h.field, h.kept, h.lost))
    }

    /** A title change at the same time is no conflict. */
    @Test
    fun concurrentTitleAndTimeGiveNoHint() {
        val t = task()
        val before = s
        add(TaskCommands.schedule(before, t, call), a)
        add(TaskCommands.change(before, t, title = "Neu"), b)
        assertEquals(emptyList(), s.hints)
        assertEquals("Neu" to call, get(t).let { it.title to it.time })
    }

    @Test
    fun concurrentRuleTimesGiveHint() {
        val r = rule()
        val before = s
        add(TaskCommands.scheduleRecurrence(before, r, call), a)
        add(TaskCommands.scheduleRecurrence(before, r, call.copy(end = LocalTime(18, 0))), b)
        assertEquals("time", s.hints.single().field)
    }

    /** The times may arrive before the task or rule (other device, clock differences). */
    @Test
    fun timesWaitForTheirTaskAndRule() {
        val t = EntityId("t1"); val r = EntityId("r1")
        add(listOf(TaskScheduled(t, call.start, call.end), RecurrenceScheduled(r, call.start, call.end)), b)
        add(listOf(TaskCreated(t, "X", day, null, 1.0), RecurrenceSet(r, "R", null, 1, RepeatUnit.DAY, day, null, Pin.NONE, "Europe/Berlin")), a)
        assertEquals(call.copy(reminderMinutes = null), get(t).time)
        assertEquals(call.copy(reminderMinutes = null), s.recurrences.getValue(r).time)
    }

    @Test
    fun oldAppSkipsOnlyTheseLines() {
        assertEquals(3, schemaOf(TaskScheduled(EntityId("t"), null, null)))
        assertEquals(3, schemaOf(RecurrenceScheduled(EntityId("t"), null, null)))
        assertEquals(2, schemaOf(TaskCreated(EntityId("t"), "X", day, null, 1.0)))
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        val lines = events.map { EventCodec.encodeLine(it) }
        assertEquals(listOf(2, 3), lines.map { Regex("\"v\":(\\d+)").find(it)!!.groupValues[1].toInt() })
        // What 1.0.x sees: everything but version 3.
        val old = Projector.project(lines.filter { "\"v\":3" !in it }.map { EventCodec.decodeLine(it) })
        assertEquals("Call", old.quests.task(t)!!.title)
    }

    @Test
    fun linesRoundTrip() {
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        add(TaskCommands.schedule(s, t, null))
        assertEquals(events, events.map { EventCodec.decodeLine(EventCodec.encodeLine(it)) })
        assertTrue("\"start\":\"15:30\"" in EventCodec.encodeLine(events[1]), EventCodec.encodeLine(events[1]))
    }

    @Test
    fun plannedTimeNeverCountsAsWorkOrFocus() {
        val t = task()
        add(TaskCommands.schedule(s, t, call))
        assertEquals(emptyList(), p.sections)
        assertEquals(emptyList(), p.timers)
    }
}
