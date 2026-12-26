package de.daywork.app.desktop

import de.daywork.app.platform.DesktopOptions

/** Desktop switches; autostart is plugged in by task 10, quit by the application scope. */
class DesktopOptionsImpl(
    private val tray: () -> Boolean,
    private val autostart: Autostart? = null,
    private val onQuit: () -> Unit,
    private val onMini: (() -> Unit)? = null,
    private val quiet: () -> Boolean = { false },
) : DesktopOptions {
    override val quietSupported: Boolean get() = quiet()
    override val trayAvailable: Boolean get() = tray()
    override val autostartSupported: Boolean get() = autostart?.supported == true
    override fun autostartEnabled() = autostart?.enabled() == true
    override fun setAutostart(enabled: Boolean): Result<Unit> = autostart?.set(enabled) ?: Result.failure(IllegalStateException("not supported"))
    override fun quit() = onQuit()
    override val miniWindowSupported: Boolean get() = onMini != null
    override fun showMini() { onMini?.invoke() }
}

interface Autostart {
    val supported: Boolean
    fun enabled(): Boolean
    fun set(enabled: Boolean): Result<Unit>
}
