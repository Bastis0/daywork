package de.daywork.app.platform

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

private val secured = java.util.WeakHashMap<android.view.Window, Int>()

@Composable
actual fun SecureWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        // The settings are a dialog with a window of its own.
        val window = (view.parent as? DialogWindowProvider)?.window ?: (view.context as? Activity)?.window
        window?.let {
            secured[it] = (secured[it] ?: 0) + 1
            it.addFlags(FLAG_SECURE)
        }
        onDispose {
            window?.let {
                // Several callers may share a window (password fields): the last one clears the flag.
                val left = (secured[it] ?: 1) - 1
                if (left > 0) secured[it] = left else {
                    secured.remove(it)
                    it.clearFlags(FLAG_SECURE)
                }
            }
        }
    }
}
