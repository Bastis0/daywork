package de.daywork.core.sync

/** Why a guarded run did not touch the share. */
enum class StopReason { PASSWORD_NEEDED, MARKER_TAMPERED, OFF_ELSEWHERE }

sealed interface Guarded {
    /** Sync through [remote]; [generation]: the key generation it writes, null for plaintext. */
    data class Go(val remote: RemoteFs, val generation: String?) : Guarded

    /** Neither upload nor download this run. */
    data class Stop(val reason: StopReason) : Guarded
}

/** Decides before every run how (and whether) the [Syncer] talks to the share. */
interface SyncGuard {
    suspend fun prepare(base: RemoteFs): Guarded

    /** Every local file is on the share in the form of [generation] (null: plaintext). */
    fun rewriteFinished(generation: String?) {}
}
