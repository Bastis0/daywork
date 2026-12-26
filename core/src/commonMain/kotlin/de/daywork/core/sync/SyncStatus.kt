package de.daywork.core.sync

import kotlin.time.Instant

/** What the UI shows about sync (spec 9: last synced, offline, conflict). */
data class SyncStatus(
    val lastSuccess: Instant?,
    val offline: Boolean,
    val problems: List<SyncProblem>,
    /** Overlap conflicts + correction conflicts. */
    val conflicts: Int,
    val loadProblems: Int,
)
