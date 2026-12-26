package de.daywork.core.command

import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.EntityId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class RemindersTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private fun at(date: String, hhmm: String): Instant = LocalDateTime(LocalDate.parse(date), LocalTime.parse(hhmm)).toInstant(zone)
    private fun running(start: Instant) = TestLog().add(WorkStarted(EntityId.random(), start, null), start).projection

    @Test
    fun nothingWhenNotRunning() {
        val id = EntityId.random()
        val p = TestLog().add(WorkStarted(id, at("2026-11-24", "07:00"), null), at("2026-11-24", "07:00"))
            .add(WorkStopped(id, at("2026-11-24", "17:00")), at("2026-11-24", "17:00")).projection
        assertTrue(Reminders.check(p, at("2026-11-24", "23:00"), zone).isEmpty())
    }

    @Test
    fun lateReminderAfter22() {
        val p = running(at("2026-11-24", "18:00"))
        assertTrue(Reminder.StillWorkingLate in Reminders.check(p, at("2026-11-24", "22:05"), zone))
        assertFalse(Reminder.StillWorkingLate in Reminders.check(p, at("2026-11-24", "21:55"), zone))
    }

    @Test
    fun lateHourIsConfigurable() {
        val p = running(at("2026-11-24", "18:00"))
        val s = ReminderSettings(lateHour = LocalTime(20, 0))
        assertTrue(Reminder.StillWorkingLate in Reminders.check(p, at("2026-11-24", "20:30"), zone, s))
    }

    @Test
    fun tooLongAfter10h() {
        val p = running(at("2026-11-24", "07:00"))
        assertTrue(Reminder.TooLong in Reminders.check(p, at("2026-11-24", "17:01"), zone))
        assertFalse(Reminder.TooLong in Reminders.check(p, at("2026-11-24", "16:59"), zone))
    }

    @Test
    fun runningSinceYesterday() {
        val start = at("2026-11-23", "16:30")
        val reminders = Reminders.check(running(start), at("2026-11-24", "07:45"), zone)
        assertTrue(Reminder.RunningSinceYesterday(start) in reminders)
        val today = Reminders.check(running(at("2026-11-24", "06:00")), at("2026-11-24", "07:45"), zone)
        assertTrue(today.none { it is Reminder.RunningSinceYesterday })
    }
}
