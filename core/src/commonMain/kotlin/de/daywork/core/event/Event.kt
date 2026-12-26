package de.daywork.core.event

import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.Pin
import de.daywork.core.model.QuestColor
import de.daywork.core.model.RepeatUnit
import de.daywork.core.model.State
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One immutable fact. Events are the source of truth; everything else is projected from them. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Event(
    val id: EntityId,
    val device: DeviceId,
    /** Running number per device, starting at 1. */
    val seq: Long,
    /** When the event was created (UTC). */
    val at: Instant,
    /** UTC offset of the device's zone at [at], in minutes (Berlin: 60 in winter, 120 in summer). */
    val offsetMinutes: Int,
    val payload: Payload,
    /** Schema version of this line; a newer app may write a higher one. */
    @EncodeDefault val v: Int = schemaOf(payload),
) {
    companion object {
        /** Highest schema this app reads. */
        const val SCHEMA = 3
    }
}

/**
 * Schema version a payload is written with: planned times (plan 9) with 3, quest/task types (plan 5) with 2, work-time types keep 1, so an older
 * app still reads work lines and reports quest lines as "newer app version" instead of misreading them.
 */
fun schemaOf(p: Payload): Int = when (p) {
    is QuestCreated, is QuestChanged, is QuestDeleted, is QuestRestored,
    is TaskCreated, is TaskChanged, is TaskDeleted, is TaskRestored,
    is RecurrenceSet, is RecurrenceDeleted, is TimerCorrected, is TimerVoided, is TimerRestored -> 2
    is TaskScheduled, is RecurrenceScheduled -> 3
    else -> 1
}

/** A line written by a newer app version; reported instead of being misread. */
class UnsupportedSchemaException(val version: Int) :
    IllegalArgumentException("Event from a newer app version (schema $version, supported ${Event.SCHEMA})")

@Serializable
sealed interface Payload

// Work time

@Serializable
@SerialName("work.started")
data class WorkStarted(val section: EntityId, val start: Instant, val place: Place?) : Payload

@Serializable
@SerialName("work.stopped")
data class WorkStopped(val section: EntityId, val end: Instant) : Payload

/** Replaces only the fields that are set. */
@Serializable
@SerialName("work.corrected")
data class WorkCorrected(
    val section: EntityId,
    val start: Instant? = null,
    val end: Instant? = null,
    val place: Place? = null,
    val clearPlace: Boolean = false,
    /** Id of the last event of this section the correcting device knew; detects concurrent corrections. */
    val base: EntityId? = null,
    /** Ids of the other corrections of this section the correcting device knew; resolves correction conflicts. */
    val known: List<EntityId> = emptyList(),
) : Payload

@Serializable
@SerialName("work.voided")
data class WorkVoided(val section: EntityId, val reason: String = "") : Payload

// Absence

@Serializable
sealed interface Scope

@Serializable
@SerialName("day")
data object FullDay : Scope

/** Applies to each day in the absence's date range. */
@Serializable
@SerialName("time")
data class TimeRange(val from: LocalTime, val to: LocalTime) : Scope {
    init {
        require(to > from) { "Time range must end after it starts: $from–$to" }
    }
}

/** Creates an absence or replaces it completely. */
@Serializable
@SerialName("absence.set")
data class AbsenceSet(
    val absence: EntityId,
    val kind: AbsenceKind,
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val scope: Scope,
    val credited: Boolean,
    val note: String = "",
) : Payload {
    init {
        require(fromDate <= toDate) { "Absence must not end before it starts: $fromDate–$toDate" }
    }
}

@Serializable
@SerialName("absence.voided")
data class AbsenceVoided(val absence: EntityId) : Payload

// Target time rule

/** [minutesMonToSun] holds 7 values, Monday first. */
@Serializable
@SerialName("schedule.set")
data class ScheduleSet(val validFrom: LocalDate, val minutesMonToSun: List<Int>, val state: State) : Payload {
    init {
        require(minutesMonToSun.size == 7) { "Schedule needs 7 values, got ${minutesMonToSun.size}" }
        require(minutesMonToSun.all { it in 0..1440 }) { "Schedule minutes must be 0..1440: $minutesMonToSun" }
    }
}

// Quests (only what the work coupling needs)

@Serializable
@SerialName("quest.work")
data class QuestCountsAsWork(val quest: EntityId, val countsAsWork: Boolean) : Payload

@Serializable
@SerialName("timer.started")
data class TaskTimerStarted(val timer: EntityId, val task: EntityId, val quest: EntityId?, val start: Instant) : Payload

@Serializable
@SerialName("timer.stopped")
data class TaskTimerStopped(val timer: EntityId, val end: Instant) : Payload

// Conflicts

@Serializable
@SerialName("conflict.resolved")
data class ConflictResolved(val sections: List<EntityId>, val resolution: Resolution) : Payload

@Serializable
enum class Resolution { MERGE, KEEP_FIRST, KEEP_AS_IS }

