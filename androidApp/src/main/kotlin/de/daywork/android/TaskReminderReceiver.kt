package de.daywork.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import de.daywork.app.AndroidAppState
import de.daywork.app.format.Format
import de.daywork.core.command.DueReminder
import de.daywork.core.command.TaskReminders
import kotlin.time.Clock

/** Reminder before a planned task: an exact alarm, as for an appointment. Each reminder once. */
class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        StatusRenderer.start(context)
        refresh(context)
    }

    companion object {
        const val CHANNEL = "planned"
        const val EXTRA_TASK = "task"
        const val EXTRA_DATE = "date"
        const val EXTRA_NOTIFICATION = "notification"
        private const val SHOWN = "shown"

        private fun pending(context: Context) = PendingIntent.getBroadcast(
            context, 50, Intent(context, TaskReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Posts what is due and plans the next alarm; call after every change, boot, time or zone change. */
        @Synchronized
        fun refresh(context: Context) {
            val ui = AndroidAppState.get(context).ui.value
            val now = Clock.System.now()
            val prefs = context.getSharedPreferences("planned-reminders", Context.MODE_PRIVATE)
            // One missed while the device was off, or brought late by a sync, is shown as long as its start is still ahead.
            val shown = prefs.getStringSet(SHOWN, null).orEmpty()
            val due = TaskReminders.open(ui.projection, now, ui.zone, shown)
            if (due.isNotEmpty()) {
                due.forEach { post(context, it, ui.settings.clock24h) }
                prefs.edit().putStringSet(SHOWN, TaskReminders.prune(shown, now) + due.map { it.key }).apply()
            }
            val am = context.getSystemService(AlarmManager::class.java)
            val next = TaskReminders.next(ui.projection, now, ui.zone)
            if (next == null) {
                am.cancel(pending(context))
                return
            }
            val at = next.at.toEpochMilliseconds()
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
        }

        private fun post(context: Context, r: DueReminder, clock24h: Boolean) {
            WorkNotification.ensureChannels(context)
            val t = r.task.task
            val id = 1000 + (r.key.hashCode() and 0xFFFFFF)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(context, id, MainActivity.taskIntent(context, t.id.value, t.date, focus = false), flags)
            // No broadcast in between: Android 12+ refuses activities started from a notification's receiver.
            val focus = PendingIntent.getActivity(
                context, id, MainActivity.taskIntent(context, t.id.value, t.date, focus = true).putExtra(EXTRA_NOTIFICATION, id), flags,
            )
            // Screen off or locked: switches the screen on and shows the reminder over the lock screen (like an alarm clock).
            val fullScreen = PendingIntent.getActivity(context, id, ReminderActivity.intent(context, t.id.value, t.date, id), flags)
            val n = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_work)
                .setContentTitle(t.title)
                .setContentText(Format.timeRange(r.time.start, r.time.end, clock24h))
                // The system counts down to the start.
                .setShowWhen(true).setWhen(r.start.toEpochMilliseconds()).setUsesChronometer(true).setChronometerCountDown(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setTimeoutAfter((r.end - Clock.System.now()).inWholeMilliseconds.coerceAtLeast(60_000))
                .setAutoCancel(true)
                .setContentIntent(open)
                .setFullScreenIntent(fullScreen, true)
                .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_stat_work), context.localized().getString(R.string.action_focus), focus).build())
                .build()
            try {
                context.getSystemService(NotificationManager::class.java).notify(id, n)
            } catch (e: SecurityException) {
                // notifications not allowed
            }
            // The lock-screen reminder is in front: show the newer one there (the app is visible, so it may start it).
            if (ReminderActivity.visible) runCatching { context.startActivity(ReminderActivity.intent(context, t.id.value, t.date, id)) }
        }
    }
}
