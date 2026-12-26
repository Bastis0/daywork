package de.daywork.app.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.desktop.withExtension
import de.daywork.app.desktop.writeFile
import de.daywork.app.platform.FilePort
import de.daywork.app.platform.PickedFile
import de.daywork.app.platform.SaveResult
import de.daywork.app.state.ImportErrorKind
import de.daywork.app.state.ImportStep
import de.daywork.app.ui.transfer.ImportDialog
import de.daywork.core.importer.Outcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class FakeFiles(var open: List<PickedFile> = emptyList(), var result: SaveResult = SaveResult.SAVED) : FilePort {
    var saved: Triple<String, String, ByteArray>? = null
    override suspend fun openCsv() = open
    override suspend fun save(name: String, mime: String, bytes: ByteArray): SaveResult {
        saved = Triple(name, mime, bytes)
        return result
    }
}

fun csv(name: String, vararg lines: String) = PickedFile(name, lines.joinToString("\n").encodeToByteArray())

@OptIn(ExperimentalTestApi::class)
class ImportDialogTest {
    private val header = "User,Email,Client,Project,Task,Description,Billable,Start date,Start time,End date,End time,Duration,Tags"
    private fun row(s: String, st: String, e: String, et: String, d: String, project: String = "Arbeit") = "M,m@x,,$project,,,No,$s,$st,$e,$et,$d,"
    private val ok = row("2024-02-13", "08:00:00", "2024-02-13", "12:00:00", "04:00:00")
    private val long = row("2024-11-25", "08:00:00", "2024-11-26", "14:00:00", "30:00:00")
    private val sick = row("2024-02-14", "08:00:00", "2024-02-14", "16:00:00", "08:00:00", "Krank")

