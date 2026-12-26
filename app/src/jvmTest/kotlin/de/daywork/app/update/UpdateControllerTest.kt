package de.daywork.app.update

import de.daywork.app.settings.DeviceSettings
import de.daywork.core.update.UpdateCheck
import de.daywork.core.update.UpdateFile
import de.daywork.core.update.UpdateManifest
import de.daywork.core.update.UpdatePlatform
import de.daywork.core.update.UpdateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path

class UpdateControllerTest {
    private val manifest = UpdateManifest("1.5.0", "2026-12-28", mapOf("de" to "Neu"),
        mapOf("linux" to UpdateFile("DayWork-x86_64-1.5.0.AppImage", 10, "aa")))

    private class FakeSource(var result: UpdateCheck, var downloadOk: Boolean = true) : UpdateSource {
        var checks = 0
        override suspend fun check(): UpdateCheck { checks++; return result }
        override suspend fun download(file: UpdateFile, target: Path, progress: (Long) -> Unit): Boolean { progress(file.size); return downloadOk }
    }

    private class FakeInstaller(var failed: String? = null) : UpdateInstaller {
        override val platform = UpdatePlatform.LINUX
        override val canInstall = true
        val installed = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        override fun downloadTarget(file: UpdateFile) = Path("/tmp/x/${file.name}")
        override suspend fun install(downloaded: Path, version: String): Boolean { installed += version; return true }
        override fun restart() = Unit
        override fun confirmStarted(version: String) { confirmed += version }
        override fun failedUpdate(): String? = failed.also { failed = null }
    }

    private var settings = DeviceSettings()

    private fun TestScope.controller(source: UpdateSource, installer: UpdateInstaller = FakeInstaller()) =
        UpdateController(source, installer, { settings }, { t -> settings = t(settings) }, backgroundScope, currentVersion = "1.4.2").also { it.start() }

    @Test
    fun startTwiceKeepsOneSchedule() = runTest {
        val src = FakeSource(UpdateCheck.UpToDate)
        val c = controller(src)
        c.start()
        advanceTimeBy(16.seconds); runCurrent()
        assertEquals(1, src.checks)
    }

    @Test
    fun offlineAtStartIsSilent() = runTest {
        val c = controller(FakeSource(UpdateCheck.Offline))
        advanceTimeBy(16.seconds); runCurrent()
        assertEquals(UpdateUi.Idle, c.ui.value)
    }

    @Test
    fun updateShowsOnceThenStaysQuiet() = runTest {
        val src = FakeSource(UpdateCheck.Available(manifest))
        val c = controller(src)
        advanceTimeBy(14.seconds); runCurrent()
        assertEquals(0, src.checks, "not in the start path")
        advanceTimeBy(2.seconds); runCurrent()
        assertEquals(UpdateUi.Available(manifest, showDialog = true), c.ui.value)
        c.later()
        assertEquals("1.5.0", settings.updateDismissed)
        advanceTimeBy(24.hours); runCurrent()
        assertEquals(2, src.checks, "second check after 24 h")
        assertEquals(UpdateUi.Available(manifest, showDialog = false), c.ui.value)
    }

    @Test
    fun newerVersionAfterLaterShowsAgain() = runTest {
        val src = FakeSource(UpdateCheck.Available(manifest))
        val c = controller(src)
        advanceTimeBy(16.seconds); runCurrent()
        c.later()
        src.result = UpdateCheck.Available(manifest.copy(version = "1.6.0"))
        advanceTimeBy(24.hours); runCurrent()
        assertEquals(true, (c.ui.value as UpdateUi.Available).showDialog)
    }

    @Test
    fun autoCheckOffOnlyChecksOnRequest() = runTest {
        settings = settings.copy(autoUpdateCheck = false)
        val src = FakeSource(UpdateCheck.UpToDate)
        val c = controller(src)
        advanceTimeBy(25.hours); runCurrent()
        assertEquals(0, src.checks)
        c.checkNow(); runCurrent()
        assertEquals(1, src.checks)
        assertEquals(UpdateUi.UpToDate, c.ui.value)
        src.result = UpdateCheck.Offline
        c.checkNow(); runCurrent()
        assertEquals(UpdateUi.Offline, c.ui.value)
    }

    @Test
    fun installOnlyAfterGoodDownload() = runTest {
        val src = FakeSource(UpdateCheck.Available(manifest), downloadOk = false)
        val inst = FakeInstaller()
        val c = controller(src, inst)
        c.checkNow(); runCurrent()
        c.install(); runCurrent()
        assertEquals(UpdateUi.Available(manifest, showDialog = true, downloadFailed = true), c.ui.value)
        assertTrue(inst.installed.isEmpty())
        src.downloadOk = true
        c.install(); runCurrent()
        assertEquals(UpdateUi.Ready("1.5.0"), c.ui.value)
        assertEquals(listOf("1.5.0"), inst.installed)
    }

    @Test
    fun readyCanWaitForALaterRestart() = runTest {
        val c = controller(FakeSource(UpdateCheck.Available(manifest)))
        c.checkNow(); runCurrent()
        c.install(); runCurrent()
        assertEquals(UpdateUi.Ready("1.5.0"), c.ui.value)
        c.later()
        assertEquals(UpdateUi.Ready("1.5.0", showDialog = false), c.ui.value)
    }

    @Test
    fun rolledBackVersionIsNotOfferedForInstallAgain() = runTest {
        val src = FakeSource(UpdateCheck.Available(manifest))
        val c = controller(src, FakeInstaller(failed = "1.5.0"))
        assertEquals("1.5.0", settings.updateFailed)
        advanceTimeBy(16.seconds); runCurrent()
        assertEquals(UpdateUi.Failed("1.5.0"), c.ui.value, "the automatic check must not replace the report")
        c.later()
        c.checkNow(); runCurrent()
        assertEquals(UpdateUi.Available(manifest, showDialog = true, linkOnly = true), c.ui.value)
        val inst = c.installer as FakeInstaller
        c.install(); runCurrent()
        assertTrue(inst.installed.isEmpty())
        src.result = UpdateCheck.Available(manifest.copy(version = "1.5.1"))
        c.checkNow(); runCurrent()
        assertEquals(false, (c.ui.value as UpdateUi.Available).linkOnly, "a newer build may be installed again")
    }

    @Test
    fun secondInstallClickDoesNotStartASecondDownload() = runTest {
        val src = FakeSource(UpdateCheck.Available(manifest))
        var downloads = 0
        val slow = object : UpdateSource by src {
            override suspend fun download(file: UpdateFile, target: Path, progress: (Long) -> Unit): Boolean { downloads++; kotlinx.coroutines.delay(1000); return true }
        }
        val c = controller(slow)
        c.checkNow(); runCurrent()
        c.install(); c.install(); runCurrent()
        advanceTimeBy(2000); runCurrent()
        assertEquals(1, downloads)
    }

    @Test
    fun reportsRolledBackUpdateAndConfirmsStart() = runTest {
        val inst = FakeInstaller(failed = "1.5.0")
        val c = controller(FakeSource(UpdateCheck.UpToDate), inst)
        assertEquals(UpdateUi.Failed("1.5.0"), c.ui.value)
        assertEquals(listOf("1.4.2"), inst.confirmed)
        assertIs<UpdateUi.Failed>(c.ui.value)
        c.later()
        assertEquals(UpdateUi.Idle, c.ui.value)
    }
}
