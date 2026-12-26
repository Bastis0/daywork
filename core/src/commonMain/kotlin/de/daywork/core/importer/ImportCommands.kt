package de.daywork.core.importer

import de.daywork.core.command.AbsenceCommands
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.Payload
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped

object ImportCommands {
    /**
     * Payloads for all items with [Outcome.IMPORT]. Their ids come from the rows, so importing the same file on two
     * devices before they synced yields one entry each. Work has no place; absences are credited as in the file (DayWork's own
     * export), else by the app's default.
     * @throws IllegalArgumentException while rows still wait for a decision.
     */
    fun payloads(plan: ImportPlan): List<Payload> {
        require(plan.open == 0) { "${plan.open} rows need a decision" }
        return plan.items.filter { it.outcome == Outcome.IMPORT }.flatMap { i ->
            when (val t = i.target) {
                Target.Work -> listOf(WorkStarted(i.key, i.start!!, place = null), WorkStopped(i.key, i.end!!))
                is Target.Absence -> listOf(AbsenceSet(i.key, t.kind, i.date!!, i.date, i.scope!!, i.credited ?: AbsenceCommands.defaultCredited(t.kind, i.scope)))
                Target.Holiday, Target.Skip -> error("not importable: $t")
            }
        }
    }
}
