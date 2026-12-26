package de.daywork.app.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.semantics.SemanticsProperties
import de.daywork.app.MemorySecretStore
import de.daywork.app.TEST_CREDS
import de.daywork.app.generated.resources.settings_desktop
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncInterval
import de.daywork.app.ui.settings.SettingsScreen
import de.daywork.core.model.State
import de.daywork.core.sync.RemoteException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class SettingsTest {
    private fun androidx.compose.ui.test.ComposeUiTest.field(label: String, exact: Boolean = false) =
        onAllNodes(hasSetTextAction() and hasText(label, substring = !exact))[0].performScrollTo()
    private fun androidx.compose.ui.test.ComposeUiTest.click(text: String, index: Int = 0) =
        onAllNodes(hasText(text) and androidx.compose.ui.test.hasClickAction())[index].performScrollTo().performClick()
    private fun androidx.compose.ui.test.ComposeUiTest.scrollTo(text: String) = onAllNodes(hasScrollAction())[0].performScrollToNode(hasText(text, substring = true))

    private fun androidx.compose.ui.test.ComposeUiTest.open(f: UiFixture) =
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }

    @Test
    fun layoutSwitch() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("River")
        click("River")
        waitFor { f.state.ui.value.settings.layout == de.daywork.app.settings.AppLayout.TAGESBAND }
        click("Klassisch")
        waitFor { f.state.ui.value.settings.layout == de.daywork.app.settings.AppLayout.CLASSIC }
    }

    @Test
    fun appearanceSwitch() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Ruhig")
        click("Ruhig")
        waitFor { f.state.ui.value.settings.appearance == de.daywork.app.settings.Appearance.RUHIG }
        click("Weich")
        waitFor { f.state.ui.value.settings.appearance == de.daywork.app.settings.Appearance.WEICH }
    }

    @Test
    fun intervalOptionsInRequiredOrder() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Automatisch synchronisieren")
        val wanted = listOf("15 min", "30 min (Standard)", "1 h", "2 h", "4 h", "Benutzerdefiniert", "Aus")
        val radios = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton))
            .fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString(" ") { it.text } }
        val positions = wanted.map { w -> radios.indexOfFirst { it.startsWith(w) } }
        check(positions.none { it < 0 } && positions == positions.sorted()) { "order wrong: $radios" }
        onNode(isSelectable() and hasText("30 min (Standard)", substring = true)).assertIsSelected()
    }

    @Test
    fun customIntervalValidates() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Benutzerdefiniert")
        click("Benutzerdefiniert")
        field("Stunden", exact = true).performTextReplacement("0")
        field("Minuten", exact = true).performTextReplacement("4")
        click("Übernehmen")
        onNodeWithText("Zwischen 5 Minuten und 24 Stunden wählen.").assertExists()
        field("Stunden", exact = true).performTextReplacement("4")
        field("Minuten", exact = true).performTextReplacement("30")
        click("Übernehmen")
        waitFor { f.state.ui.value.settings.syncInterval == SyncInterval.Custom(270) }
    }

    @Test
    fun urlPrefilledWithExampleAndHelper() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Ziel-URL")
        field("Ziel-URL").assertExists()
        onNodeWithText("https://cloud.example.com/remote.php/dav/files/BENUTZER/").assertExists()
        click("Aus Serveradresse und Benutzer erzeugen")
        field("Serveradresse").performTextReplacement("cloud.example.org")
        field("Benutzer", exact = true).performTextReplacement("anna")
        click("Übernehmen")
        onNodeWithText("https://cloud.example.org/remote.php/dav/files/anna/").assertExists()
    }

    @Test
    fun passwordNeverShownFromStorage() = runComposeUiTest {
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS })
        open(f)
        scrollTo("App-Passwort")
        onNodeWithText("App-Passwort: •••• gespeichert").assertExists()
        check(onAllNodes(hasText(TEST_CREDS.appPassword, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun connectionTestShowsAuthFailed() = runComposeUiTest {
        val f = UiFixture()
        f.remote.failWith = RemoteException("401", offline = false, status = 401)
        open(f)
        scrollTo("Ziel-URL")
        field("Ziel-URL").performTextReplacement(TEST_CREDS.baseUrl)
        field("Benutzer", exact = true).performTextReplacement("anna")
        field("App-Passwort").performTextReplacement("x")
        scrollTo("Verbindung testen")
        click("Verbindung testen")
        waitFor { onAllNodes(hasText("Anmeldung abgelehnt", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun saveStoresCredentials() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Ziel-URL")
        field("Ziel-URL").performTextReplacement(TEST_CREDS.baseUrl)
        field("Benutzer", exact = true).performTextReplacement(TEST_CREDS.user)
        field("App-Passwort").performTextReplacement(TEST_CREDS.appPassword)
        scrollTo("Verbindung testen")
        click("Speichern", index = 1)   // 0 = reminders, 1 = sync
        waitFor { f.secrets.stored == TEST_CREDS }
    }

    @Test
    fun fallbackStorageShowsWarning() = runComposeUiTest {
        val f = UiFixture()
        assertEquals(SecretStoreKind.FALLBACK_FILE, f.state.ui.value.sync.secretKind)
        open(f)
        scrollTo("nur einfach verschlüsselt")
        onNodeWithText("Zugangsdaten nur einfach verschlüsselt gespeichert – kein Schlüsselbund verfügbar.").assertExists()
    }

    @Test
    fun newScheduleRuleCallsSetSchedule() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        onNodeWithText("Mo–Fr 8:00 · Nordrhein-Westfalen (Voreinstellung)").assertExists()
        click("Neue Regel")
        field("gilt ab").performTextReplacement("01.01.2027")
        field("Fr").performTextReplacement("6:00")
        click("Speichern")
        waitFor { f.state.ui.value.projection.schedule.isNotEmpty() }
        val r = f.state.ui.value.projection.schedule.single()
        assertEquals(LocalDate(2027, 1, 1), r.validFrom)
        assertEquals(listOf(480, 480, 480, 480, 360, 0, 0), r.minutesMonToSun)
        assertEquals(State.NW, r.state)
    }

    private class FakeDesktop(override val trayAvailable: Boolean, override val autostartSupported: Boolean = true) : de.daywork.app.platform.DesktopOptions {
        var on = false
        override fun autostartEnabled() = on
        override fun setAutostart(enabled: Boolean): Result<Unit> { on = enabled; return Result.success(Unit) }
        var quit = false
        override fun quit() { quit = true }
    }

    @Test
    fun desktopMenuOffersQuit() = runComposeUiTest {
        val f = UiFixture()
        val d = FakeDesktop(trayAvailable = false)
        show(500, 900) { AppShell(f.state, "/tmp/x", d) }
        onNode(androidx.compose.ui.test.hasContentDescription("Menü")).performClick()
        onNodeWithText("DayWork beenden").performClick()
        kotlin.test.assertTrue(d.quit)
    }

    @Test
    fun desktopSectionOnlyOnDesktop() = runComposeUiTest {
        val f = UiFixture()
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x", desktop = null) {} }
        check(onAllNodes(hasText("Mit dem System starten")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun autostartSwitchAndNoTrayHint() = runComposeUiTest {
        val f = UiFixture()
        val d = FakeDesktop(trayAvailable = false)
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x", desktop = d) {} }
        scrollTo("Mit dem System starten")
        click("Mit dem System starten")
        waitFor { d.on }
        scrollTo("Infobereich nicht verfügbar")
        onNodeWithText("Infobereich nicht verfügbar", substring = true).assertExists()
    }

    @Test
    fun weekGoalSaved() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Wochenziel")
        field("Wochenziel").performTextReplacement("25")
        waitFor { f.state.ui.value.settings.weekGoalHours == 25 }
        field("Wochenziel").performTextReplacement("0")
        onNodeWithText("Bitte 1 bis 168 Stunden.").assertExists()
        kotlin.test.assertEquals(25, f.state.ui.value.settings.weekGoalHours)
    }

    @Test
    fun noPlanLayoutRow() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        onNodeWithText("Planlayout").assertDoesNotExist()
    }

    @Test
    fun uiScaleApplied() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Oberflächengröße")
        click("115 %")
        waitFor { f.state.ui.value.settings.uiScale == 1.15f }
    }

    /** Bastian 22.11.2026: a folder switch asks first; cancel keeps everything. */
    @Test
    fun folderSwitchAsksFirst() = runComposeUiTest {
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS })
        open(f)
        scrollTo("Ordner auf dem Share")
        field("Ordner auf dem Share").performTextReplacement("Anderer-Ordner")
        val saves = onAllNodes(hasText("Speichern") and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().size
        click("Speichern", saves - 1)   // the sync section's button (other sections have their own)
        onNodeWithText("Sync-Ordner wechseln?").assertExists()
        onNodeWithText("Abbrechen").performClick()
        kotlin.test.assertEquals("DayWork", f.state.ui.value.settings.syncFolder)
        click("Speichern", saves - 1)
        onNodeWithText("Ordner wechseln").performClick()
        waitFor { f.state.ui.value.settings.syncFolder == "Anderer-Ordner" }
    }

    /** A login that is not complete must not change the folder: that would drop the other devices' copies. */
    @Test
    fun incompleteLoginChangesNoFolder() = runComposeUiTest {
        val f = UiFixture()
        open(f)
        scrollTo("Ordner auf dem Share")
        field("Ordner auf dem Share").performTextReplacement("Anderer-Ordner")
        val saves = onAllNodes(hasText("Speichern") and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().size
        click("Speichern", saves - 1)
        waitFor { f.state.ui.value.message == de.daywork.app.state.UserMessage.INVALID_INPUT }
        onAllNodes(hasText("Sync-Ordner wechseln?")).fetchSemanticsNodes().let { check(it.isEmpty()) }
        kotlin.test.assertEquals("DayWork", f.state.ui.value.settings.syncFolder)
    }

    @Test
    fun dataFallbackIsShown() = runComposeUiTest {
        val f = UiFixture()
        f.state.notifyDataFallback()
        waitFor { f.state.ui.value.message == de.daywork.app.state.UserMessage.DATA_FALLBACK }
        open(f)
        onNodeWithText("Neben DayWork.exe lassen sich keine Daten speichern", substring = true).performScrollTo().assertExists()
    }

    // ---- sync target drop-down ----

    private class FakeSmbFields : de.daywork.app.ui.settings.sync.TargetFields {
        @androidx.compose.runtime.Composable
        override fun Content() { androidx.compose.material3.Text("Server und Freigabe") }
        override fun draft(): (de.daywork.app.settings.SyncCredentials?) -> de.daywork.app.settings.SyncCredentials? =
            { de.daywork.app.settings.SyncCredentials.Smb("nas", "daten", "", "anna", "pw") }
        override fun saved() = Unit
    }

    private val twoTargets = listOf(de.daywork.app.ui.settings.sync.targetEntries.first()) + de.daywork.app.ui.settings.sync.TargetEntry(
        de.daywork.app.settings.SyncTarget.SMB, de.daywork.app.generated.resources.Res.string.settings_desktop,
    ) { _, _ -> FakeSmbFields() }

    private fun androidx.compose.ui.test.ComposeUiTest.sync(f: UiFixture) = show(500, 1400) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) { de.daywork.app.ui.settings.SyncSection(f.state.ui.collectAsStateValue(), f.state, twoTargets) }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.choose(from: String, to: String) {
        onNode(androidx.compose.ui.test.hasContentDescription("Sync-Ziel: $from")).performClick()
        onAllNodes(hasText(to)).let { it[it.fetchSemanticsNodes().size - 1].performClick() }
    }

    @Test
    fun savedNextcloudIsSelected() = runComposeUiTest {
        sync(UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS }))
        onNode(androidx.compose.ui.test.hasContentDescription("Sync-Ziel: Nextcloud / WebDAV")).assertExists()
        onNodeWithText(TEST_CREDS.baseUrl).assertExists()
    }

    @Test
    fun dropDownShowsFieldsOfTheTargetAndKeepsTypedText() = runComposeUiTest {
        sync(UiFixture())
        field("Ziel-URL").performTextReplacement("https://x.example/")
        choose("Nextcloud / WebDAV", "Desktop")
        onNodeWithText("Server und Freigabe").assertExists()
        onAllNodes(hasText("Ziel-URL", substring = true)).fetchSemanticsNodes().let { check(it.isEmpty()) }
        choose("Desktop", "Nextcloud / WebDAV")
        onNodeWithText("https://x.example/").assertExists()
    }

    @Test
    fun choosingATargetSavesNothingYet() = runComposeUiTest {
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS })
        sync(f)
        choose("Nextcloud / WebDAV", "Desktop")
        waitForIdle()
        assertEquals<Any?>(TEST_CREDS, f.secrets.stored)
        check(f.state.ui.value.sync.configured)
        click("Speichern")
        // Another place: ask first, nothing happens before.
        waitFor { onAllNodes(hasText("Sync-Ziel wechseln?")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals<Any?>(TEST_CREDS, f.secrets.stored)
        onNodeWithText("Ziel wechseln").performClick()
        waitFor { f.secrets.stored is de.daywork.app.settings.SyncCredentials.Smb }
        waitFor { onAllNodes(hasText("Sync-Ziel wechseln?")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun savingWithoutNewPasswordKeepsTheStoredOne() = runComposeUiTest {
        val f = UiFixture(secrets = MemorySecretStore().also { it.stored = TEST_CREDS })
        sync(f)
        click("ändern")
        field("Benutzer", exact = true).performTextReplacement("bea")
        click("Speichern")
        waitFor { (f.secrets.stored as? de.daywork.app.settings.SyncCredentials.WebDav)?.user == "bea" }
        assertEquals<Any?>(TEST_CREDS.copy(user = "bea"), f.secrets.stored)
    }

    // ---- SMB ----

    private fun androidx.compose.ui.test.ComposeUiTest.smb(f: UiFixture) {
        show(500, 1400) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                de.daywork.app.ui.settings.SyncSection(f.state.ui.collectAsStateValue(), f.state)
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.fill(server: String, share: String, user: String, password: String) {
        choose("Nextcloud / WebDAV", "Netzwerkfreigabe (SMB)")
        field("Server").performTextReplacement(server)
        field("Freigabe", exact = true).performTextReplacement(share)
        field("Benutzer", exact = true).performTextReplacement(user)
        field("Passwort", exact = true).performTextReplacement(password)
    }

    @Test
    fun smbAddressIsSplit() {
        for ((t, e) in mapOf(
            "nas" to ("nas" to ""), " nas:1445 " to ("nas:1445" to ""), "\\\\nas\\daten" to ("nas" to "daten"), "\\\\nas\\daten\\team\\" to ("nas" to "daten/team"),
            "smb://192.168.1.10/daten" to ("192.168.1.10" to "daten"), "SMB://nas/daten/team" to ("nas" to "daten/team"), "//nas/daten" to ("nas" to "daten"), "" to ("" to ""),
        )) assertEquals(e, de.daywork.app.ui.settings.sync.splitSmbAddress(t), t)
    }

    @Test
    fun smbIsSaved() = runComposeUiTest {
        val f = UiFixture()
        smb(f)
        fill("\\\\nas\\daten", "", "FIRMA\\anna", "geheim")
        click("Speichern")
        waitFor { f.secrets.stored != null }
        assertEquals<Any?>(de.daywork.app.settings.SyncCredentials.Smb("nas", "daten", "FIRMA", "anna", "geheim"), f.secrets.stored)
        // Shown without the password, which can be kept.
        waitFor { onAllNodes(hasText("Passwort: •••• gespeichert")).fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodes(hasText("geheim", substring = true)).fetchSemanticsNodes().isEmpty())
        field("Benutzer", exact = true).performTextReplacement("bea")
        click("Speichern")
        waitFor { (f.secrets.stored as? de.daywork.app.settings.SyncCredentials.Smb)?.user == "bea" }
        assertEquals("geheim", (f.secrets.stored as de.daywork.app.settings.SyncCredentials.Smb).password)
        assertClickablesLabelled()
    }

    @Test
    fun incompleteSmbCannotBeSaved() = runComposeUiTest {
        val f = UiFixture()
        smb(f)
        fill("nas", "", "anna", "geheim")
        click("Speichern")
        waitFor { f.state.ui.value.message == de.daywork.app.state.UserMessage.INVALID_INPUT }
        assertEquals<Any?>(null, f.secrets.stored)
    }

    @Test
    fun smbConnectionResults() = runComposeUiTest {
        val f = UiFixture()
        smb(f)
        fill("nas", "daten", "anna", "geheim")
        for ((e, text) in listOf(
            RemoteException("x", offline = false, status = 401) to "Anmeldung abgelehnt: Benutzer, Passwort", RemoteException("x", offline = false, status = 404) to "Freigabe nicht gefunden",
            RemoteException("x", offline = true) to "Server nicht erreichbar", null to "Verbindung in Ordnung",
        )) {
            f.remote.failWith = e
            click("Verbindung testen")
            waitFor { onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test
    fun smbShareWithFolders() {
        val t = de.daywork.app.settings.SyncCredentials.Smb("nas", "daten/team", "", "anna", "pw").toTarget("DayWork")
        assertEquals("daten" to "team/DayWork", t.share to t.folder)
        assertEquals("daten" to "", de.daywork.app.settings.SyncCredentials.Smb("nas", "daten", "", "anna", "pw").toTarget("").let { it.share to it.folder })
    }
}
