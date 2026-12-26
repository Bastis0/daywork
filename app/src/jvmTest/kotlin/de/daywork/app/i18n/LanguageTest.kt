package de.daywork.app.i18n

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.App
import de.daywork.app.desktop.tray.TrayAction
import de.daywork.app.desktop.tray.TrayThrottle
import de.daywork.app.desktop.tray.trayMenu
import de.daywork.app.format.Format
import de.daywork.app.format.Language
import de.daywork.app.platform.notificationTitle
import de.daywork.app.platform.statusSnapshot
import de.daywork.app.ui.UiFixture
import de.daywork.app.ui.collectAsStateValue
import de.daywork.app.ui.show
import de.daywork.app.ui.waitFor
import java.io.File
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LanguageTest {
    @AfterTest
    fun reset() {
        Format.language = Language.DE
        Locale.setDefault(Locale.GERMAN)
    }

    @Test
    fun switchingLanguageKeepsSettingsOpen() = runComposeUiTest {
        val f = UiFixture()
        setContent { App(f.state, "/tmp/x") }
        onAllNodes(androidx.compose.ui.test.hasContentDescription("Menü"))[0].performClick()
        onNodeWithText("Einstellungen").performClick()
        onNodeWithText("Sprache").assertExists()
        onNode(hasText("English") and hasClickAction()).performScrollTo().performClick()
        waitFor { onAllNodes(hasText("Settings")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Language").assertExists()
        onNode(hasText("Čeština") and hasClickAction()).performScrollTo().performClick()
        waitFor { onAllNodes(hasText("Nastavení")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Deutsch") and hasClickAction()).performScrollTo().performClick()
        waitFor { onAllNodes(hasText("Einstellungen")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Language.DE, f.state.ui.value.settings.language)
    }

    @Test
    fun settingsOnPhoneShowAllLanguages() = runComposeUiTest {
        val f = UiFixture()
        show(360) { de.daywork.app.ui.settings.SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }
        for (t in listOf("Gerät", "Deutsch", "English", "Čeština")) onNode(hasText(t) and hasClickAction()).assertExists()
    }

    @Test
    fun statusFollowsLanguage() {
        val f = UiFixture()
        val german = statusSnapshot(f.state.ui.value)
        assertTrue(german.todayLine.startsWith("Heute"))
        Format.language = Language.EN
        val english = statusSnapshot(f.state.ui.value)
        assertTrue(english.todayLine.startsWith("Today"))
        assertTrue(english.weekLine.startsWith("Week"))
        assertTrue(english.tooltip.startsWith("Work"))
        assertEquals("Work time stopped", notificationTitle(english))
        val t = TrayThrottle()
        assertTrue(t.shouldSend(german, 0))
        assertTrue(t.shouldSend(english, 1_000))   // not a minute later
    }

    @Test
    fun changingTheSettingEmitsANewStatus() {
        val f = UiFixture()
        f.state.status.value
        f.state.updateSettings { it.copy(language = Language.CS) }
        val end = System.currentTimeMillis() + 5_000
        while (!f.state.status.value.todayLine.startsWith("Dnes") && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(f.state.status.value.todayLine.startsWith("Dnes"), f.state.status.value.todayLine)
    }

    @Test
    fun trayMenuFollowsLanguage() {
        val s = statusSnapshot(UiFixture().state.ui.value)
        Format.language = Language.EN
        assertEquals("Quit", trayMenu(s, false).last { it.action == TrayAction.QUIT }.label)
        Format.language = Language.CS
        assertEquals("Ukončit", trayMenu(s, false).last().label)
        assertEquals("▶ Kancelář", trayMenu(s, false).first().label)
    }

    @Test
    fun noGermanLiteralsInCode() {
        val root = File("..").canonicalFile
        val dirs = listOf("app/src/commonMain/kotlin", "app/src/jvmMain/kotlin", "app/src/androidMain/kotlin", "androidApp/src/main/kotlin")
        val allowed = setOf("Format.kt", "Texts.kt")
        val literal = Regex("\"[^\"]*([äöüÄÖÜß]|\\bStrg\\b|\\bArbeit\\b|\\bHeute\\b|\\bWoche\\b|\\bBeenden\\b|\\bStopp\\b|\\bHomeoffice\\b)[^\"]*\"")
        val hits = dirs.flatMap { File(root, it).walk().filter { f -> f.extension == "kt" && f.name !in allowed } }.flatMap { f ->
            f.readText().replace(Regex("(?s)/\\*.*?\\*/"), "").lines().map { it.replace(Regex("(^|\\s)//.*"), "") }
                .filter { literal.containsMatchIn(it) }.map { "${f.name}: ${it.trim()}" }
        }
        assertEquals(emptyList(), hits)
    }
}
