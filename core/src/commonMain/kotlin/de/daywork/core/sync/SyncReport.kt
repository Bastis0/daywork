package de.daywork.core.sync

import kotlin.time.Instant

sealed interface SyncProblem {
    /** Someone else changed this device's file on the share; merged, nothing lost. */
    data class OwnFileChangedRemotely(val path: String) : SyncProblem

    /** Another device's file on the share lacks lines this device has; local lines kept. */
    data class RemoteLostLines(val path: String, val missing: Int) : SyncProblem

    /** Lines on the share that are not complete JSON (e.g. half uploaded); not taken over locally. */
    data class DamagedRemoteLines(val path: String, val count: Int) : SyncProblem

    /** [status]: HTTP status if the server answered (401 = sign in again, 507 = no space left). */
    data class Failed(val path: String, val message: String, val status: Int? = null) : SyncProblem

    /** The run was stopped before touching the share (password needed, marker changed). */
    data class Protection(val reason: StopReason) : SyncProblem

    /** Another device still writes unencrypted although protection is on. */
    data class PlainDevice(val deviceId: String) : SyncProblem

    /** A file on the share could not be decrypted; neither taken over nor overwritten, tried again next run. */
    data class Unreadable(val path: String) : SyncProblem

    /** A file could not yet be written in the new form; tried again next run. */
    data class NotRewritten(val path: String) : SyncProblem
}

/** [downloaded]: event files written locally. [finishedAt] is null if the run did not complete (offline or failed). */
data class SyncReport(
    val uploaded: Int,
    val downloaded: Int,
    val offline: Boolean,
    val problems: List<SyncProblem>,
    val finishedAt: Instant?,
)
