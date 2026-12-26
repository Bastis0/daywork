package de.daywork.app.desktop

import de.daywork.core.model.EntityId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * When the mini window is shown. It stays while its task's timer runs or is paused here; "Fortsetzen" keeps it open
 * until the timer runs again. A stop elsewhere (not paused here) closes it; [onClosed] then brings back the main window.
 */
class MiniController(private val onClosed: () -> Unit = {}) {
    private val _task = MutableStateFlow<EntityId?>(null)
    val task: StateFlow<EntityId?> = _task.asStateFlow()
    @Volatile private var holding = false   // paused here, or resumed and waiting for the timer to run
    @Volatile private var lastRunning = false

    fun show(task: EntityId) { _task.value = task; holding = false; lastRunning = true }
    fun pause() { holding = true }
    fun resume() { holding = true }

    fun stop() { close() }

    /** The task's timer state changed (from the app state). */
    fun onRunning(running: Boolean) {
        if (_task.value == null) return
        // Only a fresh start ends a pause; a late "still running" state right after Pause must not.
        if (running && !lastRunning) holding = false
        lastRunning = running
        if (!running && !holding) close()
    }

    fun close() {
        if (_task.value == null) return
        _task.value = null
        holding = false
        onClosed()
    }
}
