package de.daywork.android

import android.content.Context
import de.daywork.app.AndroidAppState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps notification, widget, reminder alarm and background sync in line with the app state. Started from every
 * entry point (activity, receivers, widget, worker) because there is no Application class; idempotent.
 */
object StatusRenderer {
    @Volatile private var channelLanguage: de.daywork.app.format.Language? = null
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(context: Context) {
        val app = context.applicationContext
        if (!started.compareAndSet(false, true)) return
        val state = AndroidAppState.get(app)
        WorkNotification.ensureChannels(app)
        scope.launch {
            state.status.collect { s -> render(app, s) }
        }
        scope.launch {
            // Settings and credentials decide the background sync, independent of the status snapshot.
            state.ui.collect { SyncWorker.schedule(app) }
        }
        scope.launch {
            // Also after every sync: another device may have planned or finished something.
            state.ui.map { Triple(it.projection.quests, it.zone, it.settings.clock24h) }.distinctUntilChanged().collect { TaskReminderReceiver.refresh(app) }
        }
        scope.launch {
            // Focus widget: today's tasks, the running timer, the date (midnight) and the language.
            state.ui.map { listOf(it.quests, it.runningTimer, it.today.date, it.settings.term, de.daywork.app.format.Format.language) }
                .distinctUntilChanged().collect { FocusWidget.render(app) }
        }
    }

    fun renderNow(context: Context) = render(context.applicationContext, AndroidAppState.get(context).status.value)

    private fun render(context: Context, s: de.daywork.app.platform.StatusSnapshot) {
        if (s.language != channelLanguage) {
            WorkNotification.ensureChannels(context)   // renames the channels in the system settings
            channelLanguage = s.language
        }
        WorkNotification.render(context, s)
        WorkWidget.render(context, s)
        ReminderReceiver.schedule(context)
        onRender.forEach { it(context, s) }
    }

    /** Further renderers (widget, reminders, background sync) register here. */
    internal val onRender = mutableListOf<(Context, de.daywork.app.platform.StatusSnapshot) -> Unit>()
}
