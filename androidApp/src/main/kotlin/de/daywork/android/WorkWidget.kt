package de.daywork.android

import de.daywork.core.model.Place
import de.daywork.app.format.Texts
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import de.daywork.app.AndroidAppState
import de.daywork.app.platform.StatusSnapshot
import de.daywork.app.platform.WidgetButton
import de.daywork.app.platform.WidgetModel
import de.daywork.app.platform.chronometerBase
import de.daywork.app.platform.widgetModel

/** Home-screen widget (RemoteViews + system chronometer; no Glance, no service – spike decision). */
class WorkWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Render right away (spike: a new widget showed a placeholder until the app ran once).
        StatusRenderer.start(context)
        render(context, AndroidAppState.get(context).status.value)
    }

    override fun onEnabled(context: Context) {
        StatusRenderer.start(context)
        render(context, AndroidAppState.get(context).status.value)
    }

    companion object {
        fun render(context: Context, s: StatusSnapshot) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WorkWidget::class.java))
            if (ids.isEmpty()) return
            val f = AndroidAppState.get(context).ui.value.settings.hourFormat
            val m = widgetModel(s, f)
            fun of(layout: Int) = views(context, layout, s, m)
            // Android 12+: the launcher picks the largest layout that fits, so the content fills the widget.
            val v = if (Build.VERSION.SDK_INT >= 31) RemoteViews(
                mapOf(
                    SizeF(180f, 100f) to of(R.layout.widget_small), SizeF(180f, 150f) to of(R.layout.widget_medium),
                    SizeF(300f, 200f) to of(R.layout.widget_large), SizeF(300f, 280f) to of(R.layout.widget_huge),
                ),
            ) else of(R.layout.widget_medium)
            manager.updateAppWidget(ids, v)
        }

        internal fun views(context: Context, layout: Int, s: StatusSnapshot, m: WidgetModel): RemoteViews {
            val v = RemoteViews(context.packageName, layout)
            if (m.chronometer) {
                v.setViewVisibility(R.id.ist_chrono, View.VISIBLE)
                v.setViewVisibility(R.id.ist_text, View.GONE)
                v.setChronometer(R.id.ist_chrono, chronometerBase(s, SystemClock.elapsedRealtime(), kotlin.time.Clock.System.now()), null, true)
            } else {
                v.setViewVisibility(R.id.ist_chrono, View.GONE)
                v.setViewVisibility(R.id.ist_text, View.VISIBLE)
                v.setChronometer(R.id.ist_chrono, SystemClock.elapsedRealtime(), null, false)
                v.setTextViewText(R.id.ist_text, m.istText)
            }
            v.setTextViewText(R.id.soll_text, m.sollText)
            v.setTextViewText(R.id.diff_text, m.diffText)
            v.setTextColor(R.id.diff_text, if (m.diffPositive) 0xFF6FBF8E.toInt() else 0xFFE0906F.toInt())
            v.setTextViewText(R.id.week_text, m.weekLine)
            v.setTextViewText(R.id.month_text, m.monthLine)
            val texts = context.localized()
            for ((id, text, desc) in listOf(
                Triple(R.id.btn_start_office, Texts.start(Place.OFFICE), R.string.action_start_office_desc),
                Triple(R.id.btn_start_home, Texts.start(Place.HOME), R.string.action_start_home_desc),
                Triple(R.id.btn_stop, Texts.stop, R.string.action_stop_desc),
            )) {
                v.setTextViewText(id, text)
                v.setContentDescription(id, texts.getString(desc))
            }
            fun show(id: Int, on: Boolean) = v.setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
            v.setTextViewText(R.id.problem_text, s.protectionProblem?.let { "⚠ $it" }.orEmpty())
            val problem = s.protectionProblem != null
            show(R.id.problem_text, problem)
            // No height to spare: the small widget shows it beside today's Ist, the others instead of the month line.
            if (layout == R.layout.widget_small) {
                show(R.id.soll_text, !problem)
                show(R.id.diff_text, !problem)
                if (problem) show(R.id.month_text, false)   // the tablet's small widget has a month line, the phone's none
            } else show(R.id.month_text, !problem)
            show(R.id.btn_start_office, WidgetButton.START_OFFICE in m.buttons)
            show(R.id.btn_start_home, WidgetButton.START_HOME in m.buttons)
            show(R.id.btn_stop, WidgetButton.STOP in m.buttons)
            v.setOnClickPendingIntent(R.id.btn_start_office, WorkNotification.broadcast(context, ActionReceiver.START_OFFICE, 20))
            v.setOnClickPendingIntent(R.id.btn_start_home, WorkNotification.broadcast(context, ActionReceiver.START_HOME, 21))
            v.setOnClickPendingIntent(R.id.btn_stop, WorkNotification.broadcast(context, ActionReceiver.STOP, 22))
            v.setOnClickPendingIntent(R.id.widget_root, WorkNotification.openAppIntent(context))
            return v
        }
    }
}
