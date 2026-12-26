package de.daywork.app

import de.daywork.app.format.resolveLanguage
import de.daywork.app.platform.deviceLanguageTag
import de.daywork.app.platform.ProvideLanguage
import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import de.daywork.app.desktop.AlreadyRunning
import androidx.compose.runtime.LaunchedEffect
import de.daywork.app.desktop.CloseAction
import de.daywork.app.desktop.systemAutostart
import de.daywork.app.desktop.tray.AwtTray
import de.daywork.app.desktop.tray.SniTray
import de.daywork.app.desktop.tray.Tray
import de.daywork.app.desktop.tray.TrayActions
import de.daywork.core.model.Place
import de.daywork.app.desktop.quiet.NoQuietMode
import de.daywork.app.desktop.quiet.PlasmaQuietMode
import de.daywork.app.desktop.quiet.QuietController
import de.daywork.app.desktop.quiet.QuietMode
import de.daywork.app.desktop.quiet.QuietSupport
import de.daywork.app.desktop.quiet.WindowsQuietMode
import de.daywork.app.format.Texts
import de.daywork.app.state.UserMessage
import de.daywork.app.desktop.ReminderPopup
import de.daywork.app.platform.TaskReminderCenter
import de.daywork.app.ui.tasks.rememberTicking
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import de.daywork.app.desktop.DesktopOptionsImpl
import de.daywork.app.desktop.WindowController
import de.daywork.app.desktop.InstanceLock
import de.daywork.app.desktop.chooseDataRoot
import de.daywork.app.desktop.dataRoot
import de.daywork.app.desktop.lockFile
import de.daywork.app.secrets.desktopSecretStore
import de.daywork.app.settings.SettingsStore
import de.daywork.app.state.AppState
import de.daywork.app.ui.ShellKeys
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.core.AppInfo
import de.daywork.core.store.LocalDevice
import androidx.compose.runtime.DisposableEffect
import java.awt.Dimension
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import de.daywork.app.desktop.AppWindowIcon
import de.daywork.app.desktop.RememberWindow
import de.daywork.app.desktop.WINDOW_MIN_H
import de.daywork.app.desktop.WINDOW_MIN_W
import de.daywork.app.desktop.rememberSavedWindowState
import de.daywork.app.desktop.tray.TrayMenuWindow
import de.daywork.app.desktop.tray.trayCorner
import de.daywork.app.desktop.usableScreens
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.InetAddress
import java.nio.file.Files
import kotlin.system.exitProcess
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path

