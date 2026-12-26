package de.daywork.core.command

import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Projection
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Recurrence
import de.daywork.core.projection.Task
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class TaskRemindersTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val day = LocalDate(2026, 12, 7)
    private fun i(s: String) = Instant.parse(s)
    private fun time(h: Int, m: Int = 0, reminder: Int? = 10) = PlannedTime(LocalTime(h, m), LocalTime(h + 1, m), reminder)
    private fun task(id: String, time: PlannedTime?, date: LocalDate = day, done: Boolean = false, deleted: Boolean = false, rule: String? = null, occurrence: LocalDate? = null) =
        EntityId(id) to Task(EntityId(id), id, date, null, done, "", 1.0, rule?.let { EntityId(it) }, occurrence, deleted, emptyList(), time)
    private fun rule(id: String, time: PlannedTime?, unit: RepeatUnit = RepeatUnit.DAY, deleted: Boolean = false) =
        EntityId(id) to Recurrence(EntityId(id), id, null, 1, unit, day, null, Pin.NONE, "Europe/Berlin", "", deleted, null, time)
    private fun p(tasks: List<Pair<EntityId, Task>> = emptyList(), rules: List<Pair<EntityId, Recurrence>> = emptyList()) =
        Projection.EMPTY.copy(quests = QuestState(tasks = tasks.toMap(), recurrences = rules.toMap()))

    private val all = i("2026-12-06T00:00:00Z") to i("2026-12-09T00:00:00Z")
    private fun due(x: Projection, from: Instant = all.first, to: Instant = all.second, z: TimeZone = zone) = TaskReminders.due(x, from, to, z)

    @Test
    fun beforeTheStart() {
        val r = due(p(listOf(task("a", time(15, 30))))).single()
        assertEquals(listOf(i("2026-12-07T14:20:00Z"), i("2026-12-07T14:30:00Z"), i("2026-12-07T15:30:00Z")), listOf(r.at, r.start, r.end))
    }

    @Test
    fun doneDeletedUntimedOrSwitchedOffGiveNone() = assertEquals(emptyList(), due(p(listOf(
        task("done", time(9), done = true), task("deleted", time(9), deleted = true), task("untimed", null), task("off", time(9, reminder = null)),
    ), listOf(rule("gone", time(9), deleted = true)))))

    @Test
    fun windowIsOpenAtTheStartClosedAtTheEnd() {
        val x = p(listOf(task("a", time(15, 30))))
        val at = i("2026-12-07T14:20:00Z")
        assertEquals(0, due(x, at, at + 1.hours).size)
        assertEquals(1, due(x, at - 1.minutes, at).size)
        assertEquals(0, due(x, at - 2.minutes, at - 1.minutes).size)
        assertEquals(0, due(x, at, at - 1.hours).size)
    }

    @Test
    fun reminderOnTheDayBefore() = assertEquals(i("2026-12-06T22:05:00Z"), due(p(listOf(task("a", time(0, 5, reminder = 60))))).single().at)

    @Test
    fun movedTaskRemindsOnNewDay() {
        val later = LocalDate(2026, 12, 20)
        val x = p(listOf(task("a", time(9), date = later)))
        assertEquals(0, due(x).size)
        assertEquals(i("2026-12-20T07:50:00Z"), TaskReminders.next(x, all.first, zone)!!.at)
    }

    @Test
    fun virtualOccurrencesRemindButClaimedOnesDoNot() {
        val x = p(listOf(task("own", time(18), rule = "r", occurrence = day)), listOf(rule("r", time(9))))
        assertEquals(listOf("2026-12-07T16:50:00Z", "2026-12-08T07:50:00Z"), due(x).map { it.at.toString() })
    }

    @Test
    fun sameKeyBeforeAndAfterBecomingATask() {
        val virtual = due(p(rules = listOf(rule("r", time(9))))).first()
        val real = due(p(listOf(task("t", time(9), rule = "r", occurrence = day)), listOf(rule("r", time(9))))).first()
        assertEquals(virtual.key, real.key)
    }

    @Test
    fun clockChangeInSpringAndAutumn() {
        // 2027-03-28 02:00 → 03:00, 2026-10-25 03:00 → 02:00
        fun at(d: LocalDate, t: PlannedTime) = TaskReminders.next(p(listOf(task("a", t, date = d))), i("2026-10-01T00:00:00Z"), zone)!!.at
        assertEquals(i("2027-03-28T01:50:00Z"), at(LocalDate(2027, 3, 28), time(4)))
        assertEquals(i("2027-03-28T01:30:00Z"), at(LocalDate(2027, 3, 28), time(2, 40)))   // 02:40 does not exist: 03:40, 10 min before
        assertEquals(i("2026-10-25T02:50:00Z"), at(LocalDate(2026, 10, 25), time(4)))
        assertEquals(i("2026-10-25T00:20:00Z"), at(LocalDate(2026, 10, 25), time(2, 30)))   // the first 02:30
    }

    @Test
    fun otherZone() = assertEquals(i("2026-12-07T20:20:00Z"), due(p(listOf(task("a", time(15, 30)))), z = TimeZone.of("America/New_York")).single().at)

    @Test
    fun nextLooksFarAheadOnlyIfNeeded() {
        assertNull(TaskReminders.next(p(), all.first, zone))
        assertEquals(i("2027-12-07T07:50:00Z"), TaskReminders.next(p(rules = listOf(rule("r", time(9), RepeatUnit.YEAR))), i("2026-12-08T00:00:00Z"), zone)!!.at)
        assertEquals(i("2026-12-08T07:50:00Z"), TaskReminders.next(p(rules = listOf(rule("r", time(9)))), all.first + 2.days - 1.hours, zone)!!.at)
    }

    @Test
    fun findFollowsTheTask() {
        val id = due(p(rules = listOf(rule("r", time(9))))).first().task.task.id
        assertEquals(true, TaskReminders.find(p(rules = listOf(rule("r", time(9)))), id, day)!!.virtual)
        assertEquals("t", TaskReminders.find(p(listOf(task("t", time(9), rule = "r", occurrence = day)), listOf(rule("r", time(9)))), id, day)!!.task.id.value)
        assertNull(TaskReminders.find(p(), id, day))
        assertNull(TaskReminders.find(p(listOf(task("t", null, deleted = true))), EntityId("t"), day))
    }

    /** The phone's full-screen reminder looks its task up again when it is shown. */
    @Test
    fun ofGivesTheReminderOfAnOpenTask() {
        val r = TaskReminders.of(p(listOf(task("a", time(15, 30)))), EntityId("a"), day, zone)!!
        assertEquals(i("2026-12-07T14:20:00Z"), r.at)
        assertEquals(i("2026-12-07T14:30:00Z"), r.start)
        assertNull(TaskReminders.of(p(listOf(task("a", time(15, 30), done = true))), EntityId("a"), day, zone))
        assertNull(TaskReminders.of(p(listOf(task("a", null))), EntityId("a"), day, zone))
    }
}
