package de.daywork.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.MemorySecretStore
import de.daywork.app.TEST_CREDS
import de.daywork.app.platform.GoogleSignIn
import de.daywork.app.platform.SignInProblem
import de.daywork.app.platform.SignInResult
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.ui.settings.SyncSection
import de.daywork.core.recurrence.Occurrences
import de.daywork.core.sync.RemoteException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** Google Drive in the sync settings (plan 9.9, task 4). */
@OptIn(ExperimentalTestApi::class)
class GoogleDriveSettingsTest {
    private val anna = SyncCredentials.GoogleDrive("anna@example.org", "rt-1")

    class FakeGoogle(override val unavailable: SignInProblem? = null, var next: SignInResult = SignInResult.Cancelled) : GoogleSignIn {
        val signedOut = mutableListOf<SyncCredentials.GoogleDrive>()
        var throwing: Exception? = null
        override suspend fun signIn() = throwing?.let { throw it } ?: next
        override suspend fun accessToken(c: SyncCredentials.GoogleDrive, forceNew: Boolean) = "tok"
        override suspend fun signOut(c: SyncCredentials.GoogleDrive) { signedOut += c }
    }

    private fun ComposeUiTest.sync(f: UiFixture) = show(500, 1400) {
        Column(Modifier.verticalScroll(rememberScrollState())) { SyncSection(f.state.ui.collectAsStateValue(), f.state) }
    }
    private fun ComposeUiTest.click(text: String) = onAllNodes(hasText(text) and hasClickAction())[0].performScrollTo().performClick()
    private fun ComposeUiTest.google(from: String = "Nextcloud / WebDAV") {
        onNode(hasContentDescription("Sync-Ziel: $from")).performClick()
        onAllNodes(hasText("Google Drive")).let { it[it.fetchSemanticsNodes().size - 1].performClick() }
    }
    private fun ComposeUiTest.shown(text: String) = waitFor { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun signInThenSave() = runComposeUiTest {
        val g = FakeGoogle(next = SignInResult.Ok(anna))
        val f = UiFixture(googleSignIn = g)
        sync(f)
        google()
        onNodeWithText("DayWork sieht nur Dateien, die es selbst angelegt hat", substring = true).assertExists()
        click("Mit Google anmelden")
        shown("Angemeldet als anna@example.org")
        assertEquals<Any?>(null, f.secrets.stored, "nothing saved before Speichern")
        click("Speichern")
        waitFor { f.secrets.stored != null }
        assertEquals<Any?>(anna, f.secrets.stored)
        waitFor { f.state.ui.value.sync.configured }
        assertClickablesLabelled()
    }

    @Test
    fun cancelKeepsOldTarget() = runComposeUiTest {
        val g = FakeGoogle(next = SignInResult.Cancelled)
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS }, googleSignIn = g)
        sync(f)
        google()
        click("Mit Google anmelden")
        shown("Anmeldung abgebrochen")
        click("Speichern")
        waitFor { f.state.ui.value.message == de.daywork.app.state.UserMessage.INVALID_INPUT }
        assertEquals<Any?>(TEST_CREDS, f.secrets.stored)
    }

    @Test
    fun failuresAreExplained() = runComposeUiTest {
        val g = FakeGoogle()
        sync(UiFixture(googleSignIn = g))
        google()
        for ((p, text) in listOf(SignInProblem.OFFLINE to "Keine Verbindung zu Google", SignInProblem.TIMEOUT to "Keine Antwort aus dem Browser",
            SignInProblem.REFUSED to "Google hat die Anmeldung nicht bestätigt")) {
            g.next = SignInResult.Failed(p)
            click("Mit Google anmelden")
            shown(text)
        }
    }

    @Test
    fun unavailableIsExplained() = runComposeUiTest {
        sync(UiFixture(googleSignIn = FakeGoogle(unavailable = SignInProblem.NOT_CONFIGURED)))
        google()
        shown("ohne Google-Zugang gebaut")
        assertTrue(onAllNodes(hasText("Mit Google anmelden") and hasClickAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun noPlayServicesIsExplained() = runComposeUiTest {
        sync(UiFixture(googleSignIn = FakeGoogle(unavailable = SignInProblem.NO_PLAY_SERVICES)))
        google()
        shown("Google-Play-Dienste")
    }

    @Test
    fun savedAccountIsShownWithoutToken() = runComposeUiTest {
        sync(UiFixture(secrets = MemorySecretStore().also { it.stored = anna }, googleSignIn = FakeGoogle()))
        onNode(hasContentDescription("Sync-Ziel: Google Drive")).assertExists()
        shown("Angemeldet als anna@example.org")
        assertTrue(onAllNodes(hasText("rt-1", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun signOutKeepsLocalData() = runComposeUiTest {
        val g = FakeGoogle()
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = anna }, googleSignIn = g)
        val day = LocalDate(2026, 11, 24)
        f.state.createTask("Bleibt", day, null, false)
        waitFor { Occurrences.tasksOn(f.state.ui.value.quests, day).isNotEmpty() }
        sync(f)
        click("Zugangsdaten entfernen")
        onAllNodes(hasText("Zugangsdaten entfernen") and hasClickAction()).let { it[it.fetchSemanticsNodes().size - 1].performClick() }
        waitFor { f.secrets.stored == null }
        // Google keeps one grant per account and app: revoking it here would sign out every other device too.
        waitForIdle()
        assertEquals(emptyList(), g.signedOut)
        assertEquals("Bleibt", Occurrences.tasksOn(f.state.ui.value.quests, day).single().task.title)
    }

    @Test
    fun status401ShowsSignInAgain() = runComposeUiTest {
        val g = FakeGoogle(next = SignInResult.Ok(anna.copy(refreshToken = "rt-2")))
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = anna }, googleSignIn = g)
        f.remote.failWith = RemoteException("list: Google sign-in needed", offline = false, status = 401)
        sync(f)
        f.state.syncNow()
        shown("Bei Google neu anmelden")
        f.remote.failWith = null
        // A sync that works again removes the hint above and moves the fields: let that settle before clicking.
        f.state.syncNow()
        waitFor { f.state.ui.value.sync.status?.problems.orEmpty().isEmpty() && !f.state.ui.value.sync.running }
        waitForIdle()
        click("Mit Google anmelden")
        // "Angemeldet als" is already there from the stored account: wait for the new sign-in itself.
        shown("Zum Übernehmen")
        click("Speichern")
        waitFor { (f.secrets.stored as? SyncCredentials.GoogleDrive)?.refreshToken == "rt-2" }
    }

    @Test
    fun fullDriveIsShown() = runComposeUiTest {
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = anna }, googleSignIn = FakeGoogle())
        f.remote.failWith = RemoteException("put: Google Drive is full", offline = false, status = 507)
        sync(f)
        f.state.syncNow()
        shown("Speicher voll")
    }

    /** Review: an unexpected error (port busy, activity gone) must not crash the app or leave the button disabled. */
    @Test
    fun unexpectedErrorIsShownAndButtonWorksAgain() = runComposeUiTest {
        val g = FakeGoogle().apply { throwing = java.io.IOException("port busy") }
        sync(UiFixture(googleSignIn = g))
        google()
        click("Mit Google anmelden")
        shown("Google hat die Anmeldung nicht bestätigt")
        g.throwing = null
        g.next = SignInResult.Ok(anna)
        click("Mit Google anmelden")
        shown("Angemeldet als anna@example.org")
    }
}
