package de.daywork.app.state

import de.daywork.app.FakeRemoteFs
import de.daywork.app.Fixture
import de.daywork.app.MemorySecretStore
import de.daywork.app.TEST_CREDS
import de.daywork.app.TempDir
import de.daywork.core.sync.SyncProblem
import de.daywork.core.sync.crypto.ProtectionResult
import de.daywork.core.sync.crypto.ProtectionState
import de.daywork.core.sync.crypto.SyncCipher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private const val PW = "correct horse"

class ProtectionStateTest {
    private val remote = FakeRemoteFs()

    private fun TestScope.node(id: String = "A_0001", secrets: MemorySecretStore = MemorySecretStore(), dir: TempDir = TempDir()): Fixture {
        secrets.stored = secrets.stored ?: TEST_CREDS
        return Fixture(this, remote, secrets, deviceId = id, dir = dir).also { runCurrent() }
    }

    private val Fixture.protection get() = state.ui.value.protection

    private fun TestScope.act(f: Fixture, action: AppState.() -> Unit) {
        f.state.action()
        runCurrent()
    }

    private suspend fun TestScope.sync(f: Fixture) {
        f.state.syncAndWait()
        runCurrent()
    }

    private fun shareFiles() = remote.files.filterKeys { it.startsWith("devices/") }

    private fun devicePuts(since: Int) = remote.calls.drop(since).filter { it.startsWith("PUT devices") }

    @Test
    fun enableShowsOn() = runTest {
        val a = node()
        assertEquals(ProtectionUi(ProtectionState.OFF, emptyList(), null, false), a.protection)
        assertNull(a.state.protectionPassword())
        act(a) { enableProtection("short") }
        assertEquals(ProtectionResult.TOO_SHORT, a.protection.lastResult)
        assertEquals(ProtectionState.OFF, a.protection.state)
        act(a) { enableProtection(PW) }
        assertEquals(ProtectionUi(ProtectionState.ON, emptyList(), ProtectionResult.OK, false), a.protection)
        assertEquals(PW, a.state.protectionPassword())
        assertTrue(shareFiles().isNotEmpty())   // the action synced
        shareFiles().forEach { (path, v) -> assertTrue(SyncCipher.isEncrypted(v.first), path) }
    }

