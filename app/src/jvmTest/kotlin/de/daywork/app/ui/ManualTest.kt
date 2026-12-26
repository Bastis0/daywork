package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.platform.ManualFiles
import de.daywork.app.settings.AppLayout
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertTrue

/** Bastian 28.11.2026: the manual ships with the app and opens from ⋯ → Handbuch. */
@OptIn(ExperimentalTestApi::class)
class ManualTest {
    @Test
    fun manualIsBundled() {
        val html = ManualFiles.html()
        assertTrue(html.contains("<title>") && html.contains("DayWork") && html.length > 100_000, "bundled manual missing or empty")
    }

    @Test
    fun manualWrittenForTheBrowser() {
        val dir = createTempDirectory("manual").toFile()
        val f = ManualFiles.write("<html>x</html>", dir)
        assertTrue(f.isFile && f.readText() == "<html>x</html>" && f.name.endsWith(".html"))
        dir.deleteRecursively()
    }

    @Test
    fun menuOpensManualInEveryLayout() {
        for (l in AppLayout.entries) runComposeUiTest {
            val f = UiFixture()
            f.state.updateSettings { it.copy(layout = l) }
            waitFor { f.state.ui.value.settings.layout == l }
            val opened = mutableListOf<File>()
            ManualFiles.opener = { opened += it }
            show(1200) { AppShell(f.state) }
            onNodeWithContentDescription("Menü").performClick()
            onNodeWithText("Handbuch").performClick()
            waitFor { opened.isNotEmpty() }
            assertTrue(opened.single().readText().contains("DayWork"))
        }
    }
}
