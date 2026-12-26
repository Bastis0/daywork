package de.daywork.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import de.daywork.app.TEST_CREDS
import de.daywork.app.platform.ConfirmUser
import de.daywork.app.platform.LocalConfirmUser
import de.daywork.app.state.ProtectionUi
import de.daywork.app.state.UiState
import de.daywork.app.ui.settings.ProtectionSection
import de.daywork.core.sync.crypto.ProtectionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

private const val PW = "correct horse"

@OptIn(ExperimentalTestApi::class)
class ProtectionSectionTest {
    private val asked = mutableListOf<String>()

    private fun fixture(configured: Boolean = true) = UiFixture(secrets = de.daywork.app.MemorySecretStore().also { if (configured) it.stored = TEST_CREDS })

    /** [change]: a state the section is to show, without producing it on the share. */
    private fun ComposeUiTest.section(f: UiFixture, confirmed: Boolean = true, change: (UiState) -> UiState = { it }) = show(500, 1400) {
        CompositionLocalProvider(LocalConfirmUser provides ConfirmUser { asked += it; confirmed }) {
            Column(Modifier.verticalScroll(rememberScrollState())) { ProtectionSection(change(f.state.ui.collectAsStateValue()), f.state) }
        }
    }

    private fun shows(state: ProtectionState, plain: List<String> = emptyList()): (UiState) -> UiState =
        { it.copy(protection = ProtectionUi(state, plain, null, busy = false)) }

    private fun ComposeUiTest.button(text: String) = onAllNodes(hasText(text) and hasClickAction()).let { it[it.fetchSemanticsNodes().size - 1] }
    private fun ComposeUiTest.click(text: String) = button(text).performClick()
    private fun ComposeUiTest.type(label: String, value: String) = onNode(hasText(label) and hasSetTextAction()).performTextInput(value)
    private fun ComposeUiTest.count(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun ComposeUiTest.shown(text: String) = waitFor { count(text) > 0 }

    private fun ComposeUiTest.enable(f: UiFixture) {
        click("Schutz einschalten")
        type("Neues Passwort", PW)
        type("Passwort wiederholen", PW)
        click("Schutz einschalten")
        waitFor { f.state.ui.value.protection.state == ProtectionState.ON }
        shown("Geschützt")
    }

    @Test
    fun offShowsEnable() = runComposeUiTest {
        section(fixture())
        onNodeWithText("Schutz einschalten").assertExists()
        assertEquals(0, count("Passwort anzeigen"))
    }

    @Test
    fun nothingWithoutSyncTarget() = runComposeUiTest {
        section(fixture(configured = false))
        assertEquals(0, count("Verschlüsselung"))
    }

    @Test
    fun enableNeedsTwoEqualPasswordsOfEight() = runComposeUiTest {
        section(fixture())
        click("Schutz einschalten")
        onNodeWithText("Ältere DayWork-Versionen", substring = true).assertExists()
        type("Neues Passwort", "1234567")
        type("Passwort wiederholen", "1234567")
        button("Schutz einschalten").assertIsNotEnabled()
        type("Neues Passwort", "8")
        button("Schutz einschalten").assertIsNotEnabled()
        type("Passwort wiederholen", "8")
        button("Schutz einschalten").assertIsEnabled()
        assertEquals(emptyList<String>(), asked)   // switching on needs no confirmation
    }

    @Test
    fun passwordFieldsCanBeShown() = runComposeUiTest {
        section(fixture())
        click("Schutz einschalten")
        onNodeWithContentDescription("Neues Passwort anzeigen").performClick()
        onNodeWithContentDescription("Neues Passwort verbergen").assertExists()
    }

    @Test
    fun passwordNeededShowsUnlock() = runComposeUiTest {
        section(fixture(), change = shows(ProtectionState.PASSWORD_NEEDED))
        onNodeWithText("Passwort nötig").assertExists()
        button("Entsperren").assertIsNotEnabled()
        type("Sync-Passwort", PW)
        button("Entsperren").assertIsEnabled()
        onNodeWithText("Passwort vergessen – zurücksetzen").assertExists()
        assertEquals(0, count("Schutz hier neu einrichten"))
    }

    @Test
    fun enterWithoutMarkerOffersSetUpHere() = runComposeUiTest {
        val f = fixture()
        section(f, change = shows(ProtectionState.PASSWORD_NEEDED))
        type("Sync-Passwort", PW)
        click("Entsperren")
        shown("Schutz hier neu einrichten")
        assertEquals(0, count("schon ein anderes Passwort"))
    }

    @Test
    fun enableAgainstOtherPasswordSaysSo() = runComposeUiTest {
        val b = fixture()
        section(b)
        waitFor { b.state.ui.value.sync.status?.lastSuccess != null }   // saw the share without protection
        val a = UiFixture(remote = b.remote, secrets = de.daywork.app.MemorySecretStore().also { it.stored = TEST_CREDS })
        a.state.enableProtection(PW)
        waitFor { a.state.ui.value.protection.state == ProtectionState.ON }
        click("Schutz einschalten")
        type("Neues Passwort", "another password")
        type("Passwort wiederholen", "another password")
        click("Schutz einschalten")
        shown("Passwort nötig")
        onNodeWithText("Auf dem Share ist schon ein anderes Passwort gesetzt. Bitte dieses eingeben.").assertExists()
        assertEquals(0, count("Schutz hier neu einrichten"))
        type("Sync-Passwort", "wrong password")
        click("Entsperren")
        shown("Falsches Passwort")
        onNodeWithText("Wurde es auf einem anderen Gerät geändert, bitte das neue eingeben", substring = true).assertExists()
    }

    @Test
    fun showPasswordAsksConfirmFirst() = runComposeUiTest {
        val f = fixture()
        section(f, confirmed = false)
        enable(f)
        click("Passwort anzeigen")
        waitForIdle()
        assertEquals(1, asked.size)
        assertEquals(0, count(PW))
        for (action in listOf("Passwort ändern", "Passwort vergessen – zurücksetzen", "Schutz ausschalten")) {
            click(action)
            waitForIdle()
            assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, action)
        }
        assertEquals(4, asked.size)
    }

