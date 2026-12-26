package de.daywork.core.sync.crypto

import de.daywork.core.sync.Guarded
import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.StopReason
import de.daywork.core.sync.SyncGuard
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The sync password and the key generation it was checked against. */
data class StoredProtection(val password: String, val generation: String) {
    override fun toString() = "StoredProtection(generation=$generation)"
}

/** Where the password lives (the platform's secret store). */
interface ProtectionSecret {
    fun load(): StoredProtection?
    fun save(p: StoredProtection)

    /**
     * Not secret: the generation of the last enabled marker this device met while it had no password for it (or the one
     * it installed); null if it never met protection. Keeps a device that has seen protection from going plain because
     * the marker is gone or off, and names the generation an off proof must have ended.
     */
    fun seenGeneration(): String?
    fun saveSeenGeneration(generation: String)

    /** Forgets the password and the seen generation. */
    fun clear()
}

enum class ProtectionResult { OK, WRONG_PASSWORD, TOO_SHORT, ALREADY_ON, CONFLICT, OFFLINE }

enum class ProtectionState { OFF, ON, PASSWORD_NEEDED, TAMPERED, OFF_ELSEWHERE }

/**
 * Reads the marker [Markers.PATH] before every run and decides how the [de.daywork.core.sync.Syncer] may talk to the
 * share (spec "Ablauf beim Sync"). Never lets a run write plaintext while the marker is on. **No marker switches a
 * device to plaintext by itself:** an off marker whose proof verifies stops the run ([StopReason.OFF_ELSEWHERE]) until
 * the user confirms on this device ([confirmOff]); one that does not verify is [StopReason.MARKER_TAMPERED].
 *
 * An enabled marker is used whenever this device's password verifies against it: the stored generation always, and a
 * new generation is taken over without asking. A marker put back on the share can therefore only cause re-encryption
 * under the same password.
 *
 * Accepted limits (spec "Bekannte Grenzen"): a device that never saw protection trusts the first state it finds; a device
 * that has not entered a new password can be held on its old generation by anyone who can write to the share (its data
 * stays encrypted, never plaintext).
 *
 * Derived keys are held in memory only: per (generation, salt), and the old generation's key after [change],
 * [switchOff] or [confirmOff], until the Syncer reports that the rewrite is finished.
 */
class SyncProtection(private val secret: ProtectionSecret, private val kdf: KdfParams = KdfParams()) : SyncGuard {
    private data class CacheKey(val generation: String, val salt: String)

    /** Keys of older generations still needed to read the share, kept until the rewrite for [until] is finished. */
    private class Retained(val until: String?, val keys: Map<String, ByteArray>)

    /** Only keys that were verified against a marker's check value or off proof. */
    private val cache = ConcurrentHashMap<CacheKey, ByteArray>()
    private val retained = AtomicReference<Retained?>(null)

    /**
     * Markers the stored password did not fit: not derived again on every run. The whole marker, so that a tampered one
     * never blocks the genuine one with the same generation and salt.
     */
    private val failed = ConcurrentHashMap.newKeySet<EncryptionMarker>()
    private val mutex = Mutex()

    private sealed interface Decision {
        /** [adopt]: the stored password fits a new generation (e.g. the marker was created again). */
        data class Encrypted(val generation: String, val key: ByteArray, val adopt: Boolean = false) : Decision
        data object Plain : Decision
        data class Stop(val reason: StopReason) : Decision
        /** No marker on the share, but this device has a password: protection stays on (spec "Ablauf" 6). */
        data class Recreate(val stored: StoredProtection) : Decision
    }

    private class Remote(val raw: ByteArray?, val etag: String?) {
        val marker: EncryptionMarker? = raw?.let(Markers::parse)
        val missing get() = raw == null
    }

    override suspend fun prepare(base: RemoteFs): Guarded = mutex.withLock {
        repeat(2) {
            val remote = read(base)
            val stored = secret.load()
            // Remembered even when this run stops: from now on a missing or off marker is no way to plain.
            remote.marker?.takeIf { it.enabled && stored == null && it.generation != secret.seenGeneration() }
                ?.let { secret.saveSeenGeneration(it.generation) }
            when (val d = decide(remote, stored, secret.seenGeneration())) {
                is Decision.Stop -> return@withLock Guarded.Stop(d.reason)
                Decision.Plain -> return@withLock if (remote.missing) {
                    Guarded.Go(base, null)
                } else {
                    // Leftover ciphertext stays readable with the retained key, never merged as text.
                    Guarded.Go(ProtectedRemoteFs(base, retainedKeys(), null), null)
                }
                is Decision.Encrypted -> {
                    if (d.adopt && stored != null) {
                        installNew(stored.password, remote.marker!!, d.key, keepOld = true, old = oldOfStored(d.generation))
                    }
                    return@withLock Guarded.Go(encrypted(base, d.generation, d.key), d.generation)
                }
                is Decision.Recreate -> {
                    val (marker, key) = Markers.create(d.stored.password.toCharArray(), kdf)
                    if (putMarker(base, marker, null) is PutResult.Ok) {
                        installNew(d.stored.password, marker, key, keepOld = true, old = oldOfStored(marker.generation))
                        return@withLock Guarded.Go(encrypted(base, marker.generation, key), marker.generation)
                    }
                    // Another device created one meanwhile: decide again against it.
                }
            }
        }
        Guarded.Stop(StopReason.PASSWORD_NEEDED)
    }

