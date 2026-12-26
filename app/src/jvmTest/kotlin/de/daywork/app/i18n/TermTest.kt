package de.daywork.app.i18n

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.settings.DeviceSettings
import de.daywork.app.settings.SettingsStore
import de.daywork.app.settings.Term
import de.daywork.app.ui.AppShell
import de.daywork.app.ui.Area
import de.daywork.app.ui.UiFixture
import de.daywork.app.ui.theme.DayWorkTheme
import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.io.files.Path
import org.w3c.dom.Element

/** Topic, project or mission: the same texts in all wordings, nowhere the old word. */
class TermTest {
    private fun texts(file: File): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.associate { it.getAttribute("name") to it.textContent }
    }

    private fun resources() = listOf("app/src/commonMain/composeResources", "androidApp/src/main/res").flatMap { m ->
        File("../$m").listFiles()!!.filter { it.name.startsWith("values") }.map { File(it, "strings.xml") }
    }.filter { it.exists() }

    private fun placeholders(s: String) = Regex("%\\d\\$[sd]").findAll(s).map { it.value }.toSortedSet()

    @Test
    fun everyTermHasTheSameTexts() {
        val files = resources().filter { "composeResources" in it.path }
        assertTrue(files.size >= 3)
        for (f in files) {
            val t = texts(f)
            val bases = t.keys.filter { it.endsWith("_topic") }.map { it.removeSuffix("_topic") }
            assertTrue(bases.size >= 25, f.path)
            for (b in bases) for (s in listOf("project", "mission")) assertEquals(placeholders(t.getValue("${b}_topic")), placeholders(t["${b}_$s"] ?: error("$f ${b}_$s")), "$f $b")
            assertEquals(bases.toSet(), t.keys.filter { it.endsWith("_mission") }.map { it.removeSuffix("_mission") }.toSet())
        }
    }

    @Test
    fun noQuestInAnyText() = assertEquals(emptyList(), resources().flatMap { f -> texts(f).filter { it.value.contains("quest", ignoreCase = true) }.map { "${f.parentFile.name} ${it.key}: ${it.value}" } })

    @Test
    fun unknownTermFallsBackToTopic() {
        val dir = Files.createTempDirectory("daywork-term").toFile()
        try {
            val store = SettingsStore(Path(dir.path))
            store.save(DeviceSettings(term = Term.MISSION, weekGoalHours = 33))
            val f = File(dir, "settings.json")
            assertEquals(Term.MISSION, store.load().term)
            f.writeText(f.readText().replace("MISSION", "FOO"))
            assertEquals(Term.TOPIC to 33, store.load().let { it.term to it.weekGoalHours })
        } finally {
            dir.deleteRecursively()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun switchingTheTermChangesNavigationAtOnce() = runComposeUiTest {
        val f = UiFixture()
        setContent { DayWorkTheme(dark = false) { AppShell(f.state, initialArea = Area.TODAY) } }
        assertTrue(onAllNodesWithText("Themen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        f.state.updateSettings { it.copy(term = Term.MISSION) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Missionen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("Themen", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        f.state.updateSettings { it.copy(term = Term.PROJECT) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Projekte", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun switchingWritesNoEvents() {
        val f = UiFixture()
        fun files() = File(f.dir.path.toString()).walk().filter { it.isFile && "devices" in it.path }.map { it.path to it.readText() }.toList()
        val before = files()
        f.state.updateSettings { it.copy(term = Term.MISSION) }
        val end = System.currentTimeMillis() + 5_000
        while (f.state.ui.value.settings.term != Term.MISSION && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals(Term.MISSION, f.state.ui.value.settings.term)
        assertEquals(before, files())
    }
}
