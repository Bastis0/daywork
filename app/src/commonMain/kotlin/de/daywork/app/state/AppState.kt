package de.daywork.app.state

import de.daywork.app.platform.deviceLanguageTag
import de.daywork.app.format.Format
import de.daywork.app.format.Texts
import de.daywork.app.format.resolveLanguage
import de.daywork.app.settings.DeviceSettings
import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreException
import de.daywork.app.settings.SettingsStore
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.DayWorkCore
import de.daywork.core.command.AbsenceCommands
import de.daywork.core.importer.CsvTable
import de.daywork.core.importer.Decision
import de.daywork.core.importer.ImportCommands
import de.daywork.core.importer.ImportMapping
import de.daywork.core.importer.ImportPlan
import de.daywork.core.importer.ImportPlanner
import de.daywork.core.importer.Outcome
import de.daywork.core.command.QuestCommands
import de.daywork.core.command.TaskCommands
import de.daywork.core.command.TaskReminders
import de.daywork.core.command.TimeEntryCommands
import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.QuestCreated
import de.daywork.core.event.QuestRestored
import de.daywork.core.event.TaskChanged
import de.daywork.core.event.TaskCreated
import de.daywork.core.event.TaskDeleted
import de.daywork.core.event.TaskRestored
import de.daywork.core.event.RecurrenceScheduled
import de.daywork.core.event.RecurrenceSet
import de.daywork.core.event.TaskScheduled
import de.daywork.core.event.TimerRestored
import de.daywork.core.event.TimerVoided
import de.daywork.core.model.Pin
import de.daywork.core.model.QuestColor
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.QuestState
import de.daywork.core.recurrence.DayTask
import de.daywork.core.report.QuestReport
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import de.daywork.core.command.Reminder
import de.daywork.core.command.WorkCommands
import de.daywork.core.event.Payload
import de.daywork.core.event.Resolution
import de.daywork.core.event.ScheduleSet
import de.daywork.core.event.Scope
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.State
import de.daywork.core.projection.Conflict
import de.daywork.core.projection.Projection
import de.daywork.core.projection.PlannedTime
import de.daywork.core.report.DayReport
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import de.daywork.core.report.PeriodSummary
import de.daywork.core.store.AtomicFile
import de.daywork.core.store.DeviceInfo
import de.daywork.core.store.FileEventStore
import de.daywork.core.sync.ConnectionCheck
import de.daywork.core.sync.ConnectionResult
import de.daywork.core.sync.Guarded
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.StopReason
import de.daywork.core.sync.SyncGuard
import de.daywork.core.sync.SyncProblem
import de.daywork.core.sync.crypto.KdfParams
import de.daywork.core.sync.crypto.ProtectionResult
import de.daywork.core.sync.crypto.ProtectionState
import de.daywork.core.sync.crypto.SyncProtection
import de.daywork.core.sync.SyncStatus
import de.daywork.core.sync.SyncState
import de.daywork.core.sync.SyncStateStore
import de.daywork.core.sync.Syncer
import de.daywork.core.sync.WebDavRemoteFs
import de.daywork.core.sync.smbRemoteFs
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import de.daywork.app.platform.FilePort
import de.daywork.app.platform.SaveResult
import de.daywork.app.platform.StatusSnapshot
import de.daywork.app.platform.statusSnapshot
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.files.Path
import kotlinx.serialization.json.Json
import de.daywork.app.platform.GoogleSignIn
import de.daywork.core.sync.google.DriveRemoteFs

private fun defaultRemote(c: SyncCredentials, folder: String, google: GoogleSignIn?): RemoteFs? = when (c) {
    is SyncCredentials.WebDav -> WebDavRemoteFs(c.toConfig(folder))
    is SyncCredentials.Smb -> smbRemoteFs(c.toTarget(folder))
    is SyncCredentials.GoogleDrive -> google?.takeIf { it.unavailable == null }?.let { g -> DriveRemoteFs({ force -> g.accessToken(c, force) }, folder) }
}

/** A time the user changed in a dialog; [base]: what it replaced when the dialog was opened (others' later changes give a hint). */
data class TimeEdit(val time: PlannedTime?, val base: EntityId? = null)

/**
 * The app's model over [DayWorkCore]: actions, settings, credentials, sync. All state lives on one serial
 * dispatcher; public functions only capture the time and launch. Composables render [ui].
 */
