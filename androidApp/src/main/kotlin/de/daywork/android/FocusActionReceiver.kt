package de.daywork.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.daywork.app.AndroidAppState
import de.daywork.core.command.TaskReminders
import de.daywork.core.model.EntityId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate

/**
 * Buttons of the focus widget. Separate idempotent actions (never a toggle). "Pausieren" stops the timer and remembers
 * the task for "Fortsetzen", like the focus view; "Stopp" forgets it.
 */
class FocusActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        StatusRenderer.start(app)
        val state = AndroidAppState.get(app)
        val ui = state.ui.value
        var afterSaved: () -> Unit = {}
        val saved: Deferred<*> = when (intent.action) {
            START -> {
                val id = intent.getStringExtra(TaskReminderReceiver.EXTRA_TASK) ?: return
                val date = runCatching { LocalDate.parse(intent.getStringExtra(TaskReminderReceiver.EXTRA_DATE).orEmpty()) }.getOrNull() ?: return
                val t = TaskReminders.find(ui.projection, EntityId(id), date) ?: return
                FocusWidget.setPaused(app, null)
                state.startFocus(t)
            }
            PAUSE -> {
                val running = ui.runningTimer ?: return
                // Remember it only once the timer has really stopped.
                afterSaved = { if (state.ui.value.runningTimer == null) FocusWidget.setPaused(app, running.task) }
                state.stopTimer()
            }
            RESUME -> {
                val id = FocusWidget.paused(app) ?: return
                val task = ui.quests.task(id)?.takeIf { !it.deleted && !it.done } ?: run { FocusWidget.setPaused(app, null); FocusWidget.render(app); return }
                FocusWidget.setPaused(app, null)
                state.startFocus(de.daywork.core.recurrence.DayTask(task, false))
            }
            STOP -> {
                FocusWidget.setPaused(app, null)
                state.stopTimer()
            }
            else -> return
        }
        val pending = goAsync()
        scope.launch {
            try {
                if (withTimeoutOrNull(9_000) { saved.await() } != null) afterSaved()
            } finally {
                // The paused id is not part of the app state: render now, not only on the next state change.
                FocusWidget.render(app)
                pending.finish()
            }
        }
    }

    companion object {
        const val START = "de.daywork.action.FOCUS_START"
        const val PAUSE = "de.daywork.action.FOCUS_PAUSE"
        const val RESUME = "de.daywork.action.FOCUS_RESUME"
        const val STOP = "de.daywork.action.FOCUS_STOP"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