    @Test
    fun confirmedShowsAndHidesPassword() = runComposeUiTest {
        val f = fixture()
        section(f)
        enable(f)
        click("Passwort anzeigen")
        shown(PW)
        click("Passwort verbergen")
        assertEquals(0, count(PW))
    }

    @Test
    fun tamperedShowsStopped() = runComposeUiTest {
        section(fixture(), change = shows(ProtectionState.TAMPERED, listOf("Laptop")))
        onNodeWithText("Kenndatei auf dem Share wurde verändert. Sync ist angehalten.").assertExists()
        onNodeWithText("Passwort vergessen – zurücksetzen").assertExists()
        assertEquals(0, count("Laptop"))
    }

    @Test
    fun plainDeviceListed() = runComposeUiTest {
        section(fixture(), change = shows(ProtectionState.ON, listOf("Laptop")))
        onNodeWithText("Gerät Laptop schreibt noch unverschlüsselt.").assertExists()
    }

    @Test
    fun offElsewhereAsksWithCancelAsDefault() = runComposeUiTest {
        section(fixture(), change = shows(ProtectionState.OFF_ELSEWHERE))
        onNodeWithText("Der Schutz wurde auf einem anderen Gerät ausgeschaltet. Hier auch ausschalten?").assertExists()
        onNodeWithText("Schutz mit Passwort behalten").assertExists()
        click("Hier auch ausschalten")
        assertEquals(2, count("Nur bestätigen, wenn du den Schutz selbst ausgeschaltet"))   // in the section and the dialog
        button("Abbrechen").assertIsFocused()
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun offElsewhereNotConfirmedDoesNothing() = runComposeUiTest {
        val f = fixture()
        section(f, confirmed = false, change = shows(ProtectionState.OFF_ELSEWHERE))
        click("Hier auch ausschalten")
        click("Hier auch ausschalten")
        waitForIdle()
        assertEquals(1, asked.size)
        assertNull(f.state.ui.value.protection.lastResult)
    }

    @Test
    fun switchOffTurnsItOff() = runComposeUiTest {
        val f = fixture()
        section(f)
        enable(f)
        click("Schutz ausschalten")
        onNodeWithText("lesbar", substring = true).assertExists()
        type("Sync-Passwort", PW)
        click("Schutz ausschalten")
        waitFor { f.state.ui.value.protection.state == ProtectionState.OFF }
        shown("Schutz einschalten")
    }

    /** The shell's snackbar lies behind the full-screen settings dialog. */
    @Test
    fun messagesShowInTheSettingsDialog() = runComposeUiTest {
        val f = fixture()
        val host = androidx.compose.material3.SnackbarHostState()
        show(500, 800) {
            CompositionLocalProvider(LocalSnackbar provides host) {
                de.daywork.app.ui.settings.SettingsDialog(f.state.ui.collectAsStateValue(), f.state, "/tmp/x", null, {}, {}, {}) {}
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { host.showSnackbar("Im Browser geöffnet") }
        }
        shown("Im Browser geöffnet")
    }

    @Test
    fun keepingProtectionAsksConfirm() = runComposeUiTest {
        section(fixture(), confirmed = false, change = shows(ProtectionState.OFF_ELSEWHERE))
        click("Schutz mit Passwort behalten")
        waitForIdle()
        assertEquals(1, asked.size)
        assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun settingUpHereAsksConfirm() = runComposeUiTest {
        section(fixture(), confirmed = false, change = shows(ProtectionState.PASSWORD_NEEDED))
        type("Sync-Passwort", PW)
        click("Entsperren")
        shown("Schutz hier neu einrichten")
        click("Schutz hier neu einrichten")
        waitForIdle()
        assertEquals(1, asked.size)
        assertEquals(1, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)   // only the unlock field
    }

    @Test
    fun shownPasswordIsHiddenInTheBackground() = runComposeUiTest {
        val f = fixture()
        lateinit var owner: LifecycleOwner
        lateinit var registry: LifecycleRegistry
        show(500, 1400) {
            owner = remember {
                object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry.createUnsafe(this).also { registry = it; it.currentState = Lifecycle.State.RESUMED }
                }
            }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                Column(Modifier.verticalScroll(rememberScrollState())) { ProtectionSection(f.state.ui.collectAsStateValue(), f.state) }
            }
        }
        enable(f)
        click("Passwort anzeigen")
        shown(PW)
        runOnUiThread { registry.currentState = Lifecycle.State.STARTED }   // ON_PAUSE
        waitForIdle()
        assertEquals(0, count(PW))
    }

    @Test
    fun gatedDialogsCloseInTheBackground() = runComposeUiTest {
        val f = fixture()
        lateinit var registry: LifecycleRegistry
        fun pause() = runOnUiThread { registry.currentState = Lifecycle.State.STARTED }
        fun resume() = runOnUiThread { registry.currentState = Lifecycle.State.RESUMED }
        // The older screen-lock question pauses the app before it answers.
        val asking = ConfirmUser { pause(); resume(); true }
        show(500, 1400) {
            val owner = remember {
                object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry.createUnsafe(this).also { registry = it; it.currentState = Lifecycle.State.RESUMED }
                }
            }
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalConfirmUser provides asking) {
                Column(Modifier.verticalScroll(rememberScrollState())) { ProtectionSection(f.state.ui.collectAsStateValue(), f.state) }
            }
        }
        enable(f)
        for (action in listOf("Passwort ändern", "Passwort vergessen – zurücksetzen", "Schutz ausschalten")) {
            click(action)
            waitForIdle()
            assertTrue(onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty(), action)
            pause()
            waitForIdle()
            assertEquals(0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, action)
            resume()
        }
    }

    @Test
    fun dialogsStayOpenWhereNothingIsAsked() = runComposeUiTest {
        val f = fixture()
        lateinit var registry: LifecycleRegistry
        show(500, 1400) {
            val owner = remember {
                object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry.createUnsafe(this).also { registry = it; it.currentState = Lifecycle.State.RESUMED }
                }
            }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                Column(Modifier.verticalScroll(rememberScrollState())) { ProtectionSection(f.state.ui.collectAsStateValue(), f.state) }
            }
        }
        enable(f)
        click("Passwort ändern")
        waitForIdle()
        runOnUiThread { registry.currentState = Lifecycle.State.STARTED }   // desktop: the window lost the focus
        waitForIdle()
        assertTrue(onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun enterOnCancelDoesNotSwitchOff() = runComposeUiTest {
        val f = fixture()
        section(f)
        enable(f)
        click("Schutz ausschalten")
        type("Sync-Passwort", PW)
        button("Abbrechen").requestFocus()
        button("Abbrechen").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        Thread.sleep(500)
        assertEquals(ProtectionState.ON, f.state.ui.value.protection.state)
    }

    @Test
    fun enterInTheLastFieldConfirms() = runComposeUiTest {
        val f = fixture()
        section(f)
        click("Schutz einschalten")
        type("Neues Passwort", PW)
        type("Passwort wiederholen", PW)
        onNode(hasText("Passwort wiederholen") and hasSetTextAction()).performImeAction()
        waitFor { f.state.ui.value.protection.state == ProtectionState.ON }
    }

    @Test
    fun noStorageWarningWithoutAPassword() = runComposeUiTest {
        section(fixture())
        assertEquals(0, count("nicht geschützt"))
        click("Schutz einschalten")
        assertEquals(1, count("nicht geschützt"))   // the dialog warns (the test store is the fallback kind)
    }
}