class AppState(
    private val root: Path,
    private val device: DeviceInfo,
    private val settingsStore: SettingsStore,
    private val secrets: SecretStore,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** null: this build does not support the target; default: the real targets (Google Drive via [googleSignIn]). */
    remoteFactory: ((SyncCredentials, folder: String) -> RemoteFs?)? = null,
    /** "Mit Google anmelden" of this platform; null: Google Drive is not offered. */
    val googleSignIn: GoogleSignIn? = null,
    /** Update support of this platform; null: no update checks (tests, previews). */
    updatePlatform: de.daywork.app.update.UpdateInstaller? = null,
    /** false: the caller starts [updates] itself (Android: only when the app is opened, not from widgets or workers). */
    startUpdates: Boolean = true,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** For new passwords; tests use cheap ones. */
    private val protectionKdf: KdfParams = KdfParams(),
) {
    private val remoteFactory: (SyncCredentials, String) -> RemoteFs? = remoteFactory ?: { c, folder -> defaultRemote(c, folder, googleSignIn) }
    private val serial = dispatcher.limitedParallelism(1)
    private val actionMutex = Mutex()
    private val syncLock = Mutex()
    private val syncStates = SyncStateStore(root)

    private var settings: DeviceSettings = settingsStore.load().also { applyLanguage(it) }
    private var store = FileEventStore(root, device.id, settings.zone())
    private var core = DayWorkCore(store, settings.zone(), clock)
    private var credentials: SyncCredentials? = null
    private var secretProblem: String? = null
    private var remote: RemoteFs? = null
    private var syncer: Syncer? = null
    private var lastSyncStatus: SyncStatus? = null
        set(value) {
            field = value
            value?.let(::followPlainDevices)
        }
    private val protectionSlot = ProtectionSlot(secrets, root)
    /** Kept across target, folder and zone changes: it holds the old keys until the rewrite is finished. */
    private var protection = SyncProtection(protectionSlot, protectionKdf)
    private var protectionUi = ProtectionUi(ProtectionState.OFF, emptyList(), null, busy = false)
    /** The [secretProblem] that came from the password slot: a later successful protection action clears it. */
    private var protectionSecretProblem: String? = null
    private var pending = false
    private var dataFallback = false
    private var syncRunning = false
    private var message: UserMessage? = null
    private var forgottenStop: Instant? = null
    private var bannerDismissedFor: EntityId? = null
    private var undo: UndoAction? = null
    /** Set by a build function during an action; becomes [undo] when the action succeeded. */
    private var nextUndo: UndoAction? = null

    private val scheduler = SyncScheduler(scope, { withContext(serial) { runSync(); publish() } })

    init {
        when (val r = secrets.load()) {
            is SecretResult.Found -> credentials = r.credentials
            is SecretResult.Unavailable -> secretProblem = r.reason
            SecretResult.Empty -> Unit
        }
        rebuildSyncer(configure = false)
        checkForgotten()
    }

    private val _ui = MutableStateFlow(compute())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        // Only now: the scheduler may run a first sync right away, which publishes to [_ui].
        scheduler.configure(settings.syncInterval, syncer != null)
    }

    /** New versions from www.mertinkat.de; null without [updatePlatform]. */
    val updates: de.daywork.app.update.UpdateController? = updatePlatform?.let { installer ->
        de.daywork.app.update.UpdateController(
            de.daywork.core.update.UpdateClient(de.daywork.core.AppInfo.version), installer, { settings }, { t -> updateSettings(t) }, scope,
        ).also { if (startUpdates) it.start() }
    }

    /** State of the import dialog; survives activity recreation. */
    val importer = ImportController(this, scope)

    // ---- work time ----

    fun start(place: Place?) = action(startStop = true, build = { p, at -> WorkCommands.start(p, at, place) }) {
        if (settings.lastPlace != place) saveSettings(settings.copy(lastPlace = place))
    }

    fun stop() = action(startStop = true, build = { p, at -> WorkCommands.stop(p, at) })

    fun finishForgotten(end: Instant) = action(
        validate = { p, at ->
            when {
                end > at -> UserMessage.END_IN_FUTURE
                p.sections.any { it.end == null && it.start >= end } -> UserMessage.END_BEFORE_START
                else -> null
            }
        },
        build = { p, at -> WorkCommands.finishForgotten(p, end, at) },
    ) { forgottenStop = null }

    fun addPast(start: Instant, end: Instant, place: Place?) = action(
        validate = { _, at -> rangeProblem(start, end, at) },
        build = { p, at -> WorkCommands.addPast(p, start, end, place, at) },
    )

    fun correct(section: EntityId, start: Instant?, end: Instant?, place: Place?, clearPlace: Boolean) = action(
        validate = { p, at ->
            val s = p.sections.firstOrNull { it.id == section }
            if (s == null) UserMessage.INVALID_INPUT
            else {
                val newStart = start ?: s.start
                val newEnd = end ?: s.end
                if (newEnd == null) (if (newStart > at) UserMessage.END_IN_FUTURE else null) else rangeProblem(newStart, newEnd, at)
            }
        },
        build = { p, _ -> WorkCommands.correct(p, section, start, end, place, clearPlace) },
    )

    fun void(section: EntityId, reason: String) = action(build = { p, _ -> WorkCommands.void(p, section, reason) })

    fun resolve(conflict: Conflict, resolution: Resolution, keep: EntityId? = null) =
        action(build = { p, _ -> WorkCommands.resolve(p, conflict, resolution, keep) })

    fun saveAbsence(id: EntityId?, kind: AbsenceKind, from: LocalDate, to: LocalDate, scope: Scope, credited: Boolean, note: String) =
        action(
            validate = { _, _ -> if (to < from) UserMessage.END_BEFORE_START else null },
            build = { _, _ -> AbsenceCommands.save(id, kind, from, to, scope, credited, note) },
        )

    fun voidAbsence(id: EntityId) = action(build = { p, _ -> AbsenceCommands.void(p, id) })

    /** Preview of an import on the current data. */
    suspend fun planImport(tables: List<CsvTable>, m: ImportMapping, decisions: Map<EntityId, Decision>): ImportPlan {
        val p = ui.value.projection
        return withContext(Dispatchers.Default) { ImportPlanner.plan(tables, m, decisions, p, clock.now()) }
    }

    /**
     * Writes the import in one go (own event file). The plan is made again on the fresh data after the fetch; if rows
     * need a decision now, nothing is written.
     */
    suspend fun importCsv(tables: List<CsvTable>, m: ImportMapping, decisions: Map<EntityId, Decision>): ImportResult {
        val t = clock.now().toLocalDateTime(settings.zone())
        fun two(n: Int) = n.toString().padStart(2, '0')
        var planned: ImportResult = ImportResult.Failed
        var result: ImportResult = ImportResult.Failed
        action(
            file = "import-${t.date}-${two(t.hour)}${two(t.minute)}${two(t.second)}.jsonl",
            build = { p, at ->
                val plan = ImportPlanner.plan(tables, m, decisions, p, at)
                if (plan.open > 0) {
                    planned = ImportResult.Changed(plan.open)
                    emptyList()
                } else {
                    planned = ImportResult.Done(plan.count(Outcome.IMPORT))
                    ImportCommands.payloads(plan)
                }
            },
        ) { result = planned }.await()
        return result
    }

    /** Builds the file off the UI thread and lets the user choose where to save it. */
    fun export(files: FilePort, name: String, mime: String, build: suspend () -> ByteArray) = launch {
        val result = try {
            val bytes = withContext(Dispatchers.Default) { build() }
            files.save(name, mime, bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveResult.FAILED
        }
        when (result) {
            SaveResult.SAVED -> message = UserMessage.EXPORT_SAVED
            SaveResult.FAILED -> message = UserMessage.EXPORT_FAILED
            SaveResult.CANCELLED -> Unit
        }
    }

    fun setSchedule(validFrom: LocalDate, minutesMonToSun: List<Int>, state: State) =
        action(build = { _, _ -> listOf(ScheduleSet(validFrom, minutesMonToSun, state)) })

    fun period(kind: PeriodKind, anyDate: LocalDate): PeriodSummary =
        PeriodReport.of(core.projection, kind, anyDate, core.zone, clock.now())

    fun day(date: LocalDate): DaySummary = DayReport.day(core.projection, date, core.zone, clock.now())

    // ---- quests ----

    fun createQuest(name: String, icon: String, color: QuestColor?, description: String, countsAsWork: Boolean) =
        action(build = { p, _ ->
            val created = QuestCommands.create(p.quests, name, icon, color, description)
            val id = (created.single() as QuestCreated).quest
            if (countsAsWork) created + QuestCountsAsWork(id, true) else created
        })

    fun changeQuest(id: EntityId, name: String? = null, icon: String? = null, color: QuestColor? = null, description: String? = null) =
        action(build = { p, _ -> QuestCommands.change(p.quests, id, name, icon, color, description) })

    fun setCountsAsWork(id: EntityId, countsAsWork: Boolean) =
        action(build = { p, _ -> if ((id in p.workQuests) == countsAsWork) emptyList() else listOf(QuestCountsAsWork(id, countsAsWork)) })

    fun completeQuest(id: EntityId) = action(build = { p, _ -> QuestCommands.complete(p.quests, id) })

    fun reopenQuest(id: EntityId) = action(build = { p, _ -> QuestCommands.reopen(p.quests, id) })

    fun deleteQuest(id: EntityId) = action(build = { p, at ->
        val name = p.quests.quests[id]?.name.orEmpty()
        QuestCommands.delete(p.quests, id).also { offerUndo(UndoKind.QUEST_DELETED, name, at) { listOf(QuestRestored(id)) } }
    })

    fun moveQuest(id: EntityId, index: Int) = action(build = { p, _ -> QuestCommands.moveTo(p.quests, id, index) })

    // ---- tasks ----

    fun createTask(title: String, date: LocalDate, quest: EntityId?, top: Boolean, description: String = "") =
        action(build = { p, _ -> TaskCommands.create(p.quests, title, date, quest, top, description) })

    fun changeTask(t: DayTask, title: String? = null, date: LocalDate? = null, quest: EntityId? = null, clearQuest: Boolean = false, description: String? = null) =
        action(build = { p, _ ->
            onTask(p.quests, t) { id, base ->
                listOf(TaskChanged(id, title?.let { QuestCommands.cleanName(it) }, date, quest, clearQuest, description = description, base = base))
            }
        })

    private val _taskRequest = MutableStateFlow<DayTask?>(null)

    /** A task to open in the main window (from a reminder); the shell takes it with [taskRequestDone]. */
    val taskRequest: StateFlow<DayTask?> = _taskRequest.asStateFlow()
    fun requestTask(t: DayTask) { _taskRequest.value = t }
    fun requestTask(id: EntityId, date: LocalDate) { TaskReminders.find(ui.value.projection, id, date)?.let { requestTask(it) } }
    fun taskRequestDone() { _taskRequest.value = null }

    private val _focusRequest = MutableStateFlow<DayTask?>(null)

    /** A task to show in the focus view (from a reminder or the widget); the shell takes it with [focusRequestDone]. */
    val focusRequest: StateFlow<DayTask?> = _focusRequest.asStateFlow()
    fun requestFocus(t: DayTask) { _focusRequest.value = t }
    fun requestFocus(id: EntityId, date: LocalDate) { TaskReminders.find(ui.value.projection, id, date)?.let { requestFocus(it) } }
    fun focusRequestDone() { _focusRequest.value = null }

    /** Plans [t] for a time of its day; null clears it. */
    fun scheduleTask(t: DayTask, time: PlannedTime?) = action(build = { p, _ ->
        onTask(p.quests, t) { id, base ->
            val old = p.quests.task(id)?.time ?: t.task.time.takeIf { t.virtual }
            if (time == old) emptyList() else listOf(TaskScheduled(id, time?.start, time?.end, time?.reminderMinutes, base))
        }
    })

    fun setDone(t: DayTask, done: Boolean) = action(build = { p, at ->
        onTask(p.quests, t) { id, base ->
            if (done) offerUndo(UndoKind.DONE, t.task.title, at) { listOf(TaskChanged(id, done = false)) }
            // A finished task's timer stops with it (Quest: "Abschließen").
            val stop = if (done && !t.virtual && p.runningTimer?.task == id) WorkCommands.stopTimer(p, at) else emptyList()
            stop + TaskChanged(id, done = done, base = base)
        }
    })

    /** To another day, at the end of its list ("Heute", "Morgen", "Nächste Woche", drag & drop). */
    fun moveTask(t: DayTask, date: LocalDate) = action(build = { p, at ->
        if (date == t.task.date && !t.virtual) return@action emptyList()
        val from = t.task.date
        val today = today(at)
        val kind = when (date) {
            today -> UndoKind.MOVED_TODAY
            today.plus(1, DateTimeUnit.DAY) -> UndoKind.MOVED_TOMORROW
            from.plus(7, DateTimeUnit.DAY) -> UndoKind.MOVED_NEXT_WEEK
            else -> UndoKind.MOVED
        }
        onTask(p.quests, t) { id, base ->
            offerUndo(kind, t.task.title, at) { listOf(TaskChanged(id, date = from)) }
            listOf(TaskChanged(id, date = date, order = TaskCommands.orderAt(p.quests, date, top = false, except = id), base = base))
        }
    })

    /** Within its day: before [before] (null = at the end). */
    fun reorderTask(t: DayTask, before: EntityId?) = action(build = { p, _ ->
        fun timed(id: EntityId) = p.quests.task(id)?.let { it.time != null && !it.done } ?: false
        // Open tasks with a time stand in order of time: they are not moved, and nothing is placed between them.
        if (t.task.time != null && !t.task.done) return@action emptyList()
        val before = if (before != null && timed(before)) {
            p.quests.tasksOn(t.task.date).firstOrNull { it.id != t.task.id && !timed(it.id) }?.id
        } else before
        if (!t.virtual) TaskCommands.reorder(p.quests, t.task.id, before)
        else {
            val (id, created) = TaskCommands.materialize(p.quests, t.task.recurrence!!, t.task.occurrence!!)
            val list = p.quests.tasksOn(t.task.date)
            val i = if (before == null) list.size else list.indexOfFirst { it.id == before }.coerceAtLeast(0)
            val prev = list.getOrNull(i - 1)?.order
            val next = list.getOrNull(i)?.order
            val order = when {
                prev == null && next == null -> 1.0
                prev == null -> next!! - 1
                next == null -> prev + 1
                else -> (prev + next) / 2
            }
            created + TaskChanged(id, order = order)
        }
    })

    fun deleteTask(t: DayTask) = action(build = { p, at ->
        onTask(p.quests, t) { id, _ ->
            offerUndo(UndoKind.TASK_DELETED, t.task.title, at) { listOf(TaskRestored(id)) }
            listOf(TaskDeleted(id))
        }
    })

    fun saveRecurrence(
        id: EntityId?, title: String, quest: EntityId?, every: Int, unit: RepeatUnit, start: LocalDate, end: LocalDate?,
        pin: Pin, description: String, time: TimeEdit? = null,
    ) = action(
        validate = { _, _ -> if (every < 1 || (end != null && end < start)) UserMessage.INVALID_INPUT else null },
        build = { p, _ ->
            val set = TaskCommands.setRecurrence(id, title, quest, every, unit, start, end, pin, settings.zone().id, description, p.quests)
            val rule = (set.single() as RecurrenceSet).recurrence
            if (time == null || time.time == p.quests.recurrences[rule]?.time) set
            else set + RecurrenceScheduled(rule, time.time?.start, time.time?.end, time.time?.reminderMinutes, time.base)
        },
    )

    /**
     * "Wiederholen…" on a normal task: it becomes the first occurrence of a new rule. [time] null: it keeps the time it
     * has when this is carried out.
     */
    fun makeRecurring(t: DayTask, every: Int, unit: RepeatUnit, end: LocalDate?, pin: Pin, time: TimeEdit? = null) = action(
        validate = { _, _ -> if (every < 1 || (end != null && end < t.task.date)) UserMessage.INVALID_INPUT else null },
        build = { p, _ ->
            val made = TaskCommands.makeRecurring(p.quests, t.task.id, every, unit, end, pin, settings.zone().id)
            if (time == null || time.time == p.quests.task(t.task.id)?.time) made
            else {
                // The time was changed in the same dialog: task and rule get it.
                val rule = made.filterIsInstance<RecurrenceSet>().single().recurrence
                made.filter { it !is RecurrenceScheduled } + TaskCommands.schedule(p.quests, t.task.id, time.time) +
                    RecurrenceScheduled(rule, time.time?.start, time.time?.end, time.time?.reminderMinutes)
            }
        },
    )

    /** Removes a rule; "Rückgängig" sets it again with its last values, building on the delete (no conflict hint). */
    fun deleteRecurrence(id: EntityId) = action(build = { p, at ->
        val title = p.quests.recurrences[id]?.title.orEmpty()
        TaskCommands.deleteRecurrence(p.quests, id).also {
            offerUndo(UndoKind.RULE_DELETED, title, at) { q ->
                val r = q.quests.recurrences[id] ?: return@offerUndo emptyList()
                TaskCommands.setRecurrence(r.id, r.title, r.quest, r.every, r.unit, r.start, r.end, r.pin, r.zone, r.description, q.quests)
            }
        }
    })

    // ---- timers and time entries ----

    /** Starts the timer of [t] (stops another one; starts work for a work quest, spec 5.3). */
    fun startTimer(t: DayTask) = action(startStop = true, build = { p, at ->
        onTask(p.quests, t) { id, _ -> WorkCommands.startTimer(p, id, t.task.quest, at, settings.lastPlace) }
    })

    fun stopTimer() = action(startStop = true, build = { p, at -> WorkCommands.stopTimer(p, at) })

    /**
     * „Fokus starten“ (reminder, widget): times [t] unless its timer already runs; a virtual occurrence is created once
     * (also when it was created meanwhile). Nothing for a task done or deleted meanwhile (stale reminder or widget row).
     * Result: the task whose timer runs afterwards, null if none. No start/stop guard: [build] is idempotent and the
     * actions run one after the other, so a second tap is never dropped silently.
     */
    fun startFocus(t: DayTask): Deferred<EntityId?> {
        val saved = action(build = { p, at ->
            val s = p.quests
            val real = if (!t.virtual) s.task(t.task.id)?.let { DayTask(it, false) }
            else s.tasks.values.firstOrNull { it.recurrence == t.task.recurrence && it.occurrence == t.task.occurrence }?.let { DayTask(it, false) } ?: t
            when {
                real == null || real.task.done || real.task.deleted -> emptyList()
                !real.virtual && p.runningTimer?.task == real.task.id -> emptyList()
                else -> onTask(s, real) { id, _ -> WorkCommands.startTimer(p, id, real.task.quest, at, settings.lastPlace) }
            }
        })
        return scope.async { saved.await(); ui.value.runningTimer?.task }
    }

    /**
     * "Zeit erfassen": an entry for [task] or a new done task [newTaskTitle] on the start's date. [alsoWork] adds the
     * same range as work time, only if it overlaps no work section.
     */
    /** [occurrence] (a task of the day, maybe a virtual recurring one) wins over [task]; a virtual one is created first. */
    fun addTimeEntry(task: EntityId?, newTaskTitle: String?, quest: EntityId?, start: Instant, end: Instant, alsoWork: Boolean, occurrence: DayTask? = null) = action(
        validate = { p, at ->
            rangeProblem(start, end, at) ?: when {
                occurrence == null && task == null && newTaskTitle.isNullOrBlank() -> UserMessage.INVALID_INPUT
                alsoWork && p.sections.any { start < (it.end ?: at) && end > it.start } -> UserMessage.OVERLAPS_WORK
                else -> null
            }
        },
        build = { p, at ->
            val result = mutableListOf<de.daywork.core.event.Payload>()
            if (occurrence != null) {
                result += onTask(p.quests, occurrence) { id, _ -> TimeEntryCommands.add(p, id, quest, start, end, at) }
                if (alsoWork) result += WorkCommands.addPast(p, start, end, settings.lastPlace, at)
                return@action result
            }
            val taskId = task ?: run {
                val date = start.toLocalDateTime(core.zone).date
                val created = TaskCommands.create(p.quests, newTaskTitle!!, date, quest, top = false).single() as TaskCreated
                result += created
                result += TaskChanged(created.task, done = true)
                created.task
            }
            result += TimeEntryCommands.add(p, taskId, quest, start, end, at)
            if (alsoWork) result += WorkCommands.addPast(p, start, end, settings.lastPlace, at)
            result
        },
    )

    fun correctTimeEntry(timer: EntityId, task: EntityId? = null, quest: EntityId? = null, clearQuest: Boolean = false, start: Instant? = null, end: Instant? = null) =
        action(
            validate = { p, at ->
                val t = p.timers.firstOrNull { it.id == timer }
                when {
                    t == null -> UserMessage.INVALID_INPUT
                    (end ?: t.end)?.let { it <= (start ?: t.start) } == true -> UserMessage.END_BEFORE_START
                    (end ?: t.end)?.let { it > at } == true -> UserMessage.END_IN_FUTURE
                    else -> null
                }
            },
            build = { p, _ -> TimeEntryCommands.correct(p, timer, task, quest, clearQuest, start, end) },
        )

    fun deleteTimeEntry(timer: EntityId) = action(build = { p, at ->
        val title = p.timers.firstOrNull { it.id == timer }?.let { p.quests.task(it.task)?.title }.orEmpty()
        TimeEntryCommands.void(p, timer).also { offerUndo(UndoKind.ENTRY_DELETED, title, at) { listOf(TimerRestored(timer)) } }
    })

    // ---- undo, hints ----

    /** Reverts the last delete/move/done while it is offered. */
    fun undo() {
        val u = undo
        if (u == null || clock.now() > u.until) return
        action(build = { p, _ -> u.inverse(p) })
    }

    fun dismissHint(event: EntityId) = launch { saveSettings(settings.copy(seenHints = settings.seenHints + event.value)) }

    private fun offerUndo(kind: UndoKind, title: String, at: Instant, inverse: (Projection) -> List<de.daywork.core.event.Payload>) {
        nextUndo = UndoAction(kind, title, at + UNDO_SECONDS.seconds, inverse)
    }

    /** Runs [build] on a real task: a virtual occurrence is materialized first (its change then has no base). */
    private fun onTask(s: QuestState, t: DayTask, build: (EntityId, EntityId?) -> List<de.daywork.core.event.Payload>): List<de.daywork.core.event.Payload> {
        if (!t.virtual) {
            val real = requireNotNull(s.task(t.task.id)?.takeIf { !it.deleted }) { "Unknown task ${t.task.id}" }
            return build(real.id, real.history.last().id)
        }
        val (id, created) = TaskCommands.materialize(s, t.task.recurrence!!, t.task.occurrence!!)
        return created + build(id, null)
    }

    private fun today(at: Instant) = at.toLocalDateTime(core.zone).date

    // ---- dialogs, banner, messages ----

    /** "Läuft noch": keep the section running, ask again on the next open/resume. */
    fun keepRunning() = launch { forgottenStop = null }

    fun dismissBanner() = launch { bannerDismissedFor = core.projection.runningSection?.id }

    /** Portable app in a folder where nothing can be written: tell it now and keep it visible in the settings. */
    fun notifyDataFallback() = launch {
        dataFallback = true
        message = UserMessage.DATA_FALLBACK
    }

    /** A message from a platform part. */
    fun notify(m: UserMessage) { launch { message = m } }

    fun dismissMessage() = launch { message = null }

    /** App came to the foreground: ask about a forgotten stop. */
    fun onResume() {
        launch {
            applyLanguage(settings)   // the device language may have changed
            checkForgotten()
        }
        scheduler.onResume()
    }

    /** Refresh "now" and the sums; [startTicker] calls it every 30 s. */
    fun tick() = launch { }

    fun startTicker() {
        scope.launch(serial) {
            while (true) {
                delay(30.seconds)
                publish()
            }
        }
    }

    // ---- settings and sync ----

    fun updateSettings(transform: (DeviceSettings) -> DeviceSettings) = launch {
        val old = settings
        val new = transform(old).sanitized()
        if (new.zone() != old.zone() || new.syncFolder != old.syncFolder) {
            // A new store must not be created while the old one may still append (sequence numbers); a folder switch
            // must not run while a sync writes other devices' files.
            actionMutex.withLock { syncLock.withLock { applySettings(old, new) } }
        } else applySettings(old, new)
    }

    private fun applySettings(old: DeviceSettings, new: DeviceSettings) {
        saveSettings(new)
        if (settings.zone() != old.zone()) {
            store = FileEventStore(root, device.id, settings.zone())
            core = DayWorkCore(store, settings.zone(), clock)
            rebuildSyncer()
        } else if (settings.syncFolder != old.syncFolder) {
            // Other devices' copies belong to the old folder (Bastian, 22.11.2026: no mix of two folders).
            // While a move is not finished they are the only complete copy: they go to the new folder instead.
            val st = syncStates.load()
            if (st.carryOver && st.target != null) syncStates.startMove(st.target!!)
            else {
                de.daywork.core.store.LocalCopies.dropOtherDevices(root, device.id)
                // Also without a login it stays known where the data was.
                if (st.target != null) syncStates.save(SyncState(target = st.target))
                core.reload()
            }
            lastSyncStatus = null
            rebuildSyncer()
        }
        if (settings.syncInterval != old.syncInterval) scheduler.configure(settings.syncInterval, syncer != null)
    }

    // Credentials replace the connection: never while a sync uses it (closing it mid-run left the sync hanging).
    fun saveCredentials(c: SyncCredentials) = launch { syncLock.withLock { saveCredentialsNow(c) } }

    private fun saveCredentialsNow(c: SyncCredentials) {
        // Either way the message below is about the login from now on, not the password slot.
        protectionSecretProblem = null
        try {
            secrets.save(c)
            credentials = c
            secretProblem = null
            message = UserMessage.SAVED
        } catch (e: SecretStoreException) {
            secretProblem = e.message
            message = UserMessage.WRITE_FAILED
        }
        rebuildSyncer()
    }

    /** A move: the data of all devices has to go to another place. A new password or token alone is none. */
    private fun isMove(new: SyncCredentials): Boolean {
        val old = syncStates.load().target ?: credentials?.placeId()
        return old != null && old != new.placeId()
    }

    /** What saving [build] would mean; asked before [saveSyncTarget] or [moveSyncTarget]. */
    suspend fun checkSyncTarget(build: (stored: SyncCredentials?) -> SyncCredentials?): TargetChange = withContext(serial) {
        val c = build(credentials)
        if (c == null) TargetChange.INCOMPLETE else if (isMove(c)) TargetChange.MOVE else TargetChange.SAME_PLACE
    }

    /**
     * Moves to another target, with the data of all devices. The old target is synced first, so that nothing it has is
     * left behind; if that fails, nothing changes unless [force]. Nothing is deleted at the old target.
     */
    suspend fun moveSyncTarget(build: (stored: SyncCredentials?) -> SyncCredentials?, folder: String, force: Boolean): MoveResult = withContext(serial) {
        try {
            val c = build(credentials) ?: return@withContext MoveResult.INCOMPLETE
            if (!force && (if (syncer == null) isMove(c) else !runSync())) return@withContext MoveResult.OLD_NOT_SYNCED
            actionMutex.withLock {
                syncLock.withLock {
                    val old = syncStates.load()
                    // First: after a crash in between, rebuildSyncer sees that the login is still the old one.
                    syncStates.startMove(c.placeId())
                    saveCredentialsNow(c)
                    if (credentials != c) {
                        syncStates.save(old)
                        return@withContext MoveResult.WRITE_FAILED
                    }
                    // Not applySettings: a move keeps the other devices' copies, unlike a mere folder change.
                    saveSettings(settings.copy(syncFolder = folder).sanitized())
                    lastSyncStatus = null
                    rebuildSyncer()
                }
            }
            MoveResult.MOVED
        } finally {
            publish()
        }
    }

    /** Settings screen: [build] gets the stored credentials (the screen never sees their secrets); null = incomplete. */
    fun saveSyncTarget(build: (stored: SyncCredentials?) -> SyncCredentials?) {
        launch {
            val c = build(credentials)
            if (c == null) message = UserMessage.INVALID_INPUT else syncLock.withLock { saveCredentialsNow(c) }
        }
    }

    /** "Verbindung testen"; ERROR while the fields are incomplete. */
    suspend fun testConnection(build: (stored: SyncCredentials?) -> SyncCredentials?): ConnectionResult =
        withContext(serial) { build(credentials) }?.let { testConnection(it) } ?: ConnectionResult.ERROR

    fun clearCredentials() = launch { syncLock.withLock {
        // Google: only forgotten here. Google keeps one grant per account and app; revoking it would sign out every other
        // device as well. The user withdraws it for all devices in the Google account (privacy policy says so).
        try {
            secrets.clear()
            secretProblem = null
        } catch (e: SecretStoreException) {
            secretProblem = e.message
        }
        credentials = null
        lastSyncStatus = null
        try {
            protectionSlot.clear()
        } catch (e: SecretStoreException) {
            secretProblem = e.message
            protectionSecretProblem = e.message
        }
        // Also drops the derived keys.
        protection = SyncProtection(protectionSlot, protectionKdf)
        rebuildSyncer()
    } }

    // ---- encryption (does nothing without a sync target) ----

    // Each returns the result of its action; null: it failed (a message says so) or there is no sync target.
    fun enableProtection(password: String) = protectionAction { p, r -> p.enable(r, password) }

    fun enterProtectionPassword(password: String) = protectionAction { p, r -> p.enterPassword(r, password) }

    fun changeProtection(old: String, new: String) = protectionAction { p, r -> p.change(r, old, new) }

    /** Forgotten password. */
    fun resetProtection(new: String) = protectionAction { p, r -> p.reset(r, new) }

    fun switchOffProtection(password: String) = protectionAction { p, r -> p.switchOff(r, password) }

    /** The user agrees to follow a switch-off made on another device; never called by a sync. */
    fun confirmOffProtection() = protectionAction { p, r -> p.confirmOff(r) }

    /** To show it to the user; null: none. */
    fun protectionPassword(): String? = protectionSlot.cached?.password

    private fun protectionAction(run: suspend (SyncProtection, RemoteFs) -> ProtectionResult): Deferred<ProtectionResult?> {
        val done = CompletableDeferred<ProtectionResult?>()
        var result: ProtectionResult? = null
        scope.launch(serial) {
            try {
                runProtectionAction(run) { result = it }
                scheduler.syncNow()
            } finally {
                publish()
            }
        }.invokeOnCompletion { done.complete(result) }
        return done
    }

    private suspend fun runProtectionAction(run: suspend (SyncProtection, RemoteFs) -> ProtectionResult, onResult: (ProtectionResult) -> Unit) =
        syncLock.withLock {
            val r = remote ?: return@withLock
            val p = protection
            protectionUi = protectionUi.copy(lastResult = null, busy = true)
            publish()
            try {
                // Off the serial dispatcher: deriving the key takes a while, taps must not wait for it.
                val result = withContext(dispatcher) { run(p, r) }
                onResult(result)
                protectionUi = protectionUi.copy(lastResult = result)
                if (result == ProtectionResult.OK && protectionSecretProblem != null) {
                    if (secretProblem == protectionSecretProblem) secretProblem = null
                    protectionSecretProblem = null
                }
                // Read first: copying around the suspension would drop a change made meanwhile (plain devices).
                val state = withContext(dispatcher) { p.state(r) }
                protectionUi = protectionUi.copy(state = state)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                message = UserMessage.PROTECTION_FAILED
            } catch (e: SecretStoreException) {
                secretProblem = e.message
                protectionSecretProblem = e.message
                message = UserMessage.WRITE_FAILED
            } catch (e: RemoteException) {
                // Offline after the action itself succeeded: the result says enough, the next sync sets the state.
                if (!e.offline) message = UserMessage.PROTECTION_FAILED
            } catch (e: Exception) {
                message = UserMessage.PROTECTION_FAILED
            } finally {
                protectionUi = protectionUi.copy(busy = false)
            }
        }

    /** Before the first run with a target: what this device knows by itself. */
    private fun localProtection() = ProtectionUi(
        when {
            protectionSlot.load() != null -> ProtectionState.ON
            protectionSlot.seenGeneration() != null -> ProtectionState.PASSWORD_NEEDED
            else -> ProtectionState.OFF
        },
        emptyList(), null, busy = false,
    )

    /**
     * The protection state comes from the guard, which only runs as part of a real run. The status an action reads after
     * its pre-sync was given up may come from no run or an older one.
     */
    private fun guardFor(p: SyncProtection) = object : SyncGuard {
        override suspend fun prepare(base: RemoteFs): Guarded = p.prepare(base).also { g ->
            if (p !== protection) return@also   // of a connection disconnected meanwhile
            val state = when (g) {
                is Guarded.Go -> if (g.generation != null) ProtectionState.ON else ProtectionState.OFF
                is Guarded.Stop -> when (g.reason) {
                    StopReason.PASSWORD_NEEDED -> ProtectionState.PASSWORD_NEEDED
                    StopReason.MARKER_TAMPERED -> ProtectionState.TAMPERED
                    StopReason.OFF_ELSEWHERE -> ProtectionState.OFF_ELSEWHERE
                }
            }
            val plain = if (state == ProtectionState.ON) protectionUi.plainDevices else emptyList()
            protectionUi = protectionUi.copy(state = state, plainDevices = plain)
        }

        override fun rewriteFinished(generation: String?) = p.rewriteFinished(generation)
    }

    /** A run that was offline or failed otherwise keeps the old list. */
    private fun followPlainDevices(s: SyncStatus) {
        if (s.offline || s.problems.any { it is SyncProblem.Failed }) return
        val plain = s.problems.filterIsInstance<SyncProblem.PlainDevice>().map { deviceName(it.deviceId) }
        protectionUi = protectionUi.copy(plainDevices = plain)
    }

    /** From the local copy of its `device.json`; the id if there is none. */
    private fun deviceName(id: String): String = runCatching {
        val bytes = AtomicFile.readOrNull(Path(root, "devices/$id/device.json"))!!
        Json { ignoreUnknownKeys = true }.decodeFromString(DeviceInfo.serializer(), bytes.decodeToString()).name
    }.getOrDefault(id)

    suspend fun testConnection(c: SyncCredentials): ConnectionResult = withContext(serial) {
        val r = remoteFactory(c, "") ?: return@withContext ConnectionResult.ERROR
        try {
            ConnectionCheck.check(r)
        } finally {
            if (r !== remote) (r as? AutoCloseable)?.close()
        }
    }

    /** One sync now, returning when it is done (background worker on Android). */
    suspend fun syncAndWait() = withContext(serial) {
        runSync()
        publish()
    }

    /** What notification, widget and tray show; changes only when one of their values changes. */
    val status: StateFlow<StatusSnapshot> by lazy {
        ui.map { statusSnapshot(it) }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, statusSnapshot(ui.value))
    }

    /** "Jetzt synchronisieren"; does nothing without credentials. */
    fun syncNow() = scheduler.syncNow()

    /** One sync run, started by the [scheduler]; true if nothing is left undone. */
    private suspend fun runSync(): Boolean {
        var complete = false
        syncLock.withLock {
            val s = syncer ?: return false
            syncRunning = true
            try {
                publish()
                lastSyncStatus = core.sync(s)
                complete = core.lastSyncComplete
            } catch (e: CancellationException) {
                // Only our own cancellation ends the loop; a closed HTTP client's cancellation is a failed run.
                currentCoroutineContext().ensureActive()
                lastSyncStatus = core.syncStatus(s)
            } catch (e: Exception) {
                lastSyncStatus = core.syncStatus(s)
            } finally {
                syncRunning = false
                checkForgotten(onlyClear = true)
            }
        }
        return complete
    }

    // ---- internals ----

    private fun rangeProblem(start: Instant, end: Instant, at: Instant): UserMessage? = when {
        end <= start -> UserMessage.END_BEFORE_START
        end > at -> UserMessage.END_IN_FUTURE
        else -> null
    }

    private fun launch(block: suspend () -> Unit) {
        scope.launch(serial) {
            try {
                block()
            } finally {
                publish()
            }
        }
    }

    /** Captures the tap time before anything else (a slow pre-sync must not shift it). */
    private fun action(
        startStop: Boolean = false,
        file: String? = null,
        validate: (Projection, Instant) -> UserMessage? = { _, _ -> null },
        build: (Projection, Instant) -> List<Payload>,
        after: () -> Unit = {},
    ): Deferred<Unit> {
        val at = clock.now()
        val saved = CompletableDeferred<Unit>()
        scope.launch(serial) {
            if (startStop && pending) { saved.complete(Unit); return@launch }
            validate(core.projection, at)?.let {
                message = it
                publish()
                saved.complete(Unit)
                return@launch
            }
            if (startStop) pending = true
            publish()
            var uploadWith: Syncer? = null
            actionMutex.withLock {
                pending = true
                val s = if (settings.syncOnAction) syncer else null
                syncRunning = s != null
                publish()
                try {
                    nextUndo = null
                    var built = false
                    // Fetch, then execute; the card shows the result right away, the upload follows below.
                    // The fetch runs without syncLock: a run prepared as plain may finish a plaintext upload right after
                    // protection was switched on. That heals itself: the next run sees the new generation and rewrites
                    // everything, and the late run's rewriteFinished(null) is ignored.
                    if (core.actLocal(s, file) { p -> build(p, at).also { built = it.isNotEmpty() } }) uploadWith = s
                    if (built) undo = nextUndo
                    nextUndo = null
                    s?.let { lastSyncStatus = core.syncStatus(it) }
                    after()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalArgumentException) {
                    message = UserMessage.INVALID_INPUT
                } catch (e: Exception) {
                    message = UserMessage.WRITE_FAILED
                } finally {
                    pending = false
                    syncRunning = uploadWith != null
                    publish()
                    saved.complete(Unit)
                }
            }
            uploadWith?.let { s ->
                try {
                    // Same lock as the zone switch: the store must not be replaced during the upload.
                    syncLock.withLock { lastSyncStatus = core.upload(s) }
                } finally {
                    syncRunning = false
                    publish()
                }
            }
        }.invokeOnCompletion { saved.complete(Unit) }
        return saved
    }

    companion object {
        const val UNDO_SECONDS = 10
    }

    private fun applyLanguage(s: DeviceSettings) {
        Format.language = resolveLanguage(s.language, deviceLanguageTag())
    }

    private fun saveSettings(s: DeviceSettings) {
        settings = s
        applyLanguage(s)
        try {
            settingsStore.save(s)
        } catch (e: Exception) {
            message = UserMessage.WRITE_FAILED
        }
    }

    private fun rebuildSyncer(configure: Boolean = true) {
        (remote as? AutoCloseable)?.close()
        val c = credentials
        remote = c?.let { remoteFactory(it, settings.syncFolder) }
        // Google Drive that cannot be used here (no client in this build, no Play services): the Google fields say why.
        if (c != null && remote == null) secretProblem = if (c is SyncCredentials.GoogleDrive) Texts.googleUnavailable else Texts.credentialsNewer
        syncer = remote?.let { Syncer(root, device, it, clock, store, guardFor(protection)) }
        protectionUi = localProtection()
        // Remember which place the etags belong to (1.0.x did not).
        if (c != null && remote != null) syncStates.load().let {
            if (it.target == null) syncStates.save(it.copy(target = c.placeId()))
            // Login and state disagree (interrupted move): the etags belong elsewhere, everything is carried again.
            else if (it.target != c.placeId()) syncStates.startMove(c.placeId())
        }
        if (configure) scheduler.configure(settings.syncInterval, syncer != null)
    }

    private fun checkForgotten(onlyClear: Boolean = false) {
        val since = core.reminders(settings.reminderSettings()).filterIsInstance<Reminder.RunningSinceYesterday>().firstOrNull()
        forgottenStop = if (since == null) null else if (onlyClear) forgottenStop else since.start
    }

    private fun publish() {
        checkForgotten(onlyClear = true)
        _ui.value = compute()
    }

    private fun compute(): UiState {
        val now = clock.now()
        val p = core.projection
        val running = p.runningSection
        val reminders = core.reminders(settings.reminderSettings())
        val banner = reminders.firstOrNull { it == Reminder.StillWorkingLate || it == Reminder.TooLong }
            ?.takeIf { running != null && running.id != bannerDismissedFor }
        val today = now.toLocalDateTime(core.zone).date
        return UiState(
            today = core.today(),
            week = core.period(PeriodKind.WEEK, today),
            month = core.period(PeriodKind.MONTH, today),
            running = running,
            projection = p,
            zone = core.zone,
            now = now,
            banner = banner,
            forgottenStop = forgottenStop,
            settings = settings,
            device = device,
            sync = SyncUi(
                configured = syncer != null,
                running = syncRunning,
                status = lastSyncStatus ?: syncer?.let { core.syncStatus(it) },
                secretKind = secrets.kind,
                secretProblem = secretProblem,
                saved = credentials?.withoutSecrets(),
            ),
            protection = protectionUi,
            pending = pending,
            message = message,
            loadProblems = core.loadProblems.size,
            dataFallback = dataFallback,
            undo = undo?.takeIf { now <= it.until },
            runningTimer = p.runningTimer,
            runningTask = p.runningTimer?.let { p.quests.task(it.task) },
            todayQuest = QuestReport.dayMinutes(p, today, core.zone, now),
            weekQuestMinutes = QuestReport.weekMinutes(p, today, core.zone, now).questMinutes,
        )
    }
}