// Quests and tasks (plan 5). Changes set only the fields that are not null; [base] is the id of the last event of
// the entity the changing device knew (detects concurrent changes for the subtle hint, spec 6.2).

@Serializable
@SerialName("quest.created")
data class QuestCreated(
    val quest: EntityId,
    val name: String,
    val icon: String,
    val color: QuestColor,
    val order: Double,
    val description: String = "",
) : Payload

@Serializable
@SerialName("quest.changed")
data class QuestChanged(
    val quest: EntityId,
    val name: String? = null,
    val icon: String? = null,
    val color: QuestColor? = null,
    val description: String? = null,
    val done: Boolean? = null,
    val order: Double? = null,
    val base: EntityId? = null,
) : Payload

@Serializable
@SerialName("quest.deleted")
data class QuestDeleted(val quest: EntityId) : Payload

@Serializable
@SerialName("quest.restored")
data class QuestRestored(val quest: EntityId) : Payload

@Serializable
@SerialName("task.created")
data class TaskCreated(
    val task: EntityId,
    val title: String,
    val date: LocalDate,
    val quest: EntityId?,
    val order: Double,
    val description: String = "",
    /** Set when the task is a materialized occurrence of a recurring task. */
    val recurrence: EntityId? = null,
    val occurrence: LocalDate? = null,
) : Payload

@Serializable
@SerialName("task.changed")
data class TaskChanged(
    val task: EntityId,
    val title: String? = null,
    val date: LocalDate? = null,
    val quest: EntityId? = null,
    val clearQuest: Boolean = false,
    val done: Boolean? = null,
    val description: String? = null,
    val order: Double? = null,
    val base: EntityId? = null,
    /** Turns a task into the first occurrence of a new recurring rule ("Wiederholen…" on a normal task). */
    val recurrence: EntityId? = null,
    val occurrence: LocalDate? = null,
) : Payload

@Serializable
@SerialName("task.deleted")
data class TaskDeleted(val task: EntityId) : Payload

@Serializable
@SerialName("task.restored")
data class TaskRestored(val task: EntityId) : Payload

/** Creates a recurring task rule or replaces it completely; affects only occurrences not materialized yet. */
@Serializable
@SerialName("recurrence.set")
data class RecurrenceSet(
    val recurrence: EntityId,
    val title: String,
    val quest: EntityId?,
    val every: Int,
    val unit: RepeatUnit,
    val start: LocalDate,
    /** Last possible date (inclusive); null = never ends. */
    val end: LocalDate?,
    val pin: Pin,
    val zone: String,
    val description: String = "",
    /** Last event of this rule the changing device knew (null for a new rule); detects concurrent edits. */
    val base: EntityId? = null,
) : Payload {
    init {
        require(every >= 1) { "Interval must be at least 1: $every" }
        require(end == null || end >= start) { "Recurrence must not end before it starts: $start–$end" }
    }
}

// Planned times (plan 9.7): a plan only, never counted as work or focus time. Both times null = none.

/** Time of day a task is planned for; local time, so moving the task to another day keeps it. */
@Serializable
@SerialName("task.scheduled")
data class TaskScheduled(
    val task: EntityId, val start: LocalTime?, val end: LocalTime?,
    /** Minutes before [start]; null = no reminder. */
    val reminderMinutes: Int? = null,
    val base: EntityId? = null,
) : Payload {
    init { requirePlannedTime(start, end, reminderMinutes) }
}

/** The same for a rule; occurrences that are tasks of their own already keep their time. */
@Serializable
@SerialName("recurrence.scheduled")
data class RecurrenceScheduled(
    val recurrence: EntityId, val start: LocalTime?, val end: LocalTime?, val reminderMinutes: Int? = null, val base: EntityId? = null,
) : Payload {
    init { requirePlannedTime(start, end, reminderMinutes) }
}

private fun requirePlannedTime(start: LocalTime?, end: LocalTime?, reminder: Int?) {
    require((start == null) == (end == null)) { "Start and end belong together: $start–$end" }
    require(start == null || start < end!!) { "Planned time must end after it starts: $start–$end" }
    require(reminder == null || (start != null && reminder in 1..1440)) { "Reminder $reminder without or too long before a time" }
}

@Serializable
@SerialName("recurrence.deleted")
data class RecurrenceDeleted(val recurrence: EntityId) : Payload

// Time entries (timer sessions) can be corrected, deleted and restored; they are never removed from the log.

@Serializable
@SerialName("timer.corrected")
data class TimerCorrected(
    val timer: EntityId,
    val task: EntityId? = null,
    val quest: EntityId? = null,
    val clearQuest: Boolean = false,
    val start: Instant? = null,
    val end: Instant? = null,
) : Payload

@Serializable
@SerialName("timer.voided")
data class TimerVoided(val timer: EntityId) : Payload

@Serializable
@SerialName("timer.restored")
data class TimerRestored(val timer: EntityId) : Payload
