package de.daywork.core.projection

import de.daywork.core.event.Event
import de.daywork.core.event.Scope
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.State
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/** A work section. [end] is null while it runs. [history] holds every event about it, oldest first. */
data class Section(
    val id: EntityId,
    val start: Instant,
    val end: Instant?,
    val place: Place?,
    val device: DeviceId,
    val edited: Boolean,
    val history: List<Event>,
)

data class Absence(
    val id: EntityId,
    val kind: AbsenceKind,
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val scope: Scope,
    val credited: Boolean,
    val note: String,
)

data class ScheduleRule(val validFrom: LocalDate, val minutesMonToSun: List<Int>, val state: State)

data class Timer(
    val id: EntityId,
    val task: EntityId,
    val quest: EntityId?,
    val start: Instant,
    val end: Instant?,
    val edited: Boolean = false,
    val voided: Boolean = false,
)

/** Overlapping sections that the user has not resolved yet. */
data class Conflict(val sections: Set<EntityId>)

/**
 * Corrections of the same section from different devices that built on the same state and set the
 * same field differently. The latest one applies for now; a newer correction resolves the conflict.
 */
data class CorrectionConflict(val section: EntityId, val events: List<EntityId>)

data class Projection(
    /** Without voided sections, sorted by start. */
    val sections: List<Section>,
    val voided: List<Section>,
    /** Without voided absences. */
    val absences: List<Absence>,
    /** Sorted by validFrom; empty means the default rule applies. */
    val schedule: List<ScheduleRule>,
    /** Quests whose time counts as work. */
    val workQuests: Set<EntityId>,
    val timers: List<Timer>,
    val conflicts: List<Conflict>,
    val correctionConflicts: List<CorrectionConflict> = emptyList(),
    /** Sections whose end is not after their start (skewed clocks, wrong correction); they count 0 min. */
    val invalidSections: Set<EntityId> = emptySet(),
    /** Quests and tasks (plan 5). */
    val quests: QuestState = QuestState.EMPTY,
    /** Deleted time entries (kept for "Rückgängig" and history). */
    val voidedTimers: List<Timer> = emptyList(),
    /** Cancelled absences (a repeated import must not bring them back). */
    val voidedAbsences: List<Absence> = emptyList(),
) {
    val runningSection: Section? get() = sections.filter { it.end == null }.maxByOrNull { it.start }
    val runningTimer: Timer? get() = timers.filter { it.end == null }.maxByOrNull { it.start }

    companion object {
        val EMPTY = Projection(emptyList(), emptyList(), emptyList(), emptyList(), emptySet(), emptyList(), emptyList())
    }
}
