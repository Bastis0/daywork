package de.daywork.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.platform.LocalPhone
import de.daywork.app.platform.PhoneOptions
import de.daywork.app.ui.settings.SettingsScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow

/** Android: reminders switch the screen on only with the full-screen permission (plan 10, task 2). */
@OptIn(ExperimentalTestApi::class)
class PhoneSettingsTest {
    private class FakePhone(allowed: Boolean) : PhoneOptions {
        override val fullScreenAllowed = MutableStateFlow(allowed)
        var asked = 0
        override fun allowFullScreen() { asked++ }
    }

    private val hint = "Erinnerungen können den Bildschirm nicht einschalten."

    @Test
    fun fullScreenHintOnlyWhenNotAllowed() = runComposeUiTest {
        val f = UiFixture()
        val phone = FakePhone(false)
        show(500, 900) { CompositionLocalProvider(LocalPhone provides phone) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} } }
        onNodeWithText(hint).performScrollTo().assertExists()
        onNodeWithText("Erlauben").performScrollTo().performClick()
        assertEquals(1, phone.asked)
        phone.fullScreenAllowed.value = true
        waitForIdle()
        onNodeWithText(hint).assertDoesNotExist()
    }

    @Test
    fun noHintOnTheDesktop() = runComposeUiTest {
        val f = UiFixture()
        show(500, 900) { SettingsScreen(f.state.ui.collectAsStateValue(), f.state, "/tmp/x") {} }
        onNodeWithText(hint).assertDoesNotExist()
    }
}
