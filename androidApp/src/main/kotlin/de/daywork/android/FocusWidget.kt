package de.daywork.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import de.daywork.app.AndroidAppState
import de.daywork.app.format.Texts
import de.daywork.app.platform.FocusWidgetModel
import de.daywork.app.platform.focusWidgetModel
import de.daywork.app.platform.keepWidgetPause
import de.daywork.core.model.EntityId
import kotlin.time.Clock

/**
 * Second home-screen widget (plan 10): today's open tasks by topic with ▶, the running focus time with Pausieren and
 * Stopp, a paused one with Fortsetzen and Stopp. Below Android 12 only the focus time on top (no list).
 */
class FocusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        StatusRenderer.start(context)
        render(context)
    }

    override fun onEnabled(context: Context) {
        StatusRenderer.start(context)
        render(context)
    }

    companion object {
        private const val PREFS = "focus-widget"
        private const val PAUSED = "paused"

        fun paused(context: Context): EntityId? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PAUSED, null)?.let { EntityId(it) }

        fun setPaused(context: Context, task: EntityId?) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply { if (task == null) remove(PAUSED) else putString(PAUSED, task.value) }.apply()
        }

        @Synchronized
        fun render(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, FocusWidget::class.java))
            if (ids.isEmpty()) return
            val ui = AndroidAppState.get(context).ui.value
            val stored = paused(context)
            val paused = keepWidgetPause(stored, ui.runningTimer)
            if (paused != stored) setPaused(context, paused)
            val m = focusWidgetModel(ui.quests, ui.runningTimer, ui.today.date, paused)
            manager.updateAppWidget(ids, views(context, m))
        }

        private fun action(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            context, code, Intent(context, FocusActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun views(context: Context, m: FocusWidgetModel): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_focus)
            v.setTextViewText(R.id.focus_title, Texts.focusTitle)
            v.setOnClickPendingIntent(R.id.focus_title, WorkNotification.openAppIntent(context))
            fun show(id: Int, on: Boolean) = v.setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
            val head = m.head
            show(R.id.focus_head, head != null)
            when (head) {
                is FocusWidgetModel.Head.Running -> {
                    v.setTextViewText(R.id.head_task, head.title)
                    v.setTextColor(R.id.head_dot, head.color)
                    v.setTextViewText(R.id.head_topic, head.topic ?: Texts.focusOther)
                    val elapsed = (Clock.System.now() - head.since).inWholeMilliseconds.coerceAtLeast(0)
                    v.setChronometer(R.id.head_chrono, SystemClock.elapsedRealtime() - elapsed, null, true)
                    show(R.id.head_chrono, true); show(R.id.head_paused, false)
                    show(R.id.btn_pause, true); show(R.id.btn_resume, false)
                }
                is FocusWidgetModel.Head.Paused -> {
                    v.setTextViewText(R.id.head_task, head.title)
                    v.setTextColor(R.id.head_dot, head.color)
                    v.setTextViewText(R.id.head_topic, head.topic ?: Texts.focusOther)
                    v.setChronometer(R.id.head_chrono, SystemClock.elapsedRealtime(), null, false)
                    v.setTextViewText(R.id.head_paused, Texts.focusPaused)
                    show(R.id.head_chrono, false); show(R.id.head_paused, true)
                    show(R.id.btn_pause, false); show(R.id.btn_resume, true)
                }
                null -> v.setChronometer(R.id.head_chrono, SystemClock.elapsedRealtime(), null, false)
            }
            v.setTextViewText(R.id.btn_pause, Texts.focusPause)
            v.setTextViewText(R.id.btn_resume, Texts.focusResume)
            v.setTextViewText(R.id.btn_focus_stop, Texts.stop)
            v.setContentDescription(R.id.btn_focus_stop, Texts.focusStopDesc)
            v.setOnClickPendingIntent(R.id.btn_pause, action(context, FocusActionReceiver.PAUSE, 31))
            v.setOnClickPendingIntent(R.id.btn_resume, action(context, FocusActionReceiver.RESUME, 32))
            v.setOnClickPendingIntent(R.id.btn_focus_stop, action(context, FocusActionReceiver.STOP, 33))

            if (Build.VERSION.SDK_INT < 31) {
                show(R.id.focus_list, false); show(R.id.focus_empty, false)
                v.setOnClickPendingIntent(R.id.focus_root, WorkNotification.openAppIntent(context))
                return v
            }
            val empty = m.groups.isEmpty()
            show(R.id.focus_list, !empty); show(R.id.focus_empty, empty && head == null)
            v.setTextViewText(R.id.focus_empty, Texts.focusEmpty)
            val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(2)
            m.groups.forEachIndexed { gi, g ->
                val gv = RemoteViews(context.packageName, R.layout.widget_focus_group)
                gv.setTextViewText(R.id.group_name, g.topic ?: Texts.focusOther)
                gv.setTextColor(R.id.group_dot, g.color)
                items.addItem(-1L - gi, gv)
                for (r in g.rows) {
                    val rv = RemoteViews(context.packageName, R.layout.widget_focus_row)
                    rv.setTextViewText(R.id.row_title, r.title)
                    rv.setContentDescription(R.id.row_start, Texts.focusStart(r.title))
                    rv.setOnClickFillInIntent(
                        R.id.row_start,
                        Intent().putExtra(TaskReminderReceiver.EXTRA_TASK, r.task.value).putExtra(TaskReminderReceiver.EXTRA_DATE, r.date.toString()),
                    )
                    items.addItem((r.task.value + r.date).hashCode().toLong() and 0x7FFFFFFF, rv)
                }
            }
            v.setRemoteAdapter(R.id.focus_list, items.build())
            // The template must be mutable: each row fills in its task.
            v.setPendingIntentTemplate(
                R.id.focus_list,
                PendingIntent.getBroadcast(
                    context, 30, Intent(context, FocusActionReceiver::class.java).setAction(FocusActionReceiver.START),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            return v
        }
    }
}
