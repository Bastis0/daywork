package de.daywork.app.update

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.settings.DeviceSettings
import de.daywork.app.ui.UpdateAboutRows
import de.daywork.app.ui.UpdateDialog
import de.daywork.app.ui.show
import de.daywork.app.ui.waitFor
import de.daywork.core.update.UpdateCheck
import de.daywork.core.update.UpdateFile
import de.daywork.core.update.UpdateManifest
import de.daywork.core.update.UpdatePlatform
import de.daywork.core.update.UpdateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path

@OptIn(ExperimentalTestApi::class)
class UpdateUiTest {
    private val manifest = UpdateManifest("1.5.0", "2026-12-28", mapOf("de" to "Updates von der Website"),
        mapOf("linux" to UpdateFile("DayWork-x86_64-1.5.0.AppImage", 10, "aa")))

    private class Source(var result: UpdateCheck) : UpdateSource {
        var checks = 0
        override suspend fun check(): UpdateCheck { checks++; return result }
        override suspend fun download(file: UpdateFile, target: Path, progress: (Long) -> Unit) = false
    }

    private class Installer(override val canInstall: Boolean, val failed: String? = null) : UpdateInstaller {
        override val platform = UpdatePlatform.LINUX
        override fun downloadTarget(file: UpdateFile) = Path("/tmp/${file.name}")
        override suspend fun install(downloaded: Path, version: String) = false
        override fun restart() = Unit
        override fun confirmStarted(version: String) = Unit
        override fun failedUpdate() = failed
    }

    private var settings = DeviceSettings()
    private fun controller(src: UpdateSource, inst: UpdateInstaller) =
        UpdateController(src, inst, { settings }, { t -> settings = t(settings) }, CoroutineScope(SupervisorJob() + Dispatchers.Default), startDelay = 1.days, currentVersion = "1.4.2")
            .also { it.start() }

    @Test
    fun dialogOffersUpdateAndLater() = runComposeUiTest {
        val c = controller(Source(UpdateCheck.Available(manifest)), Installer(canInstall = true))
        c.checkNow()
        show(600) { UpdateDialog(c) }
        waitFor { onAllNodes(hasText("DayWork 1.5.0 ist da")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Updates von der Website")).assertExists()
        onNode(hasText("Jetzt aktualisieren") and hasClickAction()).assertExists()
        onNode(hasText("Später") and hasClickAction()).performClick()
        waitFor { onAllNodes(hasText("DayWork 1.5.0 ist da")).fetchSemanticsNodes().isEmpty() }
        assertEquals("1.5.0", settings.updateDismissed)
    }

    @Test
    fun withoutSelfInstallOnlyDownload() = runComposeUiTest {
        val c = controller(Source(UpdateCheck.Available(manifest)), Installer(canInstall = false))
        c.checkNow()
        show(600) { UpdateDialog(c) }
        waitFor { onAllNodes(hasText("Herunterladen") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, onAllNodes(hasText("Jetzt aktualisieren")).fetchSemanticsNodes().size)
    }

    @Test
    fun rolledBackUpdateIsReported() = runComposeUiTest {
        val c = controller(Source(UpdateCheck.UpToDate), Installer(canInstall = true, failed = "1.5.0"))
        show(600) { UpdateDialog(c) }
        onNode(hasText("Update auf 1.5.0 ließ sich nicht starten", substring = true)).assertExists()
    }

    @Test
    fun aboutRowsCheckOnRequest() = runComposeUiTest {
        val src = Source(UpdateCheck.UpToDate)
        val c = controller(src, Installer(canInstall = true))
        show(600) { Column { UpdateAboutRows(c, settings.autoUpdateCheck) { on -> settings = settings.copy(autoUpdateCheck = on) } } }
        onNode(hasText("Automatisch nach Updates suchen")).assertExists()
        onNode(hasText("Nach Updates suchen") and hasClickAction()).performClick()
        waitFor { onAllNodes(hasText("DayWork ist aktuell.")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, src.checks)
    }
}
