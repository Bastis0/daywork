package de.daywork.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import de.daywork.app.FakeClock
import de.daywork.app.FakeRemoteFs
import de.daywork.app.MemorySecretStore
import de.daywork.app.TempDir
import de.daywork.app.settings.DeviceSettings
import de.daywork.app.settings.SettingsStore
import de.daywork.app.state.AppState
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.core.model.DeviceId
import de.daywork.core.store.DeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** A real AppState (real dispatchers) on a temp folder, for Compose UI tests. */
class UiFixture(
    val remote: FakeRemoteFs = FakeRemoteFs(), val secrets: MemorySecretStore = MemorySecretStore(), val clock: FakeClock = FakeClock(),
    googleSignIn: de.daywork.app.platform.GoogleSignIn? = null,
) {
    val dir = TempDir()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(dir.path).also { it.save(DeviceSettings(zoneId = "Europe/Berlin")) }
    val state = AppState(
        dir.path, DeviceInfo(DeviceId("Test-PC_0001"), "Test-PC", "linux", "0.1.0"), settings, secrets, clock, scope,
        remoteFactory = { _, _ -> remote },
        googleSignIn = googleSignIn,
        protectionKdf = de.daywork.core.sync.crypto.KdfParams(memoryKiB = 64, iterations = 1),
    )
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.show(width: Int, height: Int = 800, content: @Composable () -> Unit) = setContent {
    DayWorkTheme(dark = true) { Box(Modifier.size(width.dp, height.dp)) { content() } }
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) = waitUntil(timeoutMillis = timeoutMs) { condition() }

/** Clickable nodes without text must have a content description (spec 9). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.assertClickablesLabelled() {
    val missing = onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()
        .filter { n ->
            val c = n.config
            fun has(k: androidx.compose.ui.semantics.SemanticsPropertyKey<*>) = c.contains(k)
            !has(SemanticsProperties.Text) && !has(SemanticsProperties.ContentDescription) &&
                n.children.none { it.config.contains(SemanticsProperties.Text) || it.config.contains(SemanticsProperties.ContentDescription) } &&
                c.getOrNull(SemanticsActions.OnClick)?.label.isNullOrEmpty()
        }
    check(missing.isEmpty()) { "clickable nodes without label: ${missing.map { it.boundsInRoot }}" }
}

@androidx.compose.runtime.Composable
fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateValue(): T = collectAsState().value

/** First node of the collection that is placed on screen. */
@OptIn(ExperimentalTestApi::class)
fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.onFirstVisible(): androidx.compose.ui.test.SemanticsNodeInteraction {
    val nodes = fetchSemanticsNodes()
    val i = nodes.indexOfFirst { it.boundsInRoot.height > 0 && it.boundsInRoot.top >= 0 }
    return get(if (i >= 0) i else 0)
}
