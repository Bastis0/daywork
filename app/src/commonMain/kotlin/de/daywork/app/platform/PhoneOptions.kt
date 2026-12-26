package de.daywork.app.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

/** Android-only switches for the settings screen; null on the desktop. */
interface PhoneOptions {
    /** Reminders may switch the screen on (full-screen notifications; Android 14+ asks the user, below always true). */
    val fullScreenAllowed: StateFlow<Boolean>

    /** Opens the system page where the user allows it. */
    fun allowFullScreen()
}

val LocalPhone = staticCompositionLocalOf<PhoneOptions?> { null }
