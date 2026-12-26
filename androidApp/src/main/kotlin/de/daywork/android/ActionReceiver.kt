package de.daywork.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.daywork.app.AndroidAppState
import de.daywork.core.model.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Start/stop from notification and widget, also when the app process was dead. Separate idempotent actions (never a
 * toggle); keeps the process alive until the action is saved locally (≤ 9 s), the upload continues afterwards.
 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = AndroidAppState.get(context)
        StatusRenderer.start(context)
        val saved = when (intent.action) {
            START_OFFICE -> state.start(Place.OFFICE)
            START_HOME -> state.start(Place.HOME)
            STOP -> state.stop()
            RESTORE -> { StatusRenderer.renderNow(context); return }
            else -> return
        }
        val pending = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(9_000) { saved.await() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val START_OFFICE = "de.daywork.action.START_OFFICE"
        const val START_HOME = "de.daywork.action.START_HOME"
        const val STOP = "de.daywork.action.STOP"
        const val RESTORE = "de.daywork.action.RESTORE_NOTIFICATION"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun intent(context: Context, action: String) = Intent(context, ActionReceiver::class.java).setAction(action)
    }
}