    private fun ComposeUiTest.begin(f: UiFixture, files: FakeFiles, width: Int = 900) {
        f.state.importer.start()
        show(width, 900) { if (f.state.importer.open) ImportDialog(f.state.importer, files, true) }
        click("Dateien auswählen")
    }
    private fun ComposeUiTest.click(text: String) {
        val n = onAllNodes(hasText(text) and hasClickAction())[0]
        runCatching { n.performScrollTo() }
        n.performClick()
    }
    private fun ComposeUiTest.exists(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.until(text: String) = waitFor { exists(text) }

    @Test
    fun togglFileGoesToPreview() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("2024.csv", header, ok, sick), csv("2025.csv", header, row("2025-01-02", "09:00:00", "2025-01-02", "10:30:00", "01:30:00")))))
        until("3 neu")
        assertEquals(ImportStep.PREVIEW, f.state.importer.step)
        assertTrue(exists("2024: Arbeit 4:00 · Krank 8:00"))
        assertTrue(exists("2025: Arbeit 1:30"))
        assertTrue(exists("3 Einträge importieren"))
    }

    @Test
    fun unknownFileShowsItsColumnNames() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("x.csv", "Wann;Von wann;Bis wann", "13.02.2024;8:00;12:00"))))
        until("Wann · Von wann · Bis wann")
        assertTrue(exists("Es fehlen noch"))
        onNode(hasText("Weiter zur Vorschau")).assertIsNotEnabled()
        for ((field, column) in listOf("Datum Beginn" to "Wann", "Uhrzeit Beginn" to "Von wann", "Uhrzeit Ende" to "Bis wann")) {
            onAllNodes(androidx.compose.ui.test.hasContentDescription("$field: nicht vorhanden"))[0].performScrollTo().performClick()
            onAllNodes(hasText(column) and hasClickAction())[0].performClick()
        }
        click("Weiter zur Vorschau")
        until("1 neu")
    }

    @Test
    fun importDisabledWhileOpenAndSkipAllAsks() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, ok, long))))
        until("1 offen")
        onNode(hasText("1 Eintrag importieren")).assertIsNotEnabled()
        assertTrue(exists("länger als 12 Stunden"))
        click("Alle offenen auslassen")
        assertTrue(exists("1 offene Zeile wird nicht importiert."))
        assertEquals(1, f.state.importer.plan!!.open)
        onAllNodes(hasText("Auslassen") and hasClickAction()).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        until("0 offen")
        onNode(hasText("1 Eintrag importieren")).assertIsEnabled()
    }

    @Test
    fun editFixesLongEntry() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, long))))
        until("1 offen")
        click("Korrigieren")
        fun field(l: String) = onNode(hasSetTextAction() and hasText(l, substring = true))
        field("Datum Ende").performTextReplacement("24.11.2024")
        click("Speichern")
        assertTrue(exists("Das Ende muss nach dem Beginn liegen."))
        field("Datum Ende").performTextReplacement("25.11.2024")
        field("Ende").let { onAllNodes(hasSetTextAction() and hasText("Ende"))[0] }.performTextReplacement("16:00")
        click("Speichern")
        until("0 offen")
        click("1 Eintrag importieren")
        until("1 Eintrag importiert")
        assertEquals(Instant.parse("2024-11-25T15:00:00Z"), f.state.ui.value.projection.sections.single().end)
    }

    @Test
    fun acceptSkipAndTakeBack() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, long))))
        until("1 offen")
        click("Übernehmen"); until("1 neu")
        click("Entscheidung zurücknehmen"); until("1 offen")
        click("Auslassen"); until("1 ausgelassen")
    }

    @Test
    fun importThenReviewShowsHoursAndSecondImportOnlyDuplicates() = runComposeUiTest {
        val f = UiFixture()
        val files = FakeFiles(listOf(csv("a.csv", header, ok, sick)))
        begin(f, files)
        until("2 neu")
        click("2 Einträge importieren")
        until("2 Einträge importiert")
        assertEquals(720, f.state.period(de.daywork.core.report.PeriodKind.YEAR, kotlinx.datetime.LocalDate(2024, 1, 1)).istMinutes)
        click("Schließen")
        assertFalse(f.state.importer.open)
        f.state.importer.start()
        until("Dateien auswählen"); click("Dateien auswählen")
        until("2 Duplikate")
        onNode(hasText("0 Einträge importieren")).assertIsNotEnabled()
        assertEquals(2, f.state.importer.plan!!.count(Outcome.DUPLICATE))
    }

    @Test
    fun badFilesAreNamed() = runComposeUiTest {
        val f = UiFixture()
        val files = FakeFiles(listOf(csv("a.csv", header, ok), csv("b.csv", "x,y", "1,2")))
        begin(f, files)
        until("„b.csv“ hat andere Spalten")
        files.open = listOf(PickedFile("leer.csv", ByteArray(0)))
        click("Dateien auswählen")
        until("„leer.csv“ ist leer.")
        assertEquals(ImportErrorKind.EMPTY, f.state.importer.error!!.kind)
        assertEquals(ImportStep.FILES, f.state.importer.step)
    }

    @Test
    fun cancelWritesNothingAndAsksFirst() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, ok))))
        until("1 neu")
        onAllNodes(androidx.compose.ui.test.hasContentDescription("Schließen"))[0].performClick()
        until("Import abbrechen?")
        click("Weiter bearbeiten")
        assertTrue(f.state.importer.open)
        onAllNodes(androidx.compose.ui.test.hasContentDescription("Schließen"))[0].performClick()
        until("Import abbrechen?")
        click("Import abbrechen")
        waitFor { !f.state.importer.open }
        assertEquals(0, f.state.ui.value.projection.sections.size)
    }

    @Test
    fun cancelledFileDialogKeepsFirstStep() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles())
        waitFor { !f.state.importer.busy }
        assertEquals(ImportStep.FILES, f.state.importer.step)
        assertTrue(exists("Dateien auswählen"))
    }

    @Test
    fun phoneWidthAllLabelled() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, ok, long))), width = 400)
        until("1 offen")
        assertClickablesLabelled()
        onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Zuordnung ändern"))
        click("Zuordnung ändern")
        until("Regel hinzufügen")
        assertClickablesLabelled()
        assertTrue(exists("Tags = „Kindkrank“ → Kind krank"))
    }

    @Test
    fun savedFileNames() {
        val dir = Files.createTempDirectory("daywork").toFile()
        try {
            assertEquals("a.csv", withExtension(File(dir, "a"), "x.csv").name)
            assertEquals("a.CSV", withExtension(File(dir, "a.CSV"), "x.csv").name)
            File(dir, "a.csv").writeText("old")
            assertEquals("a", withExtension(File(dir, "a"), "x.csv").name)
            assertEquals(SaveResult.SAVED, writeFile(File(dir, "a.csv"), "new".encodeToByteArray()))
            assertEquals("new", File(dir, "a.csv").readText())
            assertEquals(SaveResult.FAILED, writeFile(File(dir, "no/such/a.csv"), ByteArray(1)))
            assertEquals(listOf("a.csv"), dir.list()!!.toList())
            if (!System.getProperty("os.name").startsWith("Windows")) {
                val plain = File(dir, "plain").apply { writeText("") }.toPath()
                writeFile(File(dir, "b.csv"), ByteArray(1))
                assertEquals(Files.getPosixFilePermissions(plain), Files.getPosixFilePermissions(File(dir, "b.csv").toPath()))
                val link = Files.createSymbolicLink(File(dir, "link.csv").toPath(), File(dir, "a.csv").toPath())
                writeFile(link.toFile(), "linked".encodeToByteArray())
                assertTrue(Files.isSymbolicLink(link))
                assertEquals("linked", File(dir, "a.csv").readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun forgottenStopQuestionWaitsUntilImportIsClosed() = runComposeUiTest {
        val f = UiFixture()
        f.clock.now = Instant.parse("2026-11-23T15:00:00Z")
        f.state.start(null)
        waitFor { f.state.ui.value.running != null }
        f.state.importer.start()
        setContent { de.daywork.app.App(f.state, files = FakeFiles()) }
        f.clock.now = Instant.parse("2026-11-24T07:00:00Z")
        f.state.onResume()   // back from the file dialog
        waitFor { f.state.ui.value.forgottenStop != null }
        waitForIdle()
        assertFalse(exists("Wann hast du aufgehört?"))
        f.state.importer.close()
        until("Wann hast du aufgehört?")
    }

    @Test
    fun lateFileDialogOfAClosedImportIsIgnored() = runComposeUiTest {
        val f = UiFixture()
        val gate = kotlinx.coroutines.CompletableDeferred<List<PickedFile>>()
        val slow = object : FilePort {
            override suspend fun openCsv() = gate.await()
            override suspend fun save(name: String, mime: String, bytes: ByteArray) = SaveResult.CANCELLED
        }
        f.state.importer.start()
        f.state.importer.pick(slow)
        f.state.importer.close()
        f.state.importer.start()
        gate.complete(listOf(csv("a.csv", header, ok)))
        Thread.sleep(300)
        assertEquals(ImportStep.FILES, f.state.importer.step)
        assertFalse(f.state.importer.busy)
    }

    @Test
    fun nothingCanBeChangedWhileWriting() = runComposeUiTest {
        val f = UiFixture()
        f.state.saveCredentials(de.daywork.app.TEST_CREDS)
        waitFor { f.state.ui.value.sync.configured && !f.state.ui.value.sync.running }
        begin(f, FakeFiles(listOf(csv("a.csv", header, ok))))
        until("1 neu")
        f.remote.delayMillis = 400
        f.state.importer.run()
        assertTrue(f.state.importer.writing)
        val key = f.state.importer.plan!!.items.single().key
        f.state.importer.decide(key, de.daywork.core.importer.Decision.Skip)
        f.state.importer.toMapping()
        f.state.importer.close()
        assertEquals(emptyMap(), f.state.importer.decisions)
        assertEquals(ImportStep.PREVIEW, f.state.importer.step)
        assertTrue(f.state.importer.open)
        waitFor(15_000) { f.state.importer.step == ImportStep.RESULT }
        assertEquals(1, f.state.importer.imported)
    }

    @Test
    fun changedTimesMappingDropsDecisions() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, long))))
        until("1 offen")
        click("Übernehmen"); until("1 neu")
        val c = f.state.importer
        c.map(c.mapping!!.copy(rules = emptyList()))
        assertEquals(1, c.decisions.size)
        c.map(c.mapping!!.copy(zoneId = "Europe/London"))
        assertEquals(0, c.decisions.size)
    }

    @Test
    fun editToAnExistingSectionCanBeTakenBack() = runComposeUiTest {
        val f = UiFixture()
        f.state.addPast(Instant.parse("2024-11-25T07:00:00Z"), Instant.parse("2024-11-25T15:00:00Z"), null)
        begin(f, FakeFiles(listOf(csv("a.csv", header, long))))
        until("1 offen")
        val c = f.state.importer
        c.decide(c.plan!!.items.single().key, de.daywork.core.importer.Decision.Edit(kotlinx.datetime.LocalDateTime.parse("2024-11-25T08:00"),
            kotlinx.datetime.LocalDateTime.parse("2024-11-25T16:00"), de.daywork.core.importer.Target.Work))
        until("1 Duplikat")
        click("Duplikate")
        click("Entscheidung zurücknehmen")
        until("1 offen")
    }

    @Test
    fun changingOnlyTheTargetKeepsSeconds() = runComposeUiTest {
        val f = UiFixture()
        begin(f, FakeFiles(listOf(csv("a.csv", header, row("2024-11-25", "08:00:10", "2024-11-25", "08:00:40", "00:00:30")))))
        until("1 neu")
        click("Korrigieren")
        click("Speichern")
        waitFor { f.state.importer.decisions.isNotEmpty() }
        until("1 neu")
        assertEquals(Instant.parse("2024-11-25T07:00:10Z"), f.state.importer.plan!!.items.single().start)
    }
}
