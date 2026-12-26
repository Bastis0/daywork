package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.platform.bundledText
import de.daywork.app.ui.settings.SettingsScreen
import de.daywork.app.ui.settings.legalBlocks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bastian 02.12.2026 (AGPL since 25.12.2026): licence and third-party notices ship with every package and show under Einstellungen → Über. */
@OptIn(ExperimentalTestApi::class)
class LegalTest {
    @Test
    fun licenceAndNoticesAreBundled() {
        val licence = bundledText("LICENSE.txt").orEmpty()
        for (s in listOf("AGPL-3.0-only", "Additional permission under GNU AGPL version 3 section 7", "GNU AFFERO GENERAL PUBLIC LICENSE", "Vollständige Liste")) {
            assertTrue(s in licence, "LICENSE.txt lacks $s")
        }
        val notices = bundledText("THIRD-PARTY-NOTICES.txt").orEmpty()
        for (s in listOf("Apache License", "Classpath", "org.jetbrains.compose.ui:ui-desktop", "com.google.android.gms:play-services-auth")) {
            assertTrue(s in notices, "THIRD-PARTY-NOTICES.txt lacks $s")
        }
    }

    @Test
    fun blocksSplitAtBlankLines() {
        assertEquals(listOf("a\nb", "c"), legalBlocks("a\r\nb\r\n\r\n  \nc\n"))
    }

    @Test
    fun aboutOpensLicenceAndNotices() = runComposeUiTest {
        val f = UiFixture()
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }
        for ((button, inside) in listOf("Lizenz" to "Additional permission under GNU AGPL", "Drittanbieter-Hinweise" to "Teil 1: Übersicht")) {
            onAllNodes(hasScrollAction())[0].performScrollToNode(hasText(button))
            onNode(hasText(button) and hasClickAction()).performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(inside, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            onNode(hasText("Schließen") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(inside, substring = true)).fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun aboutShowsAuthorLicenceAndSource() = runComposeUiTest {
        val f = UiFixture()
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }
        onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Drittanbieter-Hinweise"))
        onNode(hasText("© 2026 Bastian Mertinkat")).assertExists()
        onNode(hasText("AGPL-3.0-only", substring = true)).assertExists()
        onNode(hasText("github.com/Bastis0/daywork", substring = true) and hasClickAction()).assertExists()
    }

    @Test
    fun clickOnSourceLinkOpensGitHub() = runComposeUiTest {
        val f = UiFixture()
        val opened = mutableListOf<String>()
        show(500, 900) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalUriHandler provides de.daywork.app.desktop.BrowserUriHandler { opened.add(it) },
            ) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }
        }
        onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Drittanbieter-Hinweise"))
        onNode(hasText("github.com/Bastis0/daywork", substring = true) and hasClickAction()).performClick()
        waitForIdle()
        assertEquals(listOf("https://github.com/Bastis0/daywork"), opened)
    }
}
