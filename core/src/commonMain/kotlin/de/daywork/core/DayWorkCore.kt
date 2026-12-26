package de.daywork.core

import de.daywork.core.command.Reminder
import de.daywork.core.command.ReminderSettings
import de.daywork.core.command.Reminders
import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.projection.Projection
import de.daywork.core.projection.Projector
import de.daywork.core.report.DayReport
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import de.daywork.core.report.PeriodSummary
import de.daywork.core.store.EventStore
import de.daywork.core.store.LoadProblem
import de.daywork.core.sync.SyncProblem
import de.daywork.core.sync.SyncReport
import de.daywork.core.sync.SyncStatus
import de.daywork.core.sync.Syncer
import kotlin.coroutines.cancellation.CancellationException
import kotlin.jvm.Synchronized
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Entry point for sync (Plan 3) and UI (Plan 4): event log + in-memory projection + reports. */
class DayWorkCore(private val store: EventStore, val zone: TimeZone, private val clock: Clock) {
    private var events: List<Event> = emptyList()

    var projection: Projection = Projection.EMPTY
        private set

    /** Lines of the log that could not be read (skipped, still in the files). */
    var loadProblems: List<LoadProblem> = emptyList()
        private set

    init {
        reload()
    }

    /**
     * Appends the payloads as new events (time = now) in one write and updates the projection. If writing fails,
     * nothing is written. [file]: own event file for a large batch.
     */
    @Synchronized
    fun execute(payloads: List<Payload>, file: String? = null) {
        if (payloads.isEmpty()) return
        val now = clock.now()
        events = events + store.appendAll(payloads, now, file)
        projection = Projector.project(events)
    }

    fun today(): DaySummary {
        val now = clock.now()
        return DayReport.day(projection, now.toLocalDateTime(zone).date, zone, now)
    }

    fun period(kind: PeriodKind, anyDate: LocalDate = today().date): PeriodSummary =
        PeriodReport.of(projection, kind, anyDate, zone, clock.now())

    fun reminders(settings: ReminderSettings = ReminderSettings()): List<Reminder> =
        Reminders.check(projection, clock.now(), zone, settings)

    private val syncMutex = Mutex()

    companion object {
        /** Upper bound for the fetch before an action. */
        const val PRE_SYNC_LIMIT_MS = 4_000L
    }
    private var lastReport: SyncReport? = null

    /** The last run finished and left nothing undone. */
    val lastSyncComplete: Boolean get() = lastReport?.let { r -> r.finishedAt != null && r.problems.none { it is SyncProblem.Failed } } ?: false

    /** One sync run; reloads the projection when other devices' events arrived. */
    suspend fun sync(syncer: Syncer): SyncStatus = syncMutex.withLock {
        val report = syncer.sync()
        lastReport = report
        if (report.downloaded > 0 || report.problems.any { it is SyncProblem.OwnFileChangedRemotely }) reload()
        syncStatus(syncer)
    }

    /**
     * Sync on every action: fetch the current state first, build the payloads on the fresh projection
     * (so e.g. a timer started on another device is seen), execute them, then upload. Works offline:
     * the action is executed locally and uploaded by a later sync. Without [syncer] it only executes.
     */
    suspend fun act(syncer: Syncer?, build: (Projection) -> List<Payload>): SyncStatus? {
        val needsUpload = actLocal(syncer, build = build)
        if (syncer == null) return null
        if (needsUpload) upload(syncer)
        return syncStatus(syncer)
    }

    /**
     * First half of [act]: fetch, build on the fresh projection, execute. Returns true if the new events should be
     * uploaded ([upload]); the UI can show the result before that upload finishes.
     */
    suspend fun actLocal(syncer: Syncer?, file: String? = null, build: (Projection) -> List<Payload>): Boolean {
        // Fetch first, but never let a slow share delay or lose the user's action (widget taps have ~9 s).
        if (syncer != null) withTimeoutOrNull(PRE_SYNC_LIMIT_MS) { safeSync(syncer) }
        val payloads = build(projection)
        execute(payloads, file)   // always: the user's action must never depend on the share
        return syncer != null && payloads.isNotEmpty() && lastReport?.offline != true
    }

    /** Uploads this device's changes only (no download); never throws. */
    suspend fun upload(syncer: Syncer): SyncStatus {
        safeSync(syncer, download = false)
        return syncStatus(syncer)
    }

    private suspend fun safeSync(syncer: Syncer, download: Boolean = true) {
        try {
            if (download) sync(syncer)
            else syncMutex.withLock {
                val report = syncer.upload()
                lastReport = report
                if (report.problems.any { it is SyncProblem.OwnFileChangedRemotely }) reload()
            }
        } catch (e: CancellationException) {
            // Our own cancellation propagates; one from the HTTP layer (closed client) is a failed sync.
            currentCoroutineContext().ensureActive()
            lastReport = SyncReport(0, 0, offline = false, listOf(SyncProblem.Failed("", e.message ?: "sync cancelled")), null)
        } catch (e: Exception) {
            lastReport = SyncReport(0, 0, offline = false, listOf(SyncProblem.Failed("", e.message ?: "sync failed")), null)
        }
    }

    fun syncStatus(syncer: Syncer): SyncStatus {
        val r = lastReport
        return SyncStatus(
            lastSuccess = syncer.lastSuccess(),
            offline = r?.offline ?: false,
            problems = r?.problems.orEmpty(),
            conflicts = projection.conflicts.size + projection.correctionConflicts.size,
            loadProblems = loadProblems.size,
        )
    }

    /** Reads the whole log again, e.g. after sync brought events of other devices. */
    @Synchronized
    fun reload() {
        val result = store.load()
        events = result.events
        loadProblems = result.problems
        projection = Projector.project(events)
    }
}
