package de.daywork.app.ui

import de.daywork.core.model.EntityId
import de.daywork.core.projection.Conflict
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/** What the shell shows above the current area. */
sealed interface DialogRequest {
    data object SyncDetails : DialogRequest
    data object Manual : DialogRequest
    data class ExportCsv(val from: LocalDate, val to: LocalDate) : DialogRequest
    data class ExportPdf(val month: LocalDate) : DialogRequest
    data object Settings : DialogRequest
    data class AddWork(val date: LocalDate? = null) : DialogRequest
    data class Absence(val existing: de.daywork.core.projection.Absence? = null, val initialKind: de.daywork.core.model.AbsenceKind? = null) : DialogRequest
    data class Section(val id: EntityId) : DialogRequest
    data class OverlapConflict(val conflict: Conflict) : DialogRequest
    data class CorrectionConflict(val section: EntityId) : DialogRequest
    data class ForgottenStop(val start: Instant) : DialogRequest
    data class Task(val ref: de.daywork.core.recurrence.DayTask) : DialogRequest
    data class Repeat(val ref: de.daywork.core.recurrence.DayTask) : DialogRequest
    data class Quest(val existing: de.daywork.core.projection.Quest?) : DialogRequest
    data object Recurring : DialogRequest
    data object Palette : DialogRequest
    data object Help : DialogRequest
    data object NewTask : DialogRequest
    data class TimeEntry(val timer: EntityId) : DialogRequest
    data class LogTime(val date: LocalDate) : DialogRequest
    data class RepeatRule(val id: EntityId) : DialogRequest
    data class QuestPick(val ref: de.daywork.core.recurrence.DayTask) : DialogRequest
}