    @Test
    fun passwordNeededAfterOtherDeviceEnabled() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val before = remote.calls.size
        val b = node("B_0001")
        sync(b)
        assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state)
        assertTrue(devicePuts(before).none { "B_0001" in it })
        act(b) { enterProtectionPassword("wrong password") }
        assertEquals(ProtectionResult.WRONG_PASSWORD, b.protection.lastResult)
        assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state)
        act(b) { enterProtectionPassword(PW) }
        assertEquals(ProtectionState.ON, b.protection.state)
        assertTrue(shareFiles().keys.any { "B_0001" in it })
    }

    @Test
    fun widgetAndTrayShowABlockedSync() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val b = node("B_0001")
        sync(b)
        assertEquals("Passwort nötig", b.state.status.value.protectionProblem)
        assertTrue(b.state.status.value.tooltip.startsWith("⚠ Passwort nötig · "), b.state.status.value.tooltip)
        act(b) { enterProtectionPassword(PW) }
        assertNull(b.state.status.value.protectionProblem)
        // The action synced again: no stale "password needed" in the sync status.
        assertTrue(b.state.ui.value.sync.status!!.problems.none { it is SyncProblem.Protection })
    }

    @Test
    fun actionsReturnTheirResult() = runTest {
        val a = node()
        val short = a.state.enableProtection("short")
        runCurrent()
        assertEquals(ProtectionResult.TOO_SHORT, short.await())
    }

    @Test
    fun changeAndReset() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        act(a) { changeProtection("not the password", "battery staple") }
        assertEquals(ProtectionResult.WRONG_PASSWORD, a.protection.lastResult)
        act(a) { changeProtection(PW, "battery staple") }
        assertEquals(ProtectionResult.OK, a.protection.lastResult)
        assertEquals("battery staple", a.state.protectionPassword())
        act(a) { resetProtection("third password") }
        assertEquals("third password", a.state.protectionPassword())
        act(a) { switchOffProtection("third password") }
        assertEquals(ProtectionState.OFF, a.protection.state)
        assertNull(a.state.protectionPassword())
        shareFiles().forEach { (path, v) -> assertFalse(SyncCipher.isEncrypted(v.first), path) }
    }

    @Test
    fun targetChangeKeepsPassword() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        act(a) { saveCredentials(TEST_CREDS.copy(baseUrl = "https://other.example.org/dav/")) }
        assertEquals(ProtectionState.ON, a.protection.state)
        assertEquals(PW, a.state.protectionPassword())
        // A new, empty folder: protection stays on and the marker is created there.
        remote.files.clear()
        remote.dirs.clear()
        act(a) { updateSettings { it.copy(syncFolder = "Elsewhere") } }
        sync(a)
        assertEquals(ProtectionState.ON, a.protection.state)
        assertEquals(PW, a.secrets.protection?.password)
        assertTrue("encryption.json" in remote.files)
        shareFiles().forEach { (path, v) -> assertTrue(SyncCipher.isEncrypted(v.first), path) }
    }

    @Test
    fun clearCredentialsDropsPassword() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        act(a) { clearCredentials() }
        assertNull(a.secrets.protection)
        assertNull(a.state.protectionPassword())
        assertEquals(ProtectionState.OFF, a.protection.state)
        // The seen generation is forgotten too: a share without protection is used as before.
        remote.files.clear()
        act(a) { saveCredentials(TEST_CREDS) }
        sync(a)
        assertEquals(ProtectionState.OFF, a.protection.state)
        assertFalse("encryption.json" in remote.files)
        assertTrue(shareFiles().isNotEmpty())
    }

    @Test
    fun lostPasswordSlotNeverGoesPlain() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val other = node("B_0001")
        act(other) { enterProtectionPassword(PW) }
        // The slot cannot be read after a restart.
        a.secrets.protection = null
        val again = node(secrets = a.secrets, dir = a.dir)
        assertEquals(ProtectionState.PASSWORD_NEEDED, again.protection.state)

        act(other) { switchOffProtection(PW) }
        for (markerMissing in listOf(false, true)) {
            if (markerMissing) remote.files.remove("encryption.json")
            val before = remote.calls.size
            sync(again)
            assertEquals(ProtectionState.PASSWORD_NEEDED, again.protection.state, "marker missing: $markerMissing")
            assertTrue(devicePuts(before).isEmpty(), devicePuts(before).toString())
        }
        assertNull(again.secrets.protection)
    }

    @Test
    fun typingThePasswordRepairsALostSlot() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val b = node("B_0001")
        act(b) { enterProtectionPassword(PW) }
        b.secrets.protection = null
        val again = node("B_0001", b.secrets, b.dir)
        act(again) { enterProtectionPassword(PW) }
        assertEquals(ProtectionState.ON, again.protection.state)
        assertEquals(PW, again.secrets.protection?.password)

        act(a) { switchOffProtection(PW) }
        again.secrets.protection = null
        val third = node("B_0001", again.secrets, again.dir)
        val before = remote.calls.size
        act(third) { enterProtectionPassword(PW) }
        assertEquals(ProtectionState.OFF_ELSEWHERE, third.protection.state)
        assertEquals(PW, third.secrets.protection?.password)
        assertTrue(devicePuts(before).none { "B_0001" in it }, devicePuts(before).toString())
    }

    /** On Linux every lookup starts a process: a device that never had protection asks only once. */
    @Test
    fun noProtectionIsLookedUpOnce() = runTest {
        val a = node()
        sync(a)
        act(a) { start(null) }
        sync(a)
        assertEquals(1, a.secrets.protectionLookups)
    }

    @Test
    fun aKeyringThatOpensLaterIsAskedAgain() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val kept = a.secrets.protection
        a.secrets.protection = null   // keyring still locked at autostart
        val again = node(secrets = a.secrets, dir = a.dir)
        assertEquals(ProtectionState.PASSWORD_NEEDED, again.protection.state)
        a.secrets.protection = kept
        sync(again)
        assertEquals(ProtectionState.ON, again.protection.state)
        assertEquals(PW, again.state.protectionPassword())
    }

    @Test
    fun offElsewhereWaitsForConfirmation() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val b = node("B_0001")
        act(b) { enterProtectionPassword(PW) }
        act(a) { switchOffProtection(PW) }
        val before = remote.calls.size
        sync(b)   // as the background worker does
        assertEquals(ProtectionState.OFF_ELSEWHERE, b.protection.state)
        assertTrue(devicePuts(before).isEmpty(), devicePuts(before).toString())
        assertNotNull(b.secrets.protection)
        act(b) { confirmOffProtection() }
        assertEquals(ProtectionUi(ProtectionState.OFF, emptyList(), ProtectionResult.OK, false), b.protection)
        assertNull(b.secrets.protection)
    }

    @Test
    fun plainDevicesAreNamed() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        remote.mkdirs("devices/Old_0001/events")
        remote.tamper("devices/Old_0001/device.json", """{"id":"Old_0001","name":"Old PC","platform":"linux","appVersion":"1.4.2"}""".encodeToByteArray())
        sync(a)
        assertEquals(listOf("Old PC"), a.protection.plainDevices)
    }

    @Test
    fun failuresAreReportedNotThrown() = runTest {
        val a = node()
        a.secrets.failSave = true
        act(a) { enableProtection(PW) }
        assertEquals(UserMessage.WRITE_FAILED, a.state.ui.value.message)
        assertFalse(a.protection.busy)
        a.secrets.failSave = false
        remote.failWith = de.daywork.core.sync.RemoteException("authentication failed (401)", offline = false, status = 401)
        act(a) { enterProtectionPassword(PW) }
        assertEquals(UserMessage.PROTECTION_FAILED, a.state.ui.value.message)
        assertFalse(a.protection.busy)
        remote.failWith = de.daywork.core.sync.RemoteException("offline", offline = true)
        act(a) { enterProtectionPassword(PW) }
        assertEquals(ProtectionResult.OFFLINE, a.protection.lastResult)
    }

    /** The pre-sync of an action gives up after 4 s: the status it leaves comes from no run, or an older one. */
    @Test
    fun aCancelledPreSyncKeepsPasswordNeeded() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        a.secrets.protection = null
        remote.delayMillis = 10_000
        val again = node(secrets = a.secrets, dir = a.dir)
        act(again) { start(null) }
        advanceTimeBy(5_000)
        runCurrent()
        assertNotNull(again.state.ui.value.running)
        assertEquals(ProtectionState.PASSWORD_NEEDED, again.protection.state)
    }

    @Test
    fun anOldStopIsNotReplayedAfterThePasswordWasAccepted() = runTest {
        val a = node()
        act(a) { enableProtection(PW) }
        val b = node("B_0001")
        sync(b)
        assertEquals(ProtectionState.PASSWORD_NEEDED, b.protection.state)
        remote.delayMillis = 10_000
        act(b) { enterProtectionPassword(PW) }
        advanceTimeBy(20_001)   // the action is done, the sync it started is not
        runCurrent()
        assertEquals(ProtectionState.ON, b.protection.state)
        act(b) { start(null) }
        advanceTimeBy(5_000)
        runCurrent()
        assertNotNull(b.state.ui.value.running)
        assertEquals(ProtectionState.ON, b.protection.state)
    }

    @Test
    fun aSeenFileThatCannotBeDeletedIsReported() = runTest {
        val a = node()
        java.io.File(a.dir.path.toString(), "protection-seen/stuck").mkdirs()
        act(a) { clearCredentials() }
        assertNotNull(a.state.ui.value.sync.secretProblem)
        assertFalse(a.state.ui.value.sync.configured)
    }

    @Test
    fun aLaterSuccessClearsTheSaveProblem() = runTest {
        val a = node()
        a.secrets.failSave = true
        act(a) { enableProtection(PW) }
        assertNotNull(a.state.ui.value.sync.secretProblem)
        a.secrets.failSave = false
        act(a) { enterProtectionPassword(PW) }
        assertEquals(ProtectionResult.OK, a.protection.lastResult)
        assertNull(a.state.ui.value.sync.secretProblem)
    }
}