    /** For tests: the generations whose keys are held in memory. */
    internal fun heldGenerations(): Set<String> = cache.keys.map { it.generation }.toSet() + retainedKeys().keys

    /**
     * Drops the old keys once every local file is on the share in the form of the current target. A late report of a run
     * that started before a change names another generation and changes nothing.
     */
    override fun rewriteFinished(generation: String?) {
        val r = retained.get()
        val target = if (r != null) r.until else secret.load()?.generation
        if (generation != target) return
        retained.compareAndSet(r, null)
        cache.keys.removeIf { it.generation != generation }
    }

    suspend fun state(base: RemoteFs): ProtectionState = mutex.withLock {
        val remote = read(base)
        val stored = secret.load()
        val seen = remote.marker?.takeIf { it.enabled && stored == null }?.generation ?: secret.seenGeneration()
        when (val d = decide(remote, stored, seen)) {
            is Decision.Encrypted, is Decision.Recreate -> ProtectionState.ON
            Decision.Plain -> ProtectionState.OFF
            is Decision.Stop -> when (d.reason) {
                StopReason.PASSWORD_NEEDED -> ProtectionState.PASSWORD_NEEDED
                StopReason.MARKER_TAMPERED -> ProtectionState.TAMPERED
                StopReason.OFF_ELSEWHERE -> ProtectionState.OFF_ELSEWHERE
            }
        }
    }

    suspend fun enable(base: RemoteFs, password: String): ProtectionResult = action {
        if (password.length < MIN_LENGTH) return@action ProtectionResult.TOO_SHORT
        val remote = read(base)
        val existing = remote.marker
        when {
            !remote.missing && existing == null -> ProtectionResult.CONFLICT   // unreadable or newer: never overwrite
            existing != null && existing.enabled -> takeOver(existing, password)
            else -> {
                // Switched off elsewhere and on again here: files not yet rewritten are still in the old form. Derived
                // before the put: no key derivation between the marker on the share and the saved password.
                val off = existing?.let { m -> secret.load()?.let { s -> offKey(m, s)?.let { s.generation to it } } }
                val (marker, key) = Markers.create(password.toCharArray(), kdf)
                when (putMarker(base, marker, remote.etag)) {
                    is PutResult.Ok -> {
                        installNew(password, marker, key, keepOld = true, old = off ?: oldOfStored(marker.generation))
                        ProtectionResult.OK
                    }
                    // Another device was faster: its marker counts.
                    PutResult.PreconditionFailed ->
                        read(base).marker?.takeIf { it.enabled }?.let { takeOver(it, password) } ?: ProtectionResult.CONFLICT
                }
            }
        }
    }

    suspend fun enterPassword(base: RemoteFs, password: String): ProtectionResult = action {
        val marker = read(base).marker ?: return@action ProtectionResult.CONFLICT
        if (!marker.enabled) return@action passwordForOff(marker, password)
        val key = Markers.unlock(marker, password.toCharArray()) ?: return@action ProtectionResult.WRONG_PASSWORD
        installNew(password, marker, key, keepOld = true, old = oldOfStored(marker.generation))
        ProtectionResult.OK
    }

    suspend fun change(base: RemoteFs, old: String, new: String): ProtectionResult = action {
        if (new.length < MIN_LENGTH) return@action ProtectionResult.TOO_SHORT
        val remote = read(base)
        val current = currentMarker(remote) ?: return@action ProtectionResult.CONFLICT
        val oldKey = Markers.unlock(current, old.toCharArray()) ?: return@action ProtectionResult.WRONG_PASSWORD
        val (marker, key) = Markers.create(new.toCharArray(), kdf)
        when (base.put(Markers.PATH, Markers.encode(marker), remote.etag)) {
            is PutResult.Ok -> {
                installNew(new, marker, key, keepOld = true, old = current.generation to oldKey)
                ProtectionResult.OK
            }
            PutResult.PreconditionFailed -> ProtectionResult.CONFLICT
        }
    }

