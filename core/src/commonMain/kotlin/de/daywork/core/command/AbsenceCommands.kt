package de.daywork.core.command

import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.AbsenceVoided
import de.daywork.core.event.FullDay
import de.daywork.core.event.Payload
import de.daywork.core.event.Scope
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import kotlinx.datetime.LocalDate

/** Absences (Urlaub, Krank, …): create, edit, void. Validation of dates/times lives in [AbsenceSet]. */
object AbsenceCommands {
    /** Spec 5.2: all kinds credited, except "Kind krank" for a time range. */
    fun defaultCredited(kind: AbsenceKind, scope: Scope): Boolean =
        !(kind == AbsenceKind.CHILD_SICK && scope != FullDay)

    /** New absence if [id] is null, otherwise edits the absence [id]. */
    fun save(
        id: EntityId?,
        kind: AbsenceKind,
        fromDate: LocalDate,
        toDate: LocalDate,
        scope: Scope,
        credited: Boolean,
        note: String,
    ): List<Payload> = listOf(AbsenceSet(id ?: EntityId.random(), kind, fromDate, toDate, scope, credited, note))

    /** @throws IllegalArgumentException for an unknown absence. */
    fun void(p: Projection, id: EntityId): List<Payload> {
        require(p.absences.any { it.id == id }) { "Unknown absence $id" }
        return listOf(AbsenceVoided(id))
    }
}
