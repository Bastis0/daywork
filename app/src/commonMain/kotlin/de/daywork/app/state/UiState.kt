package de.daywork.app.state

import de.daywork.app.settings.DeviceSettings
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.command.Reminder
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Task
import de.daywork.core.projection.Timer
import de.daywork.core.projection.Section
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodSummary
import de.daywork.core.store.DeviceInfo
import de.daywork.core.sync.crypto.ProtectionResult
import de.daywork.core.sync.crypto.ProtectionState
import de.daywork.core.sync.SyncStatus
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

/** Everything the screens render; produced by [AppState]. */
data class UiState(
    val today: DaySummary,
    val week: PeriodSummary,
    val month: PeriodSummary,
    val running: Section?,
    val projection: Projection,
    val zone: TimeZone,
    val now: Instant,
    /** "Arbeitest du noch?" (late / too long) unless dismissed for the running section. */
    val banner: Reminder?,
    /** Start of a section running since an earlier day; set on open/resume only (dialog "Wann hast du aufgehört?"). */
    val forgottenStop: Instant?,
    val settings: DeviceSettings,
    val device: DeviceInfo,
    val sync: SyncUi,
    val protection: ProtectionUi,
    /** An action is being saved/synced; start/stop are disabled meanwhile. */
    val pending: Boolean,
    val message: UserMessage?,
    /** Lines of the local log that could not be read. */
    val loadProblems: Int,
    /** "Rückgängig" for the last delete/move/done; null after 10 s or another action. */
    val undo: UndoAction? = null,
    /** Data could not be kept next to the portable EXE. */
    val dataFallback: Boolean = false,
    val runningTimer: Timer? = null,
    val runningTask: Task? = null,
    /** Quest minutes of today by quest (null = without quest). */
    val todayQuest: Map<EntityId?, Int> = emptyMap(),
    /** Minutes of tasks with a quest this week (header bar against the week goal). */
    val weekQuestMinutes: Int = 0,
) {
    val quests: QuestState get() = projection.quests
}

data class SyncUi(
    val configured: Boolean,
    val running: Boolean,
    val status: SyncStatus?,
    val secretKind: SecretStoreKind,
    /** Why credentials cannot be read or written; never contains secrets. */
    val secretProblem: String?,
    /** What is saved, without passwords and tokens; null: nothing. */
    val saved: SyncCredentials? = null,
)

/** Encryption of the files on the sync target. */
data class ProtectionUi(
    val state: ProtectionState,
    /** Names of other devices whose files on the share are still plaintext. */
    val plainDevices: List<String>,
    /** Of the last action; null: none, or it failed with a [UserMessage]. */
    val lastResult: ProtectionResult?,
    val busy: Boolean,
)

enum class TargetChange { INCOMPLETE, SAME_PLACE, MOVE }

enum class MoveResult { MOVED, INCOMPLETE, OLD_NOT_SYNCED, WRITE_FAILED }

/** Plain keys; the UI maps them to string resources (AppState has no resources). */
enum class UserMessage { END_BEFORE_START, END_IN_FUTURE, INVALID_INPUT, WRITE_FAILED, SAVED, OVERLAPS_WORK, EXPORT_SAVED, EXPORT_FAILED, DATA_FALLBACK, QUIET_FAILED, PROTECTION_FAILED, BROWSER_OPENED }

sealed interface ImportResult {
    data class Done(val imported: Int) : ImportResult

    /** The data changed since the preview: [open] rows need a decision, nothing was written. */
    data class Changed(val open: Int) : ImportResult
    data object Failed : ImportResult
}