    /**
     * Forgotten password: a new generation without asking for the old one. A key this device still has for the old one
     * (in memory, or from the stored password and the marker) is kept for the rewrite; without it, files of the old
     * generation that this device never exchanged in this version stay unreadable here.
     */
    suspend fun reset(base: RemoteFs, new: String): ProtectionResult = action {
        if (new.length < MIN_LENGTH) return@action ProtectionResult.TOO_SHORT
        val remote = read(base)
        val old = secret.load()?.let { s ->
            val oldKey = cachedKey(s.generation)
                ?: currentMarker(remote)?.let { verifiedKey(it, s.password) }
                ?: remote.marker?.takeIf { !it.enabled }?.let { offKey(it, s) }
            oldKey?.let { s.generation to it }
        }
        val (marker, key) = Markers.create(new.toCharArray(), kdf)
        when (putMarker(base, marker, remote.etag)) {
            is PutResult.Ok -> {
                installNew(new, marker, key, keepOld = true, old = old)
                ProtectionResult.OK
            }
            PutResult.PreconditionFailed -> ProtectionResult.CONFLICT
        }
    }

    suspend fun switchOff(base: RemoteFs, password: String): ProtectionResult = action {
        val remote = read(base)
        val current = currentMarker(remote) ?: return@action ProtectionResult.CONFLICT
        val key = Markers.unlock(current, password.toCharArray()) ?: return@action ProtectionResult.WRONG_PASSWORD
        val off = Markers.switchOff(current, key)
        when (base.put(Markers.PATH, Markers.encode(off), remote.etag)) {
            is PutResult.Ok -> {
                forget()
                retain(until = null, current.generation to key)
                ProtectionResult.OK
            }
            PutResult.PreconditionFailed -> ProtectionResult.CONFLICT
        }
    }

    /**
     * Protection was switched off on another device ([StopReason.OFF_ELSEWHERE]): the user agrees to switch it off here
     * too. Verifies the proof again; from the next run this device writes plaintext.
     */
    suspend fun confirmOff(base: RemoteFs): ProtectionResult = action {
        val off = read(base).marker?.takeIf { !it.enabled } ?: return@action ProtectionResult.CONFLICT
        val stored = secret.load() ?: return@action ProtectionResult.CONFLICT
        val key = offKey(off, stored) ?: return@action ProtectionResult.CONFLICT
        forget()
        retain(until = null, stored.generation to key)
        ProtectionResult.OK
    }

    /** [existing] is on: this device joins it if [password] fits, otherwise the UI asks for the other password. */
    private fun takeOver(existing: EncryptionMarker, password: String): ProtectionResult {
        if (secret.load()?.generation == existing.generation) return ProtectionResult.ALREADY_ON
        val key = Markers.unlock(existing, password.toCharArray()) ?: return ProtectionResult.CONFLICT
        installNew(password, existing, key, keepOld = true, old = oldOfStored(existing.generation))
        return ProtectionResult.OK
    }

    /**
     * A device without the password of the generation an off marker ended (it only saw protection): the typed password
     * must prove the off. It is then stored for that generation, so the device takes the one path to plaintext:
     * [StopReason.OFF_ELSEWHERE], then [confirmOff].
     */
    private fun passwordForOff(off: EncryptionMarker, password: String): ProtectionResult {
        val previous = secret.load()?.generation ?: secret.seenGeneration() ?: return ProtectionResult.CONFLICT
        val key = SyncCipher.deriveKey(password.toCharArray(), Base64.getDecoder().decode(off.salt), off.kdf)
        if (!Markers.offIsGenuine(off, key, previous)) return ProtectionResult.WRONG_PASSWORD
        cache.keys.removeIf { it.generation != previous }
        cache[CacheKey(previous, off.salt)] = key
        failed.clear()
        secret.save(StoredProtection(password, previous))
        return ProtectionResult.OK
    }

    /** The enabled marker of this device's stored generation, verified only by the caller's password. */
    private fun currentMarker(remote: Remote): EncryptionMarker? {
        val stored = secret.load() ?: return null
        return remote.marker?.takeIf { it.enabled && it.generation == stored.generation }
    }

    /** The key of the stored generation if it is still in memory and [generation] replaces it. */
    private fun oldOfStored(generation: String): Pair<String, ByteArray>? =
        secret.load()?.takeIf { it.generation != generation }?.let { s -> cachedKey(s.generation)?.let { s.generation to it } }

