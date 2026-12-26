package de.daywork.app.platform

import de.daywork.app.settings.DeviceSettings
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Section
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class ReminderScheduleTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val settings = DeviceSettings()
    private fun at(s: String): Instant = LocalDateTime.parse(s).toInstant(zone)
    private fun running(start: String) = Section(EntityId.random(), at(start), null, null, DeviceId("x_0001"), false, emptyList())

    @Test
    fun lateHourFirst() = assertEquals(at("2026-11-24T22:00"), nextReminderAt(running("2026-11-24T18:00"), settings, at("2026-11-24T18:01"), zone))

    @Test
    fun tooLongBeforeLate() = assertEquals(at("2026-11-24T17:00"), nextReminderAt(running("2026-11-24T07:00"), settings, at("2026-11-24T08:00"), zone))

    @Test
    fun afterLateComesTooLong() =
        assertEquals(at("2026-11-25T04:00"), nextReminderAt(running("2026-11-24T18:00"), settings, at("2026-11-24T22:05"), zone))

    @Test
    fun bothPassedGivesNull() = assertNull(nextReminderAt(running("2026-11-24T07:00"), settings, at("2026-11-24T22:30"), zone))

    @Test
    fun nothingRunning() = assertNull(nextReminderAt(null, settings, at("2026-11-24T08:00"), zone))

    @Test
    fun customSettings() = assertEquals(
        at("2026-11-24T20:30"),
        nextReminderAt(running("2026-11-24T15:00"), settings.copy(lateHour = "20:30", maxContinuousMinutes = 720), at("2026-11-24T16:00"), zone),
    )

    @Test
    fun dstDay() = assertEquals(
        Instant.parse("2027-03-28T20:00:00Z"),   // 22:00 CEST
        nextReminderAt(running("2027-03-28T15:00"), settings, at("2027-03-28T16:00"), zone),
    )

    @Test
    fun keyIgnoresTicksButSeesRelevantChanges() {
        val r = running("2026-11-24T18:00")
        val k1 = reminderKey(r, settings, at("2026-11-24T22:01"), zone)
        assertEquals(k1, reminderKey(r, settings, at("2026-11-24T22:02"), zone))   // a minute tick: keep the pending alarm
        kotlin.test.assertNotEquals(k1, reminderKey(null, settings, at("2026-11-24T22:02"), zone))
        kotlin.test.assertNotEquals(k1, reminderKey(r, settings.copy(lateHour = "23:00"), at("2026-11-24T22:02"), zone))
        kotlin.test.assertNotEquals(k1, reminderKey(r, settings, at("2026-11-25T00:01"), zone))
    }

    @Test
    fun dueReminderNotPostedYetIsCaughtUp() {
        val r = running("2026-11-24T18:00")
        val now = at("2026-11-24T22:03")
        val due = listOf(de.daywork.core.command.Reminder.StillWorkingLate)
        val marker = reminderMarker(r, de.daywork.core.command.Reminder.StillWorkingLate, now, zone)
        assertEquals(listOf(de.daywork.core.command.Reminder.StillWorkingLate), remindersToPost(r, due, posted = emptySet(), now, zone))
        assertEquals(emptyList(), remindersToPost(r, due, posted = setOf(marker), now, zone))
        kotlin.test.assertNotEquals(marker, reminderMarker(r, de.daywork.core.command.Reminder.StillWorkingLate, at("2026-11-25T22:03"), zone))
    }
}
