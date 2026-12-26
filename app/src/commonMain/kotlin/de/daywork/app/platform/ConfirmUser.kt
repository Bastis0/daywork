package de.daywork.app.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** Asks that the person at the device is its owner (Android: fingerprint or screen lock). false: not confirmed. */
fun interface ConfirmUser {
    suspend fun confirm(reason: String): Boolean

    /** False: there is nobody to ask, so what stands behind the question need not close in the background. */
    val asks: Boolean get() = true
}

/** Without a platform implementation (desktop) everything is confirmed. */
val LocalConfirmUser = staticCompositionLocalOf<ConfirmUser> {
    object : ConfirmUser {
        override suspend fun confirm(reason: String) = true
        override val asks get() = false
    }
}
