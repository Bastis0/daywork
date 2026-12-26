package de.daywork.app.platform

/** Desktop-only switches for the settings screen; null on Android. */
interface DesktopOptions {
    val trayAvailable: Boolean
    val autostartSupported: Boolean
    fun autostartEnabled(): Boolean
    fun setAutostart(enabled: Boolean): Result<Unit>

    /** Quit the app (the window close button only hides or minimizes). */
    fun quit()

    /** "Minimiert darstellen": main window off, only the mini window with the running task (spec 7.4). */
    /** "Nicht stören" of the system can be switched by DayWork. */
    val quietSupported: Boolean get() = false

    val miniWindowSupported: Boolean get() = false
    fun showMini() {}
}
