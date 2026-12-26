package de.daywork.app.platform

import de.daywork.app.settings.DeviceSettings
import de.daywork.app.ui.dialogs.combine
import de.daywork.core.projection.Section
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * When "Arbeitest du noch?" is due next for the running section: today's late hour or start + maximum duration,
 * whichever comes first after [now]; null when nothing runs or both have passed.
 */
fun nextReminderAt(running: Section?, settings: DeviceSettings, now: Instant, zone: TimeZone): Instant? {
    if (running == null) return null
    val r = settings.reminderSettings()
    val late = combine(now.toLocalDateTime(zone).date, r.lateHour, zone)
    val long = running.start + r.maxContinuousMinutes.minutes
    return listOf(late, long).filter { it > now }.minOrNull()
}

/**
 * Re-plan the alarm only when this changes. A minute tick must not replace an alarm that is due but not fired yet
 * (inexact alarms fire up to 10 min late).
 */
fun reminderKey(running: Section?, settings: DeviceSettings, now: Instant, zone: TimeZone): String =
    listOf(running?.id?.value, running?.start, settings.lateHour, settings.maxContinuousMinutes, now.toLocalDateTime(zone).date)
        .joinToString("|")

/** Identifies one reminder occurrence (section, kind, local day) so it is posted once. */
fun reminderMarker(running: Section, r: de.daywork.core.command.Reminder, now: Instant, zone: TimeZone): String =
    "${running.id.value}|${r::class.simpleName}|${now.toLocalDateTime(zone).date}"

/** Due reminders not posted yet (e.g. the alarm was replaced while the process restarted). */
fun remindersToPost(
    running: Section?, due: List<de.daywork.core.command.Reminder>, posted: Set<String>, now: Instant, zone: TimeZone,
): List<de.daywork.core.command.Reminder> =
    if (running == null) emptyList()
    else due.filter { (it == de.daywork.core.command.Reminder.StillWorkingLate || it == de.daywork.core.command.Reminder.TooLong) &&
        reminderMarker(running, it, now, zone) !in posted }
