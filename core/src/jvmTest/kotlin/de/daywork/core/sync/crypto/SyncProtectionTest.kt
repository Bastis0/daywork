package de.daywork.core.sync.crypto

import de.daywork.core.store.AtomicFile
import de.daywork.core.sync.Device
import de.daywork.core.sync.FakeRemoteFs
import de.daywork.core.sync.Guarded
import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.RemoteRead
import de.daywork.core.sync.StopReason
import de.daywork.core.sync.SyncProblem
import de.daywork.core.sync.SyncStateStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class SyncProtectionTest {
    private val remote = FakeRemoteFs()
    private val devices = mutableListOf<Device>()
    private val cheap = KdfParams(memoryKiB = 64, iterations = 1, parallelism = 1)

    private class MemorySecret(var value: StoredProtection? = null) : ProtectionSecret {
        var seen: String? = null
        override fun load() = value
        override fun save(p: StoredProtection) { value = p }
        override fun seenGeneration() = seen
        override fun saveSeenGeneration(generation: String) { seen = generation }
        override fun clear() { value = null; seen = null }
    }

    private inner class Node(name: String, val secret: MemorySecret = MemorySecret()) {
        var protection = SyncProtection(secret, cheap)
        val device = Device(remote, name, guard = object : de.daywork.core.sync.SyncGuard {
            override suspend fun prepare(base: RemoteFs) = protection.prepare(base)
            override fun rewriteFinished(generation: String?) = protection.rewriteFinished(generation)
        }).also { devices += it }
        val events get() = device.eventsDir
        suspend fun sync() = device.syncer.sync()
        fun append(at: String) = device.append(at)
        /** As after a restart: the same secret, nothing in memory. */
        fun restart() { protection = SyncProtection(secret, cheap) }

        /** Off on another device: this one stops without touching devices/ until the user confirms. */
        suspend fun confirmOffElsewhere() {
            val before = remote.calls.size
            assertEquals(Guarded.Stop(StopReason.OFF_ELSEWHERE), protection.prepare(remote))
            assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.OFF_ELSEWHERE)), sync().problems)
            assertTrue(newPuts(before).isEmpty(), newPuts(before).toString())
            assertEquals(ProtectionState.OFF_ELSEWHERE, protection.state(remote))
            assertNotNull(secret.value)
            assertEquals(ProtectionResult.OK, protection.confirmOff(remote))
            assertNull(secret.value)
        }
    }

    @AfterTest
    fun cleanUp() = devices.forEach { it.dir.delete() }

    private fun shareFiles() = remote.files.filterKeys { it.startsWith("devices/") }

    private fun marker() = Markers.parse(remote.files.getValue(Markers.PATH).first)!!

    private fun assertAllEncrypted() {
        val generation = marker().generation
        assertTrue(shareFiles().isNotEmpty())
        shareFiles().forEach { (path, v) ->
            assertTrue(SyncCipher.isEncrypted(v.first), "$path is plaintext")
            assertEquals(generation, SyncCipher.generationOf(v.first), path)
        }
    }

    private fun assertAllPlain() = shareFiles().forEach { (path, v) ->
        assertFalse(SyncCipher.isEncrypted(v.first), "$path is encrypted")
        assertFalse("DWENC1" in v.first.decodeToString(), "$path holds ciphertext")
    }

    private fun ownEvents(n: Node) = n.device.store.load().events.filter { it.device == n.device.info.id }.toSet()

    private fun assertHasAll(at: Node, vararg from: Node) = from.forEach { f ->
        assertTrue(at.device.store.load().events.toSet().containsAll(ownEvents(f)), "events of ${f.device.info.name} missing")
    }

    private fun newPuts(since: Int) = remote.calls.drop(since).filter { it.startsWith("PUT devices") || it.startsWith("MKDIRS devices") }

    private fun noLocalCiphertext(n: Node) {
        val root = Path(n.device.dir.path, "devices")
        fun walk(p: Path) {
            if (SystemFileSystem.metadataOrNull(p)?.isDirectory == true) SystemFileSystem.list(p).forEach(::walk)
            else assertFalse(AtomicFile.readOrNull(p)!!.decodeToString().contains("DWENC1"), "$p holds ciphertext")
        }
        walk(root)
    }

    private val pw = "correct horse"
    private val pw2 = "battery staple"

    @Test
    fun secondDeviceStopsUntilPasswordEntered() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        assertEquals(ProtectionResult.OK, a.protection.enable(remote, pw))
        assertEquals(ProtectionState.ON, a.protection.state(remote))
        a.sync()
        assertAllEncrypted()

        val before = remote.calls.size
        val r = b.sync()
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), r.problems)
        assertTrue(newPuts(before).isEmpty(), newPuts(before).toString())
        assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state(remote))

        assertEquals(ProtectionResult.WRONG_PASSWORD, b.protection.enterPassword(remote, "wrong password"))
        assertNull(b.secret.value)
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw))
        assertEquals(StoredProtection(pw, marker().generation), b.secret.value)
        val r2 = b.sync()
        assertTrue(r2.problems.isEmpty(), r2.problems.toString())
        a.sync()
        assertHasAll(a, a, b)
        assertHasAll(b, a, b)
        assertAllEncrypted()
    }

    @Test
    fun simultaneousEnableWithDifferentPasswords() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        a.sync(); b.sync()

        assertEquals(ProtectionResult.OK, a.protection.enable(remote, pw))
        assertEquals(ProtectionResult.CONFLICT, b.protection.enable(remote, pw2))
        assertNull(b.secret.value)
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw))
        b.sync()
        a.sync()
        assertAllEncrypted()
        assertHasAll(a, a, b)
        assertHasAll(b, a, b)
    }

    /** Lets [before] run between B's read of the marker and its put. */
    private class RaceOnMarker(val inner: FakeRemoteFs, var before: (suspend () -> Unit)?) : RemoteFs by inner {
        override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
            if (path == Markers.PATH) before?.let { before = null; it() }
            return inner.put(path, bytes, ifMatch)
        }
    }

    @Test
    fun enableRaceTakesTheWinnersMarker() = runTest {
        val a = Node("A")
        val b = Node("B")
        val samePassword = RaceOnMarker(remote) { assertEquals(ProtectionResult.OK, a.protection.enable(remote, pw)) }
        assertEquals(ProtectionResult.OK, b.protection.enable(samePassword, pw))
        assertEquals(a.secret.value, b.secret.value)
        b.sync()
        assertAllEncrypted()
    }

    @Test
    fun enableRaceWithAnotherPasswordConflicts() = runTest {
        val c = Node("C")
        val other = Node("D")
        val race = RaceOnMarker(remote) { assertEquals(ProtectionResult.OK, other.protection.reset(remote, pw2)) }
        assertEquals(ProtectionResult.CONFLICT, c.protection.enable(race, pw))
        assertNull(c.secret.value)
    }

    @Test
    fun resetWhileOtherDeviceOffline() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        b.sync()
        b.append("2026-11-24T10:00:00Z")   // not synced yet
        b.append("2026-11-25T10:00:00Z")

        assertEquals(ProtectionResult.OK, a.protection.reset(remote, pw2))
        a.sync()
        val before = remote.calls.size
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
        assertTrue(newPuts(before).isEmpty())

        assertEquals(ProtectionResult.WRONG_PASSWORD, b.protection.enterPassword(remote, pw))
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw2))
        b.sync()
        a.sync()
        assertEquals(2, ownEvents(b).size)
        assertHasAll(a, a, b)
        assertAllEncrypted()
        assertNull(SyncStateStore(a.device.dir.path).load().rewriteFor)
    }

    @Test
    fun changeKeepsEverythingReadable() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.sync()
        val oldMarker = marker()
        val oldGeneration = oldMarker.generation

        assertEquals(ProtectionResult.WRONG_PASSWORD, a.protection.change(remote, "not the password", pw2))   // warm cache
        assertEquals(ProtectionResult.TOO_SHORT, a.protection.change(remote, pw, "short"))
        assertEquals(ProtectionResult.OK, a.protection.change(remote, pw, pw2))
        val r = a.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())   // B's old-generation files read with the kept key
        assertNull(SyncStateStore(a.device.dir.path).load().rewriteFor)
        assertAllEncrypted()

        // The old key is gone after the rewrite: a file in the old generation is no longer readable.
        val go = assertIs<Guarded.Go>(a.protection.prepare(remote))
        val probe = "${a.events}/probe.jsonl"
        remote.tamper(probe, SyncCipher.encrypt(Markers.unlock(oldMarker, pw.toCharArray())!!, oldGeneration, probe, "{}\n".encodeToByteArray()))
        assertIs<RemoteRead.Unreadable>((go.remote as ProtectedRemoteFs).read(probe))
        remote.files.remove(probe)

        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
        b.append("2026-11-24T11:00:00Z")
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw2))
        assertTrue(b.sync().problems.isEmpty())
        a.sync()
        assertHasAll(a, a, b)
        assertHasAll(b, a, b)
        assertAllEncrypted()
    }

    @Test
    fun twoChangesBeforeSyncKeepEverythingReadable() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.protection.change(remote, pw, pw2)
        assertEquals(ProtectionResult.OK, a.protection.change(remote, pw2, "third password"))
        val r = a.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertHasAll(a, b)
        assertAllEncrypted()
    }

    @Test
    fun forgedOffMarkerStops() = runTest {
        val a = Node("A")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        val stored = a.secret.value
        val forged = marker().copy(enabled = false, generation = "stranger", check = null, offProof = null)
        remote.tamper(Markers.PATH, Markers.encode(forged))

        val before = remote.calls.size
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.MARKER_TAMPERED)), a.sync().problems)
        assertTrue(newPuts(before).isEmpty())
        assertEquals(stored, a.secret.value)
        assertEquals(ProtectionState.TAMPERED, a.protection.state(remote))
        shareFiles().forEach { (path, v) -> assertTrue(SyncCipher.isEncrypted(v.first), path) }

        // An off marker whose proof was made with a key the device does not have.
        val (other, otherKey) = Markers.create(pw2.toCharArray(), cheap)
        remote.tamper(Markers.PATH, Markers.encode(Markers.switchOff(other, otherKey).copy(salt = marker().salt)))
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
        assertEquals(stored, a.secret.value)
    }

    @Test
    fun alteredSaltWithSameGenerationStops() = runTest {
        val a = Node("A")
        a.protection.enable(remote, pw)
        a.sync()
        val other = Markers.create(pw2.toCharArray(), cheap).first
        remote.tamper(Markers.PATH, Markers.encode(other.copy(generation = marker().generation)))
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
        a.restart()
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
    }

    @Test
    fun genuineOffGoesPlain() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.sync()

        assertEquals(ProtectionResult.OK, a.protection.switchOff(remote, pw))
        assertNull(a.secret.value)
        assertEquals(ProtectionState.OFF, a.protection.state(remote))
        assertTrue(a.sync().problems.isEmpty())
        b.append("2026-11-24T12:00:00Z")
        b.confirmOffElsewhere()
        val r = b.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertNull(b.secret.value)
        assertEquals(ProtectionState.OFF, b.protection.state(remote))
        a.sync()
        assertAllPlain()
        assertHasAll(a, a, b)
        assertHasAll(b, a, b)
        noLocalCiphertext(a)
        noLocalCiphertext(b)
    }

    @Test
    fun freshInstanceFollowsGenuineOff() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.protection.switchOff(remote, pw)
        b.restart()
        b.confirmOffElsewhere()
        b.restart()
        assertEquals(ProtectionState.OFF, b.protection.state(remote))
        assertTrue(b.sync().problems.isEmpty())
        assertNull(b.secret.value)
        assertAllPlain()
    }

    @Test
    fun interruptedSwitchOffNeverMixesCiphertextIntoPlaintext() = runTest {
        for (restart in listOf(false, true)) {
            val a = Node("A$restart")
            val b = Node("B$restart")
            for (day in 20..24) b.append("2026-11-${day}T09:00:00Z")
            assertEquals(ProtectionResult.OK, a.protection.reset(remote, pw))
            b.protection.enterPassword(remote, pw)
            b.sync()
            a.sync()
            a.protection.switchOff(remote, pw)

            remote.offlineAfter = remote.calls.size + 8
            assertTrue(a.sync().offline)
            remote.offlineAfter = null
            if (restart) a.restart()
            a.sync()
            b.confirmOffElsewhere()
            b.sync()
            a.sync()
            noLocalCiphertext(a)
            noLocalCiphertext(b)
            assertHasAll(a, b)
            assertAllPlain()
        }
    }

    @Test
    fun switchOffWithWrongPassword() = runTest {
        val a = Node("A")
        a.protection.enable(remote, pw)
        a.sync()
        val before = remote.files.getValue(Markers.PATH)
        assertEquals(ProtectionResult.WRONG_PASSWORD, a.protection.switchOff(remote, "not the password"))   // warm cache
        assertContentEquals(before.first, remote.files.getValue(Markers.PATH).first)
        assertEquals(before.second, remote.files.getValue(Markers.PATH).second)
        assertNotNull(a.secret.value)
        assertEquals(ProtectionState.ON, a.protection.state(remote))
    }

    @Test
    fun brokenMarkerStops() = runTest {
        val a = Node("A", MemorySecret())
        remote.tamper(Markers.PATH, "{".encodeToByteArray())
        assertEquals(ProtectionState.TAMPERED, a.protection.state(remote))
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
        assertEquals(ProtectionResult.CONFLICT, a.protection.enable(remote, pw))
        assertContentEquals("{".encodeToByteArray(), remote.files.getValue(Markers.PATH).first)
        // Reset is the way out.
        assertEquals(ProtectionResult.OK, a.protection.reset(remote, pw))
        assertEquals(ProtectionState.ON, a.protection.state(remote))
    }

    @Test
    fun missingMarkerWithStoredPasswordIsCreatedAgain() = runTest {
        val a = Node("A")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        // A new, empty target folder (or the marker went missing): protection stays on.
        remote.files.clear()
        a.restart()
        assertEquals(ProtectionState.ON, a.protection.state(remote))
        assertFalse(Markers.PATH in remote.files)   // state() writes nothing
        val r = a.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertTrue(marker().enabled)
        assertEquals(marker().generation, a.secret.value!!.generation)
        assertAllEncrypted()
    }

    @Test
    fun noMarkerNoPasswordIsPlain() = runTest {
        val a = Node("A")
        a.append("2026-11-24T08:00:00Z")
        assertEquals(Guarded.Go(remote, null), a.protection.prepare(remote))
        assertEquals(ProtectionState.OFF, a.protection.state(remote))
        a.sync()
        assertAllPlain()
        assertFalse(Markers.PATH in remote.files)
    }

    @Test
    fun enableResults() = runTest {
        val a = Node("A")
        assertEquals(ProtectionResult.TOO_SHORT, a.protection.enable(remote, "1234567"))
        assertFalse(Markers.PATH in remote.files)
        assertEquals(ProtectionResult.OK, a.protection.enable(remote, "12345678"))
        assertEquals(ProtectionResult.ALREADY_ON, a.protection.enable(remote, "12345678"))
        assertEquals(ProtectionResult.TOO_SHORT, a.protection.reset(remote, "short"))
        remote.offlineAfter = remote.calls.size
        assertEquals(ProtectionResult.OFFLINE, a.protection.enable(remote, pw))
        assertEquals(ProtectionResult.OFFLINE, a.protection.change(remote, "12345678", pw))
        assertEquals(ProtectionResult.OFFLINE, a.protection.switchOff(remote, "12345678"))
        assertEquals(ProtectionResult.OFFLINE, a.protection.enterPassword(remote, "12345678"))
        assertEquals(ProtectionResult.OFFLINE, a.protection.reset(remote, pw))
        remote.offlineAfter = null
        assertEquals(StoredProtection("12345678", marker().generation), a.secret.value)
        assertFalse("12345678" in a.secret.value.toString())
    }

    // Fix round 1

    @Test
    fun oldKeysLeaveMemoryWhenTheRewriteIsFinished() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.sync()
        val g1 = marker().generation
        a.protection.change(remote, pw, pw2)
        val g2 = marker().generation
        assertEquals(setOf(g1, g2), a.protection.heldGenerations())
        a.sync()
        assertEquals(setOf(g2), a.protection.heldGenerations())
        b.sync()
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw2))
        b.sync()
        assertEquals(setOf(g2), b.protection.heldGenerations())

        a.protection.switchOff(remote, pw2)
        assertTrue(a.sync().problems.isEmpty())
        assertEquals(emptySet<String>(), a.protection.heldGenerations())
        // A follower drops the old key as well.
        b.confirmOffElsewhere()
        assertTrue(b.sync().problems.isEmpty())
        assertNull(b.secret.value)
        assertEquals(emptySet<String>(), b.protection.heldGenerations())
    }

    @Test
    fun withheldNewerStateNeverGoesPlain() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        // B is offline: A switches off (o1) and on again (g2); B is shown only o1.
        a.protection.switchOff(remote, pw)
        val offG1 = markerBytes()
        a.sync()
        a.protection.enable(remote, pw2)
        a.sync()
        val newest = remote.files.getValue(Markers.PATH)
        remote.tamper(Markers.PATH, offG1)
        b.append("2026-11-24T10:00:00Z")
        for (fresh in listOf(false, true)) {
            if (fresh) b.restart()
            val before = remote.calls.size
            assertEquals(Guarded.Stop(StopReason.OFF_ELSEWHERE), b.protection.prepare(remote))
            assertTrue(b.sync().problems.single() is SyncProblem.Protection)
            assertTrue(newPuts(before).isEmpty(), newPuts(before).toString())
            assertNotNull(b.secret.value)
        }
        // The newer state arrives: B waits for the new password, still nothing readable uploaded.
        remote.tamper(Markers.PATH, newest.first)
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
        assertNoPlainOnShare()
    }

    @Test
    fun seenProtectionThenMarkerDeletedStops() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)

        remote.files.remove(Markers.PATH)
        for (fresh in listOf(false, true)) {
            if (fresh) b.restart()
            val before = remote.calls.size
            assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
            assertTrue(newPuts(before).isEmpty())
            assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state(remote))
        }
        assertFalse(Markers.PATH in remote.files)
    }

    @Test
    fun seenProtectionThenGenuineOffWaitsForThePassword() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.sync()   // sees protection, has no password
        a.protection.switchOff(remote, pw)
        a.sync()

        val before = remote.calls.size
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
        assertTrue(newPuts(before).isEmpty())
        assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state(remote))
        assertEquals(ProtectionResult.WRONG_PASSWORD, b.protection.enterPassword(remote, "not the password"))
        assertEquals(ProtectionResult.OK, b.protection.enterPassword(remote, pw))
        b.confirmOffElsewhere()
        assertNull(b.secret.seen)
        val r = b.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        a.sync()
        assertEquals(ProtectionState.OFF, b.protection.state(remote))
        assertAllPlain()
        assertHasAll(a, a, b)
        assertHasAll(b, a, b)
    }

    @Test
    fun storedPasswordFollowsANewGenerationWithTheSamePassword() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        b.sync()
        // A recreates the marker (e.g. new target folder): new generation, same password.
        remote.files.remove(Markers.PATH)
        a.sync()
        val g2 = marker().generation
        assertEquals(ProtectionState.ON, b.protection.state(remote))
        b.append("2026-11-24T10:00:00Z")
        val r = b.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertEquals(StoredProtection(pw, g2), b.secret.value)
        a.sync()
        assertHasAll(a, b)
        assertAllEncrypted()

        a.protection.change(remote, pw, pw2)
        a.sync()
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)
    }

    @Test
    fun recreateLosesTheRaceToAnotherPassword() = runTest {
        val a = Node("A")
        a.protection.enable(remote, pw)
        a.sync()
        remote.files.remove(Markers.PATH)
        val other = Node("D")
        val race = RaceOnMarker(remote) { assertEquals(ProtectionResult.OK, other.protection.enable(remote, pw2)) }
        assertEquals(Guarded.Stop(StopReason.PASSWORD_NEEDED), a.protection.prepare(race))
        assertEquals(StoredProtection(pw2, marker().generation), other.secret.value)
    }

    // Fix round 2: replays of markers this device already met

    private fun markerBytes() = remote.files.getValue(Markers.PATH).first

    /** B must not upload anything readable: every file under devices/ stays ciphertext. */
    private fun assertNoPlainOnShare() = shareFiles().forEach { (path, v) -> assertTrue(SyncCipher.isEncrypted(v.first), "$path is plaintext") }

    @Test
    fun replayedOlderGenerationsNeverGivePlaintext() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        a.sync()
        // B is away: g1 -> o1 -> g2 -> o2 -> g3, always the same password.
        a.protection.switchOff(remote, pw); a.sync()
        a.protection.enable(remote, pw)
        val enabledG2 = markerBytes()
        a.sync()
        a.protection.switchOff(remote, pw)
        val offG2 = markerBytes()
        a.sync()
        a.protection.enable(remote, pw)
        val g3 = marker().generation
        a.sync()
        b.append("2026-11-24T10:00:00Z")
        assertTrue(b.sync().problems.isEmpty())   // adopts g3: the stored password fits
        assertEquals(g3, b.secret.value!!.generation)
        assertNoPlainOnShare()

        // Replay g2: at worst re-encrypted under the same password.
        remote.tamper(Markers.PATH, enabledG2)
        b.append("2026-11-24T11:00:00Z")
        b.sync()
        assertNoPlainOnShare()
        // Replay o2: genuine for g2, but no marker switches a device to plaintext by itself.
        remote.tamper(Markers.PATH, offG2)
        b.append("2026-11-24T12:00:00Z")
        val before = remote.calls.size
        assertEquals(Guarded.Stop(StopReason.OFF_ELSEWHERE), b.protection.prepare(remote))
        assertTrue(b.sync().problems.single() is SyncProblem.Protection)
        assertTrue(newPuts(before).isEmpty())
        assertNotNull(b.secret.value)
        assertNoPlainOnShare()
    }

    @Test
    fun forgedMarkerDoesNotLockOutOnceTheGenuineOneIsBack() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        b.sync()
        val genuine = markerBytes()
        val forged = Markers.create(pw2.toCharArray(), cheap).first
        remote.tamper(Markers.PATH, Markers.encode(forged))
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), b.sync().problems)

        remote.tamper(Markers.PATH, genuine)
        for (fresh in listOf(false, true)) {
            if (fresh) b.restart()
            b.append("2026-11-24T1${if (fresh) 1 else 0}:00:00Z")
            val r = b.sync()
            assertTrue(r.problems.isEmpty(), r.problems.toString())
            assertEquals(ProtectionState.ON, b.protection.state(remote))
        }
        assertAllEncrypted()
    }

    @Test
    fun switchOffAndChangeNeedTheCurrentGeneration() = runTest {
        val a = Node("A")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        val enabledG1 = markerBytes()
        a.sync()
        a.protection.change(remote, pw, pw)   // g2, same password
        a.sync()
        // An older marker is put back: it unlocks with the password, but it is not this device's generation.
        remote.tamper(Markers.PATH, enabledG1)
        val etag = remote.files.getValue(Markers.PATH).second
        assertEquals(ProtectionResult.CONFLICT, a.protection.switchOff(remote, pw))
        assertEquals(ProtectionResult.CONFLICT, a.protection.change(remote, pw, pw2))
        assertEquals(etag, remote.files.getValue(Markers.PATH).second)
        assertNotNull(a.secret.value)
        // Without a password on this device there is nothing to switch off either.
        val c = Node("C")
        assertEquals(ProtectionResult.CONFLICT, c.protection.switchOff(remote, pw))
    }

    // Carried from the Task 4 review

    @Test
    fun tamperedMarkerDoesNotBlockTheGenuineOne() = runTest {
        val a = Node("A")
        a.protection.enable(remote, pw)
        a.sync()
        val genuine = markerBytes()
        a.restart()
        remote.tamper(Markers.PATH, Markers.encode(marker().copy(kdf = cheap.copy(iterations = 2))))   // same generation and salt
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), a.protection.prepare(remote))
        remote.tamper(Markers.PATH, genuine)
        assertIs<Guarded.Go>(a.protection.prepare(remote))
    }

    @Test
    fun tamperedOffMarkerDoesNotBlockTheGenuineOne() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        a.protection.switchOff(remote, pw)
        val genuine = markerBytes()
        b.restart()
        remote.tamper(Markers.PATH, Markers.encode(marker().copy(offProof = "AAAA")))   // same generation and salt
        assertEquals(Guarded.Stop(StopReason.MARKER_TAMPERED), b.protection.prepare(remote))
        remote.tamper(Markers.PATH, genuine)
        assertEquals(Guarded.Stop(StopReason.OFF_ELSEWHERE), b.protection.prepare(remote))
    }

    @Test
    fun enableAfterOffElsewhereKeepsOldFilesReadable() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        a.protection.switchOff(remote, pw)   // A has not rewritten its files yet
        b.restart()
        assertEquals(ProtectionState.OFF_ELSEWHERE, b.protection.state(remote))
        assertEquals(ProtectionResult.OK, b.protection.enable(remote, pw2))
        val r = b.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertHasAll(b, a)
        assertAllEncrypted()
    }

    @Test
    fun confirmOffRefusals() = runTest {
        val a = Node("A")
        val b = Node("B")
        val c = Node("C")
        a.protection.enable(remote, pw)
        b.protection.enterPassword(remote, pw)
        val stored = b.secret.value
        a.protection.switchOff(remote, pw)
        val off = markerBytes()
        assertEquals(Guarded.Stop(StopReason.OFF_ELSEWHERE), b.protection.prepare(remote))

        assertEquals(ProtectionResult.CONFLICT, c.protection.confirmOff(remote))   // no stored password
        assertNull(c.secret.value)

        remote.tamper(Markers.PATH, Markers.encode(marker().copy(offProof = "AAAA")))
        assertEquals(ProtectionResult.CONFLICT, b.protection.confirmOff(remote))
        assertEquals(stored, b.secret.value)

        remote.tamper(Markers.PATH, off)
        a.protection.enable(remote, pw2)   // enabled again between prompt and confirm
        assertEquals(ProtectionResult.CONFLICT, b.protection.confirmOff(remote))
        assertEquals(stored, b.secret.value)
    }

    @Test
    fun markerCreatesTheMissingShareFolder() = runTest {
        for (action in listOf<suspend (Node) -> ProtectionResult>({ it.protection.enable(remote, pw) }, { it.protection.reset(remote, pw) })) {
            remote.files.clear()
            remote.dirs.clear()
            assertEquals(ProtectionResult.OK, action(Node("A${remote.calls.size}")))
            assertTrue(marker().enabled)
        }
        // Folder changed: the stored password makes prepare create the marker in a folder that does not exist yet.
        val b = Node("B")
        remote.files.clear()
        b.protection.enable(remote, pw)
        remote.files.clear()
        remote.dirs.clear()
        assertIs<Guarded.Go>(b.protection.prepare(remote))
        assertTrue(marker().enabled)
    }

    // Final review: a reset or a restart must not leave share files unreadable for good

    /** Three devices that all joined with [pw] and hold each other's events. */
    private suspend fun trio(): Triple<Node, Node, Node> {
        val a = Node("A")
        val b = Node("B")
        val c = Node("C")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        c.append("2026-11-24T10:00:00Z")
        assertEquals(ProtectionResult.OK, a.protection.enable(remote, pw))
        a.sync()
        b.protection.enterPassword(remote, pw)
        c.protection.enterPassword(remote, pw)
        for (n in listOf(b, c, a, b, c, a)) assertTrue(n.sync().problems.isEmpty())
        return Triple(a, b, c)
    }

    /** A new device joins with [password] and finds every event of [from]; nothing is left in an older form. */
    private suspend fun assertNewDeviceGetsAll(password: String, vararg from: Node) {
        assertAllEncrypted()
        val d = Node("new${devices.size}")
        assertEquals(ProtectionResult.OK, d.protection.enterPassword(remote, password))
        val r = d.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertHasAll(d, *from)
    }

    private suspend fun assertSyncsClean(n: Node) {
        val r = n.sync()
        assertTrue(r.problems.isEmpty(), r.problems.toString())
        assertNull(SyncStateStore(n.device.dir.path).load().rewriteFor)
    }

    @Test
    fun resetRewritesTheFilesOfARetiredDevice() = runTest {
        for (restart in listOf(false, true)) {   // the old key comes from memory, or from the stored password
            remote.files.clear()
            remote.dirs.clear()
            val (a, b, c) = trio()
            if (restart) a.restart()
            assertEquals(ProtectionResult.OK, a.protection.reset(remote, pw2))
            assertSyncsClean(a)
            assertNewDeviceGetsAll(pw2, a, b, c)
        }
    }

    @Test
    fun resetBeforeTheNextSyncKeepsOwnFilesWritable() = runTest {
        val a = Node("A")
        val b = Node("B")
        a.append("2026-11-24T08:00:00Z")
        b.append("2026-11-24T09:00:00Z")
        a.protection.enable(remote, pw)
        a.sync()
        b.protection.enterPassword(remote, pw)
        b.sync()   // B has seen A's files, A has not seen B's
        a.restart()
        assertEquals(ProtectionResult.OK, a.protection.reset(remote, pw2))
        a.append("2026-11-24T18:00:00Z")
        a.sync()
        b.restart()
        b.protection.enterPassword(remote, pw2)
        assertSyncsClean(b)
        assertSyncsClean(a)
        assertNewDeviceGetsAll(pw2, a, b)
    }

    @Test
    fun restartAfterAPasswordChangeRewritesFromTheLocalCopies() = runTest {
        for (uploadRunFirst in listOf(false, true)) {
            remote.files.clear()
            remote.dirs.clear()
            val (a, b, c) = trio()
            assertEquals(ProtectionResult.OK, a.protection.change(remote, pw, pw2))
            if (uploadRunFirst) a.device.syncer.upload()
            a.restart()
            assertSyncsClean(a)
            assertNewDeviceGetsAll(pw2, a, b, c)
        }
    }

    @Test
    fun whatWasDownloadedStaysKnownOverSeveralGenerations() = runTest {
        val (a, b, c) = trio()
        a.protection.change(remote, pw, pw2)
        a.device.syncer.upload()
        a.restart()
        a.protection.change(remote, pw2, "third password")
        a.device.syncer.upload()
        a.restart()
        assertSyncsClean(a)
        assertNewDeviceGetsAll("third password", a, b, c)
    }

    @Test
    fun lostMarkerAndRestartRewritesFromTheLocalCopies() = runTest {
        val (a, b, c) = trio()
        remote.files.remove(Markers.PATH)
        a.restart()
        assertSyncsClean(a)
        assertNewDeviceGetsAll(pw, a, b, c)
    }

    @Test
    fun versionNewerThanTheDownloadedOneIsNeverOverwritten() = runTest {
        val (a, _, c) = trio()
        c.append("2026-11-24T12:00:00Z")
        c.sync()   // A has not downloaded this version
        val path = remote.files.keys.single { it.startsWith("${c.events}/") }
        val newer = remote.files.getValue(path).first
        a.protection.change(remote, pw, pw2)
        a.restart()
        val r = a.sync()
        assertTrue(SyncProblem.NotRewritten(path) in r.problems, r.problems.toString())
        assertContentEquals(newer, remote.files.getValue(path).first)
        val known = SyncStateStore(a.device.dir.path).load().baseline[path]
        assertNotNull(known)
        assertTrue(known != remote.files.getValue(path).second)
    }

    /** The accepted limit: another device changed the password, this one never knew it and resets. */
    @Test
    fun resetAfterAnUnknownChangeKeepsUnreadableFilesUntilAHolderJoins() = runTest {
        val (a, b, c) = trio()
        b.protection.change(remote, pw, pw2)
        b.sync()
        val own = remote.files.keys.single { it.startsWith("${a.events}/") }
        val bytes = remote.files.getValue(own).first
        a.protection.reset(remote, "third password")
        a.append("2026-11-24T18:00:00Z")
        val r = a.sync()
        assertTrue(SyncProblem.NotRewritten(own) in r.problems, r.problems.toString())
        assertContentEquals(bytes, remote.files.getValue(own).first)
        // B wrote exactly these versions, so it may replace them.
        b.restart()
        b.protection.enterPassword(remote, "third password")
        assertSyncsClean(b)
        assertSyncsClean(a)
        assertNewDeviceGetsAll("third password", a, b, c)
    }

    @Test
    fun etagsRecordedWithoutProtectionAreNotTrustedNorTakenToAnotherTarget() = runTest {
        val a = Node("A")
        val b = Node("B")
        b.append("2026-11-24T09:00:00Z")
        b.sync()
        a.sync()   // as 1.4.x: nothing proves what was merged
        a.protection.enable(remote, pw)
        a.sync()
        val store = SyncStateStore(a.device.dir.path)
        assertTrue(store.load().baseline.isEmpty())
        a.protection.change(remote, pw, pw2)
        a.sync()
        assertFalse(store.load().baseline.isEmpty())
        store.startMove("elsewhere")
        assertTrue(store.load().baseline.isEmpty())
    }
}