fun main(args: Array<String>) {
    val os = System.getProperty("os.name")
    val env = System.getenv()
    val props = mapOf("daywork.dataDir" to System.getProperty("daywork.dataDir"), "jpackage.app-path" to System.getProperty("jpackage.app-path"))
    val data = chooseDataRoot(props, env, os)
    val dir = data.path
    Files.createDirectories(dir)
    val root = Path(dir.toString())
    // First of all: only one DayWork per user account (Bastian, 22.11.2026).
    val lock = InstanceLock.tryAcquire(lockFile(env, os))
    if (lock == null) {
        val language = resolveLanguage(SettingsStore(root).load().language, deviceLanguageTag())
        application {
            Window(
                onCloseRequest = ::exitApplication, title = AppInfo.NAME, resizable = false,
                state = rememberWindowState(size = DpSize(420.dp, 200.dp)),
                onKeyEvent = { if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.Escape)) { exitApplication(); true } else false },
            ) { AppWindowIcon(window); ProvideLanguage(language) { DayWorkTheme(dark = isSystemInDarkTheme()) { AlreadyRunning(::exitApplication) } } }
        }
        exitProcess(0)
    }
    val host = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "PC"
    val platform = if (os.startsWith("Windows", ignoreCase = true)) "windows" else "linux"
    val device = LocalDevice.loadOrCreate(root, host, platform)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val google = de.daywork.app.desktop.DesktopGoogleSignIn(de.daywork.app.desktop.bundledGoogleClient()) { url -> de.daywork.app.desktop.openInBrowser(url) }
    var quit: () -> Unit = {}
    val updater = de.daywork.app.desktop.update.desktopInstaller(props, env, os, ProcessHandle.current().pid(), exit = { quit() })
    val state = AppState(root, device, SettingsStore(root), desktopSecretStore(dir, os, dataRoot(emptyMap(), env - "DAYWORK_DATA_DIR", os)), Clock.System, scope, googleSignIn = google, updatePlatform = updater)
    state.startTicker()
    if (data.fallback) state.notifyDataFallback()
    val autostart = "--autostart" in args
    lateinit var windows: WindowController
    val trayMenuAt = MutableStateFlow<java.awt.Point?>(null)
    val actions = TrayActions(
        startOffice = { state.start(Place.OFFICE) }, startHome = { state.start(Place.HOME) }, stop = { state.stop() },
        syncNow = { state.syncNow() }, toggleWindow = { windows.toggle() }, quit = { quit() },
        trayLost = { windows.trayLost() }, trayBack = { windows.trayBack() },
        openMenu = { keyboard ->
            trayMenuAt.value = if (keyboard) trayCorner(usableScreens()) else java.awt.MouseInfo.getPointerInfo()?.location
        },
    )
    val tray: Tray? = if (platform == "linux") SniTray.tryStart(actions) else AwtTray.tryStart(actions)
    windows = WindowController(trayAvailable = tray != null, autostart = autostart)
    if (tray != null) scope.launch {
        combine(state.status, windows.visible) { s, v -> s to v }.collect { (s, v) -> tray.update(s, v) }
    }
    // Mini window (spec 7.4): only via "Minimiert darstellen" while a task timer runs.
    val mini = de.daywork.app.desktop.MiniController(onClosed = { windows.show() })
    // Asking the desktop can take many seconds (no or a slow session bus): never while the window waits.
    val quietMode = MutableStateFlow<QuietMode>(if (platform == "linux") NoQuietMode else WindowsQuietMode)
    val quiet = MutableStateFlow<QuietController?>(null)
    scope.launch(Dispatchers.IO) {
        if (platform == "linux") PlasmaQuietMode.tryStart { Texts.workFocused }?.let { quietMode.value = it }
        quiet.value = QuietController(quietMode.value) { state.notify(UserMessage.QUIET_FAILED) }
    }
    scope.launch {
        combine(quiet, combine(mini.task, state.ui) { task, u ->
            Triple(task != null, task != null && u.runningTimer?.task == task, u.settings.quietWithMini)
        }.distinctUntilChanged()) { q, t -> q to t }.collect { (q, t) -> q?.update(t.first, t.second, t.third) }
    }
    // Reminders before planned tasks: also while the main window is hidden.
    val reminders = TaskReminderCenter(
        Clock.System, load = { state.ui.value.settings.shownReminders },
        save = { keys -> state.updateSettings { it.copy(shownReminders = keys) } },
    )
    scope.launch {
        while (true) {
            val u = state.ui.value
            runCatching { reminders.tick(u.projection, u.zone) }.onFailure { System.err.println("DayWork: reminders: ${it::class.simpleName}: ${it.message}") }
            delay(10.seconds)
        }
    }
    val desktop = DesktopOptionsImpl(quiet = { quietMode.value.support == QuietSupport.FULL }, tray = { tray != null }, autostart = systemAutostart(os, env, props), onQuit = { quit() }, onMini = {
        state.ui.value.runningTask?.let { mini.show(it.id); windows.hide() }
    })
    scope.launch {
        state.ui.collect { u -> mini.task.value?.let { id -> mini.onRunning(u.runningTimer?.task == id) } }
    }
    application {
        quit = { quiet.value?.close(); tray?.close(); lock.close(); exitApplication() }
        val windowState = rememberSavedWindowState(state.ui.value.settings)
        val visible by windows.visible.collectAsState()
        val keys = remember { ShellKeys() }
        val files = remember { de.daywork.app.desktop.DesktopFilePort() }
        val miniTask by mini.task.collectAsState()
        val ui by state.ui.collectAsState()
        val running = miniTask != null && ui.runningTimer?.task == miniTask
        val dark = when (ui.settings.themeMode) {
            de.daywork.app.settings.ThemeMode.SYSTEM -> isSystemInDarkTheme()
            de.daywork.app.settings.ThemeMode.DARK -> true
            de.daywork.app.settings.ThemeMode.LIGHT -> false
        }
        val menuAt by trayMenuAt.collectAsState()
        menuAt?.let { at ->
            val status by state.status.collectAsState()
            key(at) { TrayMenuWindow(at, status, visible, dark, onAction = actions::run) { trayMenuAt.value = null } }
        }
        val dueReminders by reminders.active.collectAsState()
        if (dueReminders.isNotEmpty()) ReminderPopup(
            dueReminders, ui, rememberTicking(ui.now, active = true), dark,
            onOpen = { r -> reminders.close(r); windows.show(); state.requestTask(r.task) }, onClose = { r -> reminders.close(r) },
            // Like "Minimiert darstellen": only the mini window with the running time (without a tray the main window stays).
            onFocus = { r -> reminders.close(r); scope.launch { state.startFocus(r.task).await()?.let { id -> mini.show(id); windows.hide() } } },
        )
        miniTask?.let { id -> ui.quests.task(id) }?.let { t ->
            val current = t
            de.daywork.app.desktop.MiniWindow(
                ui, current, running, dark,
                onPause = { mini.pause(); state.stopTimer() },
                onResume = { mini.resume(); state.startTimer(de.daywork.core.recurrence.DayTask(current, false)) },
                onStop = { state.stopTimer(); mini.stop() },
                onOpenMain = { mini.close() },
                onQuietSettings = if (quietMode.value.support == QuietSupport.MANUAL) WindowsQuietMode::openSettings else null,
                onMoved = { x, y -> state.updateSettings { it.copy(miniX = x, miniY = y) } },
            )
        }
        Window(
            onKeyEvent = { keys.handle(it) },
            onCloseRequest = {
                when (windows.onCloseRequest()) {
                    CloseAction.HIDE -> Unit
                    CloseAction.MINIMIZE -> windowState.isMinimized = true
                }
            },
            visible = visible, title = AppInfo.NAME, state = windowState,
        ) {
            AppWindowIcon(window)
            RememberWindow(windowState) { change -> state.updateSettings(change) }
            window.minimumSize = Dimension(WINDOW_MIN_W, WINDOW_MIN_H)
            LaunchedEffect(visible) { if (visible) { windowState.isMinimized = false; window.toFront() } }
            // Window back in front (e.g. the next morning): ask about a forgotten stop, catch up on sync.
            DisposableEffect(window) {
                val listener = object : WindowAdapter() {
                    override fun windowGainedFocus(e: WindowEvent?) = state.onResume()
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            CompositionLocalProvider(LocalUriHandler provides remember { de.daywork.app.desktop.BrowserUriHandler(onOpened = { state.notify(UserMessage.BROWSER_OPENED) }) }) {
                App(state, dir.toString(), desktop, keys, files)
            }
        }
    }
}
