package de.daywork.app.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CloseAction { HIDE, MINIMIZE }

/**
 * Visibility of the main window. With a tray icon closing hides the window (only "Beenden" quits); without one it
 * minimizes. Autostart (`--autostart`) starts hidden, but only when there is a tray to bring it back.
 */
class WindowController(trayAvailable: Boolean, autostart: Boolean) {
    @Volatile private var tray = trayAvailable
    private val _visible = MutableStateFlow(!(autostart && trayAvailable))
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun show() { _visible.value = true }
    fun hide() { if (tray) _visible.value = false }
    fun toggle() { if (_visible.value) hide() else show() }

    fun onCloseRequest(): CloseAction = if (tray) { _visible.value = false; CloseAction.HIDE } else CloseAction.MINIMIZE

    /** The tray host went away (e.g. plasmashell gone): never leave the user without window and icon. */
    fun trayLost() { tray = false; _visible.value = true }

    fun trayBack() { tray = true }
}
