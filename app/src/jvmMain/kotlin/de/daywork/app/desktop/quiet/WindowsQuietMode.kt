package de.daywork.app.desktop.quiet

import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinUser

/**
 * Windows lets only apps unlocked by Microsoft switch "do not disturb" (FocusSessionManager is a limited access feature):
 * DayWork opens the system's page for it instead (Bastian, 25.11.2026).
 */
object WindowsQuietMode : QuietMode {
    const val PAGE = "ms-settings:quiethours"
    override val support = QuietSupport.MANUAL
    override fun on() = Unit
    override fun off() = Unit
    override fun close() = Unit

    fun openSettings() {
        runCatching { Shell32.INSTANCE.ShellExecute(null, "open", PAGE, null, null, WinUser.SW_SHOWNORMAL) }
            .onFailure { System.err.println("DayWork: settings page: ${it::class.simpleName}: ${it.message}") }
    }
}
