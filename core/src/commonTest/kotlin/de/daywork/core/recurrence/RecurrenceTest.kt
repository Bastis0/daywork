package de.daywork.core.recurrence

import de.daywork.core.command.TaskCommands
import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.Projector
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class RecurrenceTest {
    private val a = DeviceId("Pixel-8_a3f2")
    private val b = DeviceId("Laptop_0b1c")
    private val events = mutableListOf<Event>()
    private var minute = 0
    private fun d(s: String) = LocalDate.parse(s)

    private fun add(ps: List<Payload>, device: DeviceId = a): List<Event> {
        minute++
        val at = Instant.parse("2026-11-24T08:00:00Z") + minute.minutes
        return ps.map { Event(EntityId.random(), device, events.size + 1L, at, 60, it) }.also { events += it }
    }
    private val s: QuestState get() = Projector.project(events).quests

    private fun rule(every: Int, unit: RepeatUnit, start: String, end: String? = null, pin: Pin = Pin.NONE) =
        Recurrence(EntityId.random(), "Rule", null, every, unit, d(start), end?.let { d(it) }, pin, "Europe/Berlin", "", false)

    private fun addRule(title: String, every: Int, unit: RepeatUnit, start: String, pin: Pin = Pin.NONE, end: String? = null): EntityId {
        val ps = TaskCommands.setRecurrence(null, title, null, every, unit, d(start), end?.let { d(it) }, pin, "Europe/Berlin", "")
        add(ps)
        return s.recurrences.values.single { it.title == title }.id
    }

    @Test
    fun dailyEveryTwoDays() = assertEquals(
        listOf("2026-11-24", "2026-11-26", "2026-11-28", "2026-11-30").map { d(it) },
        Occurrences.dates(rule(2, RepeatUnit.DAY, "2026-11-24"), d("2026-11-24"), d("2026-11-30")),
    )

    @Test
    fun weeklyKeepsWeekday() = assertEquals(
        listOf("2026-11-30", "2026-12-07").map { d(it) },
        Occurrences.dates(rule(1, RepeatUnit.WEEK, "2026-11-23"), d("2026-11-24"), d("2026-12-07")),
    )

    @Test
    fun monthlyClampsToMonthEnd() = assertEquals(
        listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30").map { d(it) },
        Occurrences.dates(rule(1, RepeatUnit.MONTH, "2027-01-31"), d("2027-01-01"), d("2027-04-30")),
    )

    @Test
    fun yearlyLeapDay() = assertEquals(
        listOf("2028-02-29", "2029-02-28").map { d(it) },
        Occurrences.dates(rule(1, RepeatUnit.YEAR, "2028-02-29"), d("2028-01-01"), d("2029-12-31")),
    )

    @Test
    fun endDateIsInclusive() = assertEquals(
        listOf("2026-11-29", "2026-11-30").map { d(it) },
        Occurrences.dates(rule(1, RepeatUnit.DAY, "2026-11-29", end = "2026-11-30"), d("2026-11-01"), d("2026-12-31")),
    )

    @Test
    fun virtualOccurrenceListed() {
        addRule("Zeiterfassung prüfen", 2, RepeatUnit.DAY, "2026-11-24")
        val list = Occurrences.tasksOn(s, d("2026-11-26"))
        assertEquals(1, list.size)
        assertTrue(list.single().virtual)
        assertEquals("Zeiterfassung prüfen", list.single().task.title)
        assertTrue(Occurrences.tasksOn(s, d("2026-11-25")).isEmpty())
    }

    @Test
    fun movedOccurrenceDoesNotReappear() {
        val r = addRule("Mail", 1, RepeatUnit.DAY, "2026-11-24")
        val (id, ps) = TaskCommands.materialize(s, r, d("2026-11-26"))
        add(ps)
        add(TaskCommands.move(s, id, d("2026-11-27")))
        assertTrue(Occurrences.tasksOn(s, d("2026-11-26")).isEmpty())
        val on27 = Occurrences.tasksOn(s, d("2026-11-27"))
        assertEquals(2, on27.size)   // its own occurrence (virtual) + the moved one
        assertEquals(1, on27.count { !it.virtual && it.task.id == id })
    }

    @Test
    fun deletedOccurrenceSkipped() {
        val r = addRule("Mail", 1, RepeatUnit.DAY, "2026-11-24")
        val (id, ps) = TaskCommands.materialize(s, r, d("2026-11-28"))
        add(ps)
        add(TaskCommands.delete(s, id))
        assertTrue(Occurrences.tasksOn(s, d("2026-11-28")).isEmpty())
    }

    @Test
    fun concurrentMaterializationYieldsOneTask() {
        val r = addRule("Mail", 1, RepeatUnit.DAY, "2026-11-24")
        val before = s
        val (idA, psA) = TaskCommands.materialize(before, r, d("2026-11-26"))
        val (idB, psB) = TaskCommands.materialize(before, r, d("2026-11-26"))
        add(psA, a)
        add(psB, b)
        add(TaskCommands.setDone(Projector.project(events).quests.copy(), idB, true), b)
        val list = Occurrences.tasksOn(s, d("2026-11-26"))
        assertEquals(1, list.size)
        assertEquals(idA, list.single().task.id)
        assertTrue(list.single().task.done)
    }

    @Test
    fun pinTopAndBottom() {
        addRule("Oben", 1, RepeatUnit.DAY, "2026-11-24", pin = Pin.TOP)
        addRule("Unten", 1, RepeatUnit.DAY, "2026-11-24", pin = Pin.BOTTOM)
        add(TaskCommands.create(s, "Normal", d("2026-11-25"), null, top = true))
        assertEquals(listOf("Oben", "Normal", "Unten"), Occurrences.tasksOn(s, d("2026-11-25")).map { it.task.title })
    }

    @Test
    fun ruleChangeKeepsMaterialized() {
        val r = addRule("Alt", 1, RepeatUnit.DAY, "2026-11-24")
        add(TaskCommands.materialize(s, r, d("2026-11-26")).second)
        val rule = s.recurrences.getValue(r)
        add(TaskCommands.setRecurrence(r, "Neu", null, 1, RepeatUnit.DAY, rule.start, null, Pin.NONE, rule.zone, ""))
        assertEquals("Alt", Occurrences.tasksOn(s, d("2026-11-26")).single().task.title)
        assertEquals("Neu", Occurrences.tasksOn(s, d("2026-11-28")).single().task.title)
    }

    @Test
    fun deletedRuleStopsVirtuals() {
        val r = addRule("Mail", 1, RepeatUnit.DAY, "2026-11-24")
        add(TaskCommands.materialize(s, r, d("2026-11-26")).second)
        add(TaskCommands.deleteRecurrence(s, r))
        assertTrue(Occurrences.tasksOn(s, d("2026-11-30")).isEmpty())
        assertEquals(1, Occurrences.tasksOn(s, d("2026-11-26")).size)
        assertFalse(Occurrences.tasksOn(s, d("2026-11-26")).single().virtual)
    }

    @Test
    fun betweenGroupsByDate() {
        addRule("Mail", 1, RepeatUnit.DAY, "2026-11-24")
        val m = Occurrences.tasksBetween(s, d("2026-11-24"), d("2026-11-26"))
        assertEquals(3, m.size)
        assertTrue(m.values.all { it.size == 1 })
    }

    @Test
    fun taskBecomesFirstOccurrence() {
        add(TaskCommands.create(s, "Wochenbericht", d("2026-11-27"), null, top = false))
        val t = s.tasksOn(d("2026-11-27")).single()
        add(TaskCommands.makeRecurring(s, t.id, 1, RepeatUnit.WEEK, null, Pin.NONE, "Europe/Berlin"))
        assertEquals(listOf(false), Occurrences.tasksOn(s, d("2026-11-27")).map { it.virtual })
        assertEquals("Wochenbericht", Occurrences.tasksOn(s, d("2026-12-04")).single().task.title)
    }
}