    /**
     * Writes neither the share nor the secret (only the in-memory key caches): [prepare] and [state] share it.
     * [seen]: the generation of protection this device met without a password for it.
     */
    private fun decide(remote: Remote, stored: StoredProtection?, seen: String?): Decision {
        if (remote.missing) {
            return when {
                stored != null -> Decision.Recreate(stored)
                seen != null -> Decision.Stop(StopReason.PASSWORD_NEEDED)
                else -> Decision.Plain
            }
        }
        val marker = remote.marker ?: return Decision.Stop(StopReason.MARKER_TAMPERED)
        if (marker.enabled) {
            if (stored == null) return Decision.Stop(StopReason.PASSWORD_NEEDED)
            val key = verifiedKey(marker, stored.password)
            if (stored.generation == marker.generation) {
                // Same generation but the password no longer fits: salt, check or KDF were changed on the share.
                return key?.let { Decision.Encrypted(marker.generation, it) } ?: Decision.Stop(StopReason.MARKER_TAMPERED)
            }
            // Another generation the stored password fits (e.g. the marker was created again): taken over.
            return key?.let { Decision.Encrypted(marker.generation, it, adopt = true) } ?: Decision.Stop(StopReason.PASSWORD_NEEDED)
        }
        if (stored == null) return if (seen == null) Decision.Plain else Decision.Stop(StopReason.PASSWORD_NEEDED)
        // Never plaintext by itself: a genuine off waits for the user's confirmation.
        return if (offKey(marker, stored) != null) Decision.Stop(StopReason.OFF_ELSEWHERE) else Decision.Stop(StopReason.MARKER_TAMPERED)
    }

    /** The stored generation's key if [off] was written with it; switchOff keeps that generation's salt and KDF. */
    private fun offKey(off: EncryptionMarker, stored: StoredProtection): ByteArray? {
        cachedKey(stored.generation)?.let { return it.takeIf { Markers.offIsGenuine(off, it, stored.generation) } }
        if (off in failed) return null
        val key = SyncCipher.deriveKey(stored.password.toCharArray(), Base64.getDecoder().decode(off.salt), off.kdf)
        if (!Markers.offIsGenuine(off, key, stored.generation)) {
            failed += off
            return null
        }
        cache[CacheKey(stored.generation, off.salt)] = key
        return key
    }

    private fun verifiedKey(marker: EncryptionMarker, password: String): ByteArray? {
        val id = CacheKey(marker.generation, marker.salt)
        cache[id]?.let { return it }
        if (marker in failed) return null
        return Markers.unlock(marker, password.toCharArray())?.also { cache[id] = it } ?: null.also { failed += marker }
    }

    private fun cachedKey(generation: String): ByteArray? =
        cache.entries.firstOrNull { it.key.generation == generation }?.value ?: retained.get()?.keys?.get(generation)

    /** Saves the password for [marker] once the marker is on the share (or verified there). */
    private fun installNew(password: String, marker: EncryptionMarker, key: ByteArray, keepOld: Boolean, old: Pair<String, ByteArray>?) {
        // Older generations live on only in [retained], until the rewrite is finished.
        cache.keys.removeIf { it.generation != marker.generation }
        cache[CacheKey(marker.generation, marker.salt)] = key
        failed.clear()
        secret.save(StoredProtection(password, marker.generation))
        secret.saveSeenGeneration(marker.generation)
        retained.updateAndGet { r ->
            val keys = (if (keepOld) r?.keys.orEmpty() else emptyMap()) + listOfNotNull(old)
            keys.takeIf { it.isNotEmpty() }?.let { Retained(marker.generation, it - marker.generation) }
        }
    }

    /** The password and the seen generation; the in-memory key stays in [retained] until the plain rewrite is finished. */
    private fun forget() {
        secret.clear()
        failed.clear()
    }

    private fun retain(until: String?, old: Pair<String, ByteArray>) {
        retained.updateAndGet { r -> Retained(until, r?.keys.orEmpty() + old) }
    }

    private fun retainedKeys(): Map<String, ByteArray> = retained.get()?.keys.orEmpty()

    /** The first marker of a new target folder: that folder may not exist yet (the Syncer only creates it later). */
    private suspend fun putMarker(base: RemoteFs, marker: EncryptionMarker, ifMatch: String?): PutResult {
        if (ifMatch == null) base.mkdirs("")
        return base.put(Markers.PATH, Markers.encode(marker), ifMatch)
    }

    private fun encrypted(base: RemoteFs, generation: String, key: ByteArray) =
        ProtectedRemoteFs(base, retainedKeys() + (generation to key), generation to key)

    private suspend fun read(base: RemoteFs): Remote {
        val got = base.get(Markers.PATH)
        return Remote(got?.first, got?.second)
    }

    /** Serialised with [prepare]; a share that cannot be reached is [ProtectionResult.OFFLINE]. */
    private suspend fun action(block: suspend () -> ProtectionResult): ProtectionResult = mutex.withLock {
        try {
            block()
        } catch (e: RemoteException) {
            if (e.offline) ProtectionResult.OFFLINE else throw e
        }
    }

    private companion object {
        const val MIN_LENGTH = 8
    }
}
