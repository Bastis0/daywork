package de.daywork.app.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.platform.SaveResult
import de.daywork.app.state.UserMessage
import de.daywork.app.ui.review.ReviewScreen
import de.daywork.app.ui.transfer.CsvExportDialog
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import org.junit.Assume.assumeTrue

@OptIn(ExperimentalTestApi::class)
class ExportDialogTest {
    private fun fixture() = UiFixture().also {
        it.state.addPast(Instant.parse("2026-11-23T07:00:00Z"), Instant.parse("2026-11-23T11:00:00Z"), Place.OFFICE)
        Thread.sleep(300)
    }
    private fun ComposeUiTest.click(text: String) = onAllNodes(hasText(text) and hasClickAction())[0].performClick()
    private fun ComposeUiTest.csv(f: UiFixture, files: FakeFiles) = show(500) {
        CsvExportDialog(f.state.ui.collectAsStateValue(), f.state, files, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30)) {}
    }

    @Test
    fun exportsChosenPeriod() = runComposeUiTest {
        val f = fixture()
        val files = FakeFiles()
        csv(f, files)
        click("Speichern unter …")
        waitFor { files.saved != null && f.state.ui.value.message == UserMessage.EXPORT_SAVED }
        val (name, mime, bytes) = files.saved!!
        assertEquals("DayWork-2026-11-01_2026-11-30.csv", name)
        assertEquals("text/csv", mime)
        val lines = bytes.decodeToString().lines()
        assertTrue(lines[0].startsWith("﻿Art;Beginn Datum"))
        assertEquals("Arbeit;2026-11-23;08:00:00;2026-11-23;12:00:00;4:00:00;Büro;;nein;;", lines[1])
    }

    @Test
    fun wrongPeriodIsNotSaved() = runComposeUiTest {
        val f = fixture()
        val files = FakeFiles()
        csv(f, files)
        onNode(hasSetTextAction() and hasText("bis", substring = true)).performTextReplacement("31.10.2026")
        click("Speichern unter …")
        onNode(hasText("„bis“ darf nicht vor „von“ liegen.")).assertExists()
        assertNull(files.saved)
    }

    @Test
    fun failedSaveShowsMessage() = runComposeUiTest {
        val f = fixture()
        csv(f, FakeFiles(result = SaveResult.FAILED))
        click("Speichern unter …")
        waitFor { f.state.ui.value.message == UserMessage.EXPORT_FAILED }
    }

    @Test
    fun cancelledSaveIsSilent() = runComposeUiTest {
        val f = fixture()
        val files = FakeFiles(result = SaveResult.CANCELLED)
        csv(f, files)
        click("Speichern unter …")
        waitFor { files.saved != null }
        waitForIdle()
        assertNull(f.state.ui.value.message)
    }

    @Test
    fun reviewOffersShownPeriodOnDesktopAndPhone() {
        for (wide in listOf(true, false)) runComposeUiTest {
            val f = fixture()
            var request: DialogRequest? = null
            show(if (wide) 1200 else 400) { ReviewScreen(f.state.ui.value, wide = wide, initialWork = true) { request = it } }
            if (!wide) onNode(hasContentDescription("Export")).performClick()
            click("CSV exportieren")
            assertEquals<DialogRequest?>(DialogRequest.ExportCsv(LocalDate(2026, 11, 1), LocalDate(2026, 11, 30)), request)
            if (!wide) onNode(hasContentDescription("Export")).performClick()
            click("PDF-Bericht")
            assertEquals<DialogRequest?>(DialogRequest.ExportPdf(LocalDate(2026, 11, 24)), request)
        }
    }

    @Test
    fun pdfExportAsksForMonthAndRemembersName() = runComposeUiTest {
        val f = fixture()
        val files = FakeFiles()
        show(500) { de.daywork.app.ui.transfer.PdfExportDialog(f.state.ui.collectAsStateValue(), f.state, files, LocalDate(2026, 11, 24)) {} }
        onNode(hasText("November 2026")).assertExists()
        onNode(hasContentDescription("Vorheriger Zeitraum")).performClick()
        onNode(hasText("Oktober 2026")).assertExists()
        onNode(hasContentDescription("Nächster Zeitraum")).performClick()
        onNode(hasSetTextAction()).performTextReplacement(" Max Mustermann ")
        click("Speichern unter …")
        waitFor { files.saved != null && f.state.ui.value.settings.reportName == "Max Mustermann" }
        val (name, mime, bytes) = files.saved!!
        assertEquals("DayWork-2026-11.pdf", name)
        assertEquals("application/pdf", mime)
        assertTrue(bytes.decodeToString(0, 8).startsWith("%PDF-1.7"))
        System.getenv("DAYWORK_SHOTS")?.let { java.io.File(it).apply { mkdirs() }.resolve("report-small.pdf").writeBytes(bytes) }
    }

    @Test
    fun absenceNotesAreOffUntilSwitchedOnAndRemembered() = runComposeUiTest {
        val f = fixture()
        f.state.saveAbsence(null, de.daywork.core.model.AbsenceKind.SICK, LocalDate(2026, 11, 10), LocalDate(2026, 11, 10), de.daywork.core.event.FullDay, true, "Zahnarzt")
        waitFor { f.state.ui.value.projection.absences.isNotEmpty() }
        val files = FakeFiles()
        csv(f, files)
        click("Speichern unter …")
        waitFor { files.saved != null }
        assertTrue("Zahnarzt" !in files.saved!!.third.decodeToString())
        files.saved = null
        onNode(androidx.compose.ui.test.isToggleable() and hasText("Notizen zu Abwesenheiten", substring = true)).performClick()
        click("Speichern unter …")
        waitFor { files.saved != null && f.state.ui.value.settings.exportNotes }
        assertTrue("Zahnarzt" in files.saved!!.third.decodeToString())
    }

    private fun ComposeUiTest.protect(password: String, repeat: String) {
        onNode(isToggleable() and hasText("Mit Passwort schützen", substring = true)).performClick()
        onNode(hasSetTextAction() and hasText("Passwort")).performTextReplacement(password)
        onNode(hasSetTextAction() and hasText("Passwort wiederholen")).performTextReplacement(repeat)
    }

    @Test
    fun protectedExportIsTheSameCsvInAnEncryptedZip() = runComposeUiTest {
        val f = fixture()
        val files = FakeFiles()
        csv(f, files)
        click("Speichern unter …")
        waitFor { files.saved != null }
        val plain = files.saved!!.third
        files.saved = null
        protect("geheim 123", "geheim 123")
        click("Speichern unter …")
        waitFor { files.saved != null }
        val (name, mime, bytes) = files.saved!!
        assertEquals("DayWork-2026-11-01_2026-11-30.csv.zip", name)
        assertEquals("application/zip", mime)
        assumeTrue(java.io.File("/usr/bin/7z").canExecute())
        val dir = java.nio.file.Files.createTempDirectory("export").toFile()
        try {
            val zip = dir.resolve("a.zip").apply { writeBytes(bytes) }
            val process = ProcessBuilder("/usr/bin/7z", "x", "-y", "-pgeheim 123", "-o${dir.path}", zip.path).redirectErrorStream(true).start()
            process.inputStream.readBytes()
            assertEquals(0, process.waitFor())
            assertContentEquals(plain, dir.resolve("DayWork-2026-11-01_2026-11-30.csv").readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun shortOrDifferentPasswordsSaveNothing() {
        for ((password, repeat) in listOf("kurz123" to "kurz123", "geheim 123" to "geheim 124")) runComposeUiTest {
            val files = FakeFiles()
            csv(fixture(), files)
            protect(password, repeat)
            onNode(hasText("Speichern unter …") and hasClickAction()).assertIsNotEnabled()
            onNode(hasSetTextAction() and hasText("Passwort wiederholen")).performImeAction()
            waitForIdle()
            assertNull(files.saved)
        }
    }


    @Test
    fun passwordWithUmlautIsRefusedWithReason() = runComposeUiTest {
        val files = FakeFiles()
        csv(fixture(), files)
        protect("Schlüssel1", "Schlüssel1")
        onNode(hasText("Ohne Umlaute und Akzentbuchstaben", substring = true), useUnmergedTree = true).assertExists()
        onNode(hasText("Speichern unter …") and hasClickAction()).assertIsNotEnabled()
        onNode(hasSetTextAction() and hasText("Passwort wiederholen")).performImeAction()
        waitForIdle()
        assertNull(files.saved)
    }

}
