package de.daywork.app.state

import de.daywork.app.Fixture
import de.daywork.app.MemorySecretStore
import de.daywork.app.TEST_CREDS
import de.daywork.core.model.Place
import de.daywork.core.store.AtomicFile
import de.daywork.core.sync.RemoteException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class AppStateTest {
    /** The settings screen without a new password. */
    private fun storedPassword(url: String, user: String): (de.daywork.app.settings.SyncCredentials?) -> de.daywork.app.settings.SyncCredentials? =
        { stored -> (stored as? de.daywork.app.settings.SyncCredentials.WebDav)?.copy(baseUrl = url, user = user) }

    private fun t(s: String) = Instant.parse(s)

    private fun TestScope.settle() { runCurrent(); advanceTimeBy(1); runCurrent() }

    @Test
    fun startStopUpdatesToday() = runTest {
        val f = Fixture(this)
        f.state.start(Place.OFFICE); settle()
        assertNotNull(f.state.ui.value.running)
        f.clock.now = t("2026-11-24T11:00:00Z")
        f.state.stop(); settle()
        assertEquals(240, f.state.ui.value.today.workMinutes)
        assertNull(f.state.ui.value.running)
        assertEquals(Place.OFFICE, f.state.ui.value.settings.lastPlace)
    }

    @Test
    fun stopTimeIsTapTimeEvenIfSyncIsSlow() = runTest {
        val f = Fixture(this)
        f.state.start(Place.HOME); settle()
        f.secrets.save(TEST_CREDS); f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.delayMillis = 10_000
        f.clock.now = t("2026-11-24T11:00:00Z")
        f.state.stop()
        runCurrent()
        f.clock.now = t("2026-11-24T11:05:00Z")   // pre-sync takes minutes (10 s per call)
        advanceTimeBy(30 * 60_000); runCurrent()
        val section = f.state.ui.value.projection.sections.single()
        assertEquals(t("2026-11-24T11:00:00Z"), section.end)
    }

    @Test
    fun doubleTapStartCreatesOneSection() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.delayMillis = 2_000
        f.state.start(Place.OFFICE)
        f.state.start(Place.OFFICE)
        runCurrent()
        assertTrue(f.state.ui.value.pending)
        f.state.start(Place.OFFICE)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        assertFalse(f.state.ui.value.pending)
    }

    @Test
    fun actionWorksWithoutSyncConfigured() = runTest {
        val f = Fixture(this)
        f.state.start(null); settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        assertFalse(f.state.ui.value.sync.configured)
        assertEquals(0, f.remoteBuilt)
    }

    @Test
    fun actionWorksWhenOffline() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.failWith = RemoteException("down", offline = true)
        f.state.start(Place.OFFICE); settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        assertEquals(true, f.state.ui.value.sync.status?.offline)
    }

    @Test
    fun syncOnActionOffDoesNotTouchRemote() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.updateSettings { it.copy(syncOnAction = false) }; settle()
        val before = f.remote.calls.size
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-24T09:00:00Z")
        f.state.stop(); settle()
        assertEquals(before, f.remote.calls.size)
    }

    @Test
    fun actionWithSyncUploads() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.start(Place.OFFICE); settle()
        assertTrue(f.remote.files.keys.any { it.startsWith("devices/Test-PC_0001/events/") })
        assertNotNull(f.state.ui.value.sync.status?.lastSuccess)
    }

    @Test
    fun invalidCorrectionShowsMessageAndWritesNothing() = runTest {
        val f = Fixture(this)
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-24T09:00:00Z")
        f.state.stop(); settle()
        val s = f.state.ui.value.projection.sections.single()
        f.state.correct(s.id, start = null, end = t("2026-11-24T06:00:00Z"), place = null, clearPlace = false); settle()
        assertEquals(UserMessage.END_BEFORE_START, f.state.ui.value.message)
        assertEquals(s, f.state.ui.value.projection.sections.single())
        f.state.dismissMessage(); settle()
        assertNull(f.state.ui.value.message)
    }

    @Test
    fun addPastInFutureIsRejected() = runTest {
        val f = Fixture(this)
        f.state.addPast(t("2026-11-24T06:00:00Z"), t("2026-11-24T09:00:00Z"), null); settle()
        assertEquals(UserMessage.END_IN_FUTURE, f.state.ui.value.message)
        assertTrue(f.state.ui.value.projection.sections.isEmpty())
    }

    @Test
    fun midnightRollsTodayOver() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T21:00:00Z")   // 22:00 local
        f.state.start(Place.HOME); settle()
        f.clock.now = t("2026-11-24T23:30:00Z")   // 00:30 local, next day
        f.state.tick(); settle()
        val ui = f.state.ui.value
        assertEquals(LocalDate.parse("2026-11-25"), ui.today.date)
        assertEquals(30, ui.today.workMinutes)
        assertNull(ui.forgottenStop)
        f.state.onResume(); settle()
        assertEquals(t("2026-11-24T21:00:00Z"), f.state.ui.value.forgottenStop)
        f.state.keepRunning(); settle()
        assertNull(f.state.ui.value.forgottenStop)
    }

    @Test
    fun finishForgottenEndsSection() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T15:30:00Z")
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-25T07:00:00Z")
        f.state.onResume(); settle()
        assertNotNull(f.state.ui.value.forgottenStop)
        f.state.finishForgotten(t("2026-11-24T16:30:00Z")); settle()
        assertNull(f.state.ui.value.running)
        assertNull(f.state.ui.value.forgottenStop)
    }

    @Test
    fun lateReminderBannerCanBeDismissedForThisSection() = runTest {
        val f = Fixture(this)
        f.clock.now = t("2026-11-24T17:00:00Z")
        f.state.start(Place.OFFICE); settle()
        f.clock.now = t("2026-11-24T21:05:00Z")   // 22:05 local
        f.state.tick(); settle()
        assertNotNull(f.state.ui.value.banner)
        f.state.dismissBanner(); settle()
        f.state.tick(); settle()
        assertNull(f.state.ui.value.banner)
    }

    @Test
    fun zoneChangeRebuildsCore() = runTest {
        val f = Fixture(this)
        f.state.updateSettings { it.copy(zoneId = "America/New_York") }; settle()
        assertEquals("America/New_York", f.state.ui.value.zone.id)
    }

    @Test
    fun credentialsSavedOnlyInSecretStore() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.start(Place.OFFICE); settle()
        assertEquals(TEST_CREDS, f.secrets.stored)
        assertTrue(f.state.ui.value.sync.configured)
        fun scan(p: Path) {
            if (SystemFileSystem.metadataOrNull(p)?.isDirectory == true) SystemFileSystem.list(p).forEach { scan(it) }
            else assertFalse("pw-Test-4711" in AtomicFile.readOrNull(p)!!.decodeToString(), "password in $p")
        }
        scan(f.dir.path)
    }

    @Test
    fun clearCredentialsStopsSync() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.clearCredentials(); settle()
        assertFalse(f.state.ui.value.sync.configured)
        assertNull(f.secrets.stored)
    }

    @Test
    fun secretStoreUnavailableKeepsAppLocal() = runTest {
        val f = Fixture(this, secrets = MemorySecretStore(unavailable = "Schlüsselbund gesperrt"))
        assertFalse(f.state.ui.value.sync.configured)
        assertEquals("Schlüsselbund gesperrt", f.state.ui.value.sync.secretProblem)
        f.state.start(Place.OFFICE); settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
    }

    @Test
    fun syncNowBringsOtherDevicesEvents() = runTest {
        val f = Fixture(this)
        val other = Fixture(this, remote = f.remote, clock = f.clock, deviceId = "Phone_0002")
        f.state.saveCredentials(TEST_CREDS); other.state.saveCredentials(TEST_CREDS); settle()
        other.state.start(Place.HOME); settle()
        assertNull(f.state.ui.value.running)
        f.state.syncNow(); settle()
        assertNotNull(f.state.ui.value.running)
    }

    @Test
    fun scheduledSyncRunsAfterInterval() = runTest {
        val f = Fixture(this)
        val other = Fixture(this, remote = f.remote, clock = f.clock, deviceId = "Phone_0002")
        f.state.saveCredentials(TEST_CREDS); other.state.saveCredentials(TEST_CREDS); settle()
        other.state.start(Place.HOME); settle()
        assertNull(f.state.ui.value.running)
        advanceTimeBy(31 * 60_000L); runCurrent()
        assertNotNull(f.state.ui.value.running)
    }

    @Test
    fun updateTargetKeepsStoredPassword() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.saveSyncTarget(storedPassword("https://cloud.example.org/remote.php/dav/files/bea/", "bea")); settle()
        assertEquals(de.daywork.app.settings.SyncCredentials.WebDav("https://cloud.example.org/remote.php/dav/files/bea/", "bea", TEST_CREDS.appPassword), f.secrets.stored)
        assertEquals("bea", (f.state.ui.value.sync.saved as? de.daywork.app.settings.SyncCredentials.WebDav)?.user)
    }

    @Test
    fun saveTargetWithoutAnyPasswordIsRejected() = runTest {
        val f = Fixture(this)
        f.state.saveSyncTarget(storedPassword("https://x/", "u")); settle()
        assertNull(f.secrets.stored)
        assertEquals(UserMessage.INVALID_INPUT, f.state.ui.value.message)
    }

    @Test
    fun testConnectionUsesStoredPasswordWhenNoneGiven() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        assertEquals(de.daywork.core.sync.ConnectionResult.OK, f.state.testConnection(storedPassword(TEST_CREDS.baseUrl, TEST_CREDS.user)))
        assertEquals(de.daywork.core.sync.ConnectionResult.ERROR, Fixture(this).state.testConnection(storedPassword("https://x/", "u")))
    }

    @Test
    fun firstSyncAtStartIsNotLost() {
        // A dispatcher that runs everything at once: the scheduler's first sync happens while the constructor still
        // runs, as on Dispatchers.Default in production (review finding 1).
        val immediate = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) = block.run()
        }
        val dir = de.daywork.app.TempDir()
        val remote = de.daywork.app.FakeRemoteFs()
        val secrets = MemorySecretStore().also { it.stored = TEST_CREDS }
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + immediate)
        try {
            val state = AppState(
                dir.path, de.daywork.core.store.DeviceInfo(de.daywork.core.model.DeviceId("Test-PC_0001"), "Test-PC", "linux", "0.1.0"),
                de.daywork.app.settings.SettingsStore(dir.path), secrets, de.daywork.app.FakeClock(), scope,
                remoteFactory = { _, _ -> remote }, dispatcher = immediate,
            )
            assertFalse(state.ui.value.sync.running)
            assertNotNull(state.ui.value.sync.status?.lastSuccess)
        } finally {
            scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
            dir.delete()
        }
    }

    @Test
    fun zoneChangeDuringPendingActionKeepsSequenceUnique() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.delayMillis = 5_000
        f.state.start(Place.OFFICE)
        runCurrent()
        f.state.updateSettings { it.copy(zoneId = "Europe/London") }
        advanceTimeBy(10 * 60_000L); runCurrent()
        f.remote.delayMillis = 0
        f.clock.now = t("2026-11-24T09:00:00Z")
        f.state.stop(); settle()
        val events = de.daywork.core.store.FileEventStore(f.dir.path, f.device.id, kotlinx.datetime.TimeZone.UTC).load().events
            .filter { it.device == f.device.id }
        assertEquals(2, events.size)
        assertEquals(events.size, events.map { it.seq }.toSet().size)
        assertNull(f.state.ui.value.running)
    }

    @Test
    fun buttonIsFreeBeforeUploadFinishes() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.delayMillis = 1_000
        val putsBefore = f.remote.calls.count { it.startsWith("PUT") && "events" in it }
        f.state.start(Place.OFFICE)
        runCurrent()
        while (f.state.ui.value.running == null) advanceTimeBy(100)
        assertNotNull(f.state.ui.value.running)
        assertFalse(f.state.ui.value.pending)
        assertEquals(putsBefore, f.remote.calls.count { it.startsWith("PUT") && "events" in it })   // upload still running
        advanceTimeBy(10_000); runCurrent()
        assertTrue(f.remote.calls.count { it.startsWith("PUT") && "events" in it } > putsBefore)
    }

    @Test
    fun actionDeferredCompletesBeforeUpload() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.remote.delayMillis = 1_000
        val puts = { f.remote.calls.count { it.startsWith("PUT") && "events" in it } }
        val before = puts()
        val done = f.state.start(Place.OFFICE)
        while (!done.isCompleted) advanceTimeBy(100)
        assertNotNull(f.state.ui.value.running)
        assertEquals(before, puts())
        advanceTimeBy(10_000); runCurrent()
        assertTrue(puts() > before)
    }

    @Test
    fun staleStartAndStopAreIdempotent() = runTest {
        val f = Fixture(this)
        val other = Fixture(this, remote = f.remote, clock = f.clock, deviceId = "Phone_0002")
        f.state.saveCredentials(TEST_CREDS); other.state.saveCredentials(TEST_CREDS); settle()
        other.state.start(Place.HOME); settle()
        f.state.start(Place.OFFICE).await()   // stale widget: started elsewhere already
        settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        f.clock.now = t("2026-11-24T09:00:00Z")
        f.state.stop().await(); f.state.stop().await(); settle()
        val stops = de.daywork.core.store.FileEventStore(f.dir.path, f.device.id, kotlinx.datetime.TimeZone.UTC).load().events
            .count { it.payload is de.daywork.core.event.WorkStopped }
        assertEquals(1, stops)
    }

    @Test
    fun syncAndWaitReturnsAfterSync() = runTest {
        val f = Fixture(this)
        val other = Fixture(this, remote = f.remote, clock = f.clock, deviceId = "Phone_0002")
        f.state.saveCredentials(TEST_CREDS); other.state.saveCredentials(TEST_CREDS); settle()
        other.state.start(Place.HOME); settle()
        f.state.syncAndWait()
        settle()
        assertNotNull(f.state.ui.value.running)
        assertEquals(true, f.state.status.value.running)
    }

    /** Bastian 22.11.2026: after switching the share folder the tablet showed entries of both folders. */
    @Test
    fun changingFolderDropsOtherDevicesCopies() = runTest {
        val f = Fixture(this)
        f.state.createTask("Eigene Aufgabe", LocalDate(2026, 11, 24), null, top = false); settle()
        val other = Path(f.dir.path, "devices", "Laptop_0002", "events")
        SystemFileSystem.createDirectories(other)
        AtomicFile.write(Path(other, "2026-11-24.jsonl"), "x\n".encodeToByteArray())
        f.state.updateSettings { it.copy(syncFolder = "Anderer-Ordner") }; settle()
        assertFalse(SystemFileSystem.exists(Path(f.dir.path, "devices", "Laptop_0002")))
        assertEquals("Anderer-Ordner", f.state.ui.value.settings.syncFolder)
        assertEquals(1, f.state.ui.value.quests.visibleTasks.size)   // own entries untouched
    }

    /** Bastian 22.11.2026: saving sync settings closed the connection of a running sync; it hung until restart. */
    @Test
    fun savingSyncTargetWaitsForRunningSync() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        advanceTimeBy(60_000); runCurrent()
        f.remote.delayMillis = 2_000
        f.state.syncNow(); runCurrent()
        advanceTimeBy(500); runCurrent()          // the sync is in a call now
        f.state.saveSyncTarget(storedPassword(TEST_CREDS.baseUrl, TEST_CREDS.user)); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertFalse(f.remote.closedWhileBusy)
    }

    /** A cancellation that is not ours (closed HTTP client) is a failed sync, not the end of the sync loop. */
    @Test
    fun foreignCancellationDoesNotStopSyncing() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        advanceTimeBy(60_000); runCurrent()
        f.remote.cancelNext = true
        f.state.syncNow(); advanceTimeBy(10_000); runCurrent()
        val before = f.remote.calls.size
        f.state.syncNow(); advanceTimeBy(10_000); runCurrent()
        assertTrue(f.remote.calls.size > before, "sync loop died after a foreign cancellation")
    }

    private fun importTable(vararg rows: String) = de.daywork.core.importer.Csv.read(
        "t.csv", (listOf("Start date,Start time,End date,End time,Duration,Project,Tags,Description") + rows).joinToString("\n").encodeToByteArray(),
    )
    private val importRow = "2024-02-13,08:00:00,2024-02-13,12:00:00,04:00:00,Arbeit,,"

    @Test
    fun importWritesOnceIntoItsOwnFile() = runTest {
        val f = Fixture(this)
        val t = importTable(importRow)
        val m = de.daywork.core.importer.ImportMappings.detect(t, "Europe/Berlin")
        assertEquals(1, f.state.planImport(listOf(t), m, emptyMap()).count(de.daywork.core.importer.Outcome.IMPORT))
        assertEquals(ImportResult.Done(1), f.state.importCsv(listOf(t), m, emptyMap()))
        settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        assertEquals(ImportResult.Done(0), f.state.importCsv(listOf(t), m, emptyMap()))
        settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
        assertEquals(1, f.state.planImport(listOf(t), m, emptyMap()).count(de.daywork.core.importer.Outcome.DUPLICATE))
        val events = Path(f.dir.path, "devices", f.state.ui.value.device.id.value, "events")
        assertEquals(1, SystemFileSystem.list(events).count { it.name.startsWith("import-2026-11-24-") })
    }

    @Test
    fun planIsRebuiltBeforeWriting() = runTest {
        val f = Fixture(this)
        val t = importTable(importRow)
        val m = de.daywork.core.importer.ImportMappings.detect(t, "Europe/Berlin")
        assertEquals(0, f.state.planImport(listOf(t), m, emptyMap()).open)
        // meanwhile (other device, other dialog) the same time was recorded
        f.state.addPast(t("2024-02-13T10:00:00Z"), t("2024-02-13T12:00:00Z"), null); settle()
        assertEquals(ImportResult.Changed(1), f.state.importCsv(listOf(t), m, emptyMap()))
        settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)
    }

    @Test
    fun failedWriteImportsNothing() = runTest {
        val f = Fixture(this)
        val t = importTable(importRow)
        val m = de.daywork.core.importer.ImportMappings.detect(t, "Europe/Berlin")
        val events = Path(f.dir.path, "devices", f.state.ui.value.device.id.value)
        SystemFileSystem.createDirectories(events)
        AtomicFile.write(Path(events, "events"), ByteArray(1))   // a file where the folder belongs
        assertEquals(ImportResult.Failed, f.state.importCsv(listOf(t), m, emptyMap()))
        settle()
        assertEquals(0, f.state.ui.value.projection.sections.size)
        assertEquals(UserMessage.WRITE_FAILED, f.state.ui.value.message)
    }

    @Test
    fun planIsRebuiltAfterPreSync() = runTest {
        val f = Fixture(this)
        val g = Fixture(this, remote = f.remote, deviceId = "Other_0002")
        for (x in listOf(f, g)) { x.state.saveCredentials(TEST_CREDS); settle() }
        val t = importTable(importRow)
        val m = de.daywork.core.importer.ImportMappings.detect(t, "Europe/Berlin")
        g.state.addPast(t("2024-02-13T10:00:00Z"), t("2024-02-13T12:00:00Z"), null); settle()
        assertEquals(0, f.state.planImport(listOf(t), m, emptyMap()).open)   // not fetched yet
        assertEquals(ImportResult.Changed(1), f.state.importCsv(listOf(t), m, emptyMap()))
        settle()
        assertEquals(1, f.state.ui.value.projection.sections.size)           // only the other device's
        val key = f.state.planImport(listOf(t), m, emptyMap()).items.single().key
        assertEquals(ImportResult.Done(1), f.state.importCsv(listOf(t), m, mapOf(key to de.daywork.core.importer.Decision.Accept(setOf(de.daywork.core.importer.Issue.OVERLAP_EXISTING)))))
        settle()
        g.state.syncNow(); settle()
        assertEquals(2, g.state.ui.value.projection.sections.size)
    }

    /** A target of another build: reported, stored entry untouched, the app works locally. */
    @Test
    fun unsupportedTargetIsReportedAndKept() = runTest {
        val smb = de.daywork.app.settings.SyncCredentials.Smb("nas", "daten", "", "anna", "pw")
        val secrets = MemorySecretStore().also { it.stored = smb }
        val dir = de.daywork.app.TempDir()
        val state = AppState(
            dir.path, de.daywork.core.store.DeviceInfo(de.daywork.core.model.DeviceId("Test-PC_0001"), "Test-PC", "linux", "0.1.0"),
            de.daywork.app.settings.SettingsStore(dir.path), secrets, de.daywork.app.FakeClock(), backgroundScope,
            remoteFactory = { _, _ -> null }, dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        runCurrent()
        assertFalse(state.ui.value.sync.configured)
        assertEquals(de.daywork.app.format.Texts.credentialsNewer, state.ui.value.sync.secretProblem)
        assertEquals<Any?>(smb, secrets.stored)
        state.start(null); runCurrent()
        assertNotNull(state.ui.value.running)
        assertEquals(de.daywork.core.sync.ConnectionResult.ERROR, state.testConnection(smb))
        dir.delete()
    }

    // ---- moving to another target ----

    private val smbCreds = de.daywork.app.settings.SyncCredentials.Smb("nas", "daten", "", "anna", "pw")
    private fun draft(c: de.daywork.app.settings.SyncCredentials?): (de.daywork.app.settings.SyncCredentials?) -> de.daywork.app.settings.SyncCredentials? = { c }

    @Test
    fun passwordChangeIsNoMove() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        assertEquals(TargetChange.SAME_PLACE, f.state.checkSyncTarget(draft(TEST_CREDS.copy(appPassword = "other"))))
        assertEquals(TargetChange.SAME_PLACE, f.state.checkSyncTarget(draft(TEST_CREDS.copy(baseUrl = TEST_CREDS.baseUrl.trimEnd('/').replace("https://cloud", "HTTPS://Cloud")))))
        assertEquals(TargetChange.MOVE, f.state.checkSyncTarget(draft(TEST_CREDS.copy(baseUrl = "https://other.example.org/dav/"))))
        assertEquals(TargetChange.MOVE, f.state.checkSyncTarget(draft(smbCreds)))
        assertEquals(TargetChange.INCOMPLETE, f.state.checkSyncTarget(draft(null)))
    }

    @Test
    fun firstTargetIsNoMove() = runTest {
        val f = Fixture(this)
        assertEquals(TargetChange.SAME_PLACE, f.state.checkSyncTarget(draft(smbCreds)))
    }

    /** Removing the login does not make DayWork forget where its data was. */
    @Test
    fun otherTargetAfterRemovingTheLoginIsAMove() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.clearCredentials(); settle()
        assertEquals(TargetChange.SAME_PLACE, f.state.checkSyncTarget(draft(TEST_CREDS)))
        assertEquals(TargetChange.MOVE, f.state.checkSyncTarget(draft(smbCreds)))
    }

    private class TwoTargets(scope: kotlinx.coroutines.test.TestScope) {
        val old = de.daywork.app.FakeRemoteFs()
        val new = de.daywork.app.FakeRemoteFs()
        val dir = de.daywork.app.TempDir()
        val secrets = MemorySecretStore().also { it.stored = TEST_CREDS }
        val clock = de.daywork.app.FakeClock()
        val folders = mutableListOf<String>()
        val state = AppState(
            dir.path, de.daywork.core.store.DeviceInfo(de.daywork.core.model.DeviceId("Test-PC_0001"), "Test-PC", "linux", "0.1.0"),
            de.daywork.app.settings.SettingsStore(dir.path), secrets, clock, scope.backgroundScope,
            remoteFactory = { c, folder -> folders += folder; if (c is de.daywork.app.settings.SyncCredentials.Smb) new else old },
            dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(scope.testScheduler),
        )
    }

    @Test
    fun moveSyncsOldTargetFirstAndKeepsOtherDevices() = runTest {
        val t = TwoTargets(this); settle()
        val other = Fixture(this, remote = t.old, deviceId = "Other_0002")
        other.state.saveCredentials(TEST_CREDS); settle()
        other.state.start(null); settle()          // only on the old target so far
        val before = t.old.files.mapValues { it.value.first.decodeToString() }
        assertEquals(MoveResult.MOVED, t.state.moveSyncTarget(draft(smbCreds), "Neu", force = false)); settle()
        assertEquals<Any?>(smbCreds, t.secrets.stored)
        assertEquals("Neu", t.folders.last())
        assertTrue(t.new.files.keys.any { it.startsWith("devices/Other_0002/events/") }, t.new.files.keys.toString())
        assertEquals(1, t.state.ui.value.projection.sections.size)
        assertEquals(before.keys, t.old.files.keys.filter { it in before }.toSet())
        for ((k, v) in before) assertEquals(v, t.old.files.getValue(k).first.decodeToString())
        t.dir.delete()
    }

    @Test
    fun unreachableOldTargetChangesNothingUnlessForced() = runTest {
        val t = TwoTargets(this); settle()
        t.old.failWith = de.daywork.core.sync.RemoteException("gone", offline = true)
        assertEquals(MoveResult.OLD_NOT_SYNCED, t.state.moveSyncTarget(draft(smbCreds), "DayWork", force = false)); settle()
        assertEquals<Any?>(TEST_CREDS, t.secrets.stored)
        assertTrue(t.new.calls.isEmpty())
        assertEquals(MoveResult.MOVED, t.state.moveSyncTarget(draft(smbCreds), "DayWork", force = true)); settle()
        assertTrue(t.new.files.isNotEmpty())
        t.dir.delete()
    }

    @Test
    fun failedSaveKeepsTheOldTarget() = runTest {
        val t = TwoTargets(this); settle()
        t.secrets.failSave = true
        assertEquals(MoveResult.WRITE_FAILED, t.state.moveSyncTarget(draft(smbCreds), "Neu", force = false)); settle()
        assertEquals<Any?>(TEST_CREDS, t.secrets.stored)
        assertEquals("DayWork", t.state.ui.value.settings.syncFolder)
        assertFalse(de.daywork.core.sync.SyncStateStore(t.dir.path).load().carryOver)
        t.state.syncNow(); settle()
        assertTrue(t.new.calls.isEmpty())
        t.dir.delete()
    }

    @Test
    fun folderChangeAloneDropsOtherDevicesAsBefore() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        assertEquals(TargetChange.SAME_PLACE, f.state.checkSyncTarget(draft(TEST_CREDS)))
        f.state.updateSettings { it.copy(syncFolder = "Anders") }; settle()
        assertFalse(de.daywork.core.sync.SyncStateStore(f.dir.path).load().carryOver)
        assertNotNull(de.daywork.core.sync.SyncStateStore(f.dir.path).load().target)
    }

    /** The copies of retired devices exist only here until the move is finished. */
    @Test
    fun folderChangeDuringPendingMoveKeepsCopies() = runTest {
        val t = TwoTargets(this); settle()
        val other = Path(t.dir.path, "devices", "Retired_0002", "events")
        SystemFileSystem.createDirectories(other)
        AtomicFile.write(Path(other, "2026-11-20.jsonl"), "{\"x\":1}\n".encodeToByteArray())
        t.new.failWith = de.daywork.core.sync.RemoteException("gone", offline = true)
        assertEquals(MoveResult.MOVED, t.state.moveSyncTarget(draft(smbCreds), "Falsch", force = true)); settle()
        t.new.failWith = null
        t.state.updateSettings { it.copy(syncFolder = "Richtig") }; settle()
        t.state.syncNow(); settle()
        assertTrue("devices/Retired_0002/events/2026-11-20.jsonl" in t.new.files, t.new.files.keys.toString())
        assertFalse(de.daywork.core.sync.SyncStateStore(t.dir.path).load().carryOver)
        t.dir.delete()
    }

    /** Crash after startMove, before the login was stored: choosing the new target again is still a move. */
    @Test
    fun interruptedMoveStaysAMove() = runTest {
        val t = TwoTargets(this); settle()
        de.daywork.core.sync.SyncStateStore(t.dir.path).startMove(smbCreds.placeId())
        val again = AppState(
            t.dir.path, de.daywork.core.store.DeviceInfo(de.daywork.core.model.DeviceId("Test-PC_0001"), "Test-PC", "linux", "0.1.0"),
            de.daywork.app.settings.SettingsStore(t.dir.path), t.secrets, t.clock, backgroundScope,
            remoteFactory = { c, _ -> if (c is de.daywork.app.settings.SyncCredentials.Smb) t.new else t.old },
            dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        settle()
        again.syncNow(); settle()
        assertEquals(TargetChange.MOVE, again.checkSyncTarget(draft(smbCreds)))
        t.dir.delete()
    }

    @Test
    fun folderChangeWithoutLoginKeepsTheKnownPlace() = runTest {
        val f = Fixture(this)
        f.state.saveCredentials(TEST_CREDS); settle()
        f.state.clearCredentials(); settle()
        f.state.updateSettings { it.copy(syncFolder = "Anders") }; settle()
        assertEquals(TargetChange.MOVE, f.state.checkSyncTarget(draft(smbCreds)))
        assertEquals(MoveResult.OLD_NOT_SYNCED, f.state.moveSyncTarget(draft(smbCreds), "Anders", force = false))
    }
}
