package de.daywork.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import de.daywork.app.AndroidAppState
import de.daywork.app.format.Format
import de.daywork.app.platform.nextReminderAt
import de.daywork.app.platform.reminderKey
import de.daywork.app.platform.reminderMarker
import de.daywork.app.platform.remindersToPost
import de.daywork.core.command.Reminder
import de.daywork.core.command.Reminders
import kotlin.time.Clock

/**
 * "Arbeitest du noch?" (spec 5.4). Inexact alarm (no exact-alarm permission): may come a few minutes late.
 * The state is checked again when the alarm fires; afterwards the next alarm is planned.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        StatusRenderer.start(context)
        postDue(context)
        schedule(context, force = true)
    }

    fun post(context: Context, r: Reminder, lateHour: String, maxText: String) {
        WorkNotification.ensureChannels(context)
        val texts = context.localized()
        val text = if (r == Reminder.StillWorkingLate) texts.getString(R.string.reminder_late, lateHour)
        else texts.getString(R.string.reminder_long, maxText)
        val stop = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stop), texts.getString(R.string.action_stop),
            WorkNotification.broadcast(context, ActionReceiver.STOP, 30),
        ).build()
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_work)
            .setContentTitle(texts.getString(R.string.reminder_title))
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(WorkNotification.openAppIntent(context))
            .addAction(stop)
            .build()
        try {
            context.getSystemService(NotificationManager::class.java).notify(ID, n)
        } catch (e: SecurityException) {
            // notifications not allowed: the in-app banner still asks
        }
    }

    companion object {
        const val CHANNEL = "reminders"
        private const val ID = 2

        private fun pending(context: Context) = PendingIntent.getBroadcast(
            context, 40, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        @Volatile private var lastKey: String? = null

        /** Posts due reminders that were not shown yet; remembers them across process restarts. */
        fun postDue(context: Context) {
            val ui = AndroidAppState.get(context).ui.value
            val running = ui.running ?: return
            val now = Clock.System.now()
            val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
            val posted = prefs.getStringSet("posted", emptySet()).orEmpty()
            val due = Reminders.check(ui.projection, now, ui.zone, ui.settings.reminderSettings())
            val toPost = remindersToPost(running, due, posted, now, ui.zone)
            if (toPost.isEmpty()) return
            ReminderReceiver().post(context, toPost.first(), ui.settings.lateHour, Format.duration(ui.settings.maxContinuousMinutes, ui.settings.hourFormat))
            val today = now.toString().take(10)
            val keep = posted.filter { it.endsWith(today) || it.substringAfterLast('|') >= today }.toSet()
            prefs.edit().putStringSet("posted", keep + toPost.map { reminderMarker(running, it, now, ui.zone) }).apply()
        }

        /** Plans the next reminder for the running section, or cancels it; [force] after an alarm fired. */
        fun schedule(context: Context, force: Boolean = false) {
            val ui = AndroidAppState.get(context).ui.value
            val key = reminderKey(ui.running, ui.settings, Clock.System.now(), ui.zone)
            if (!force && key == lastKey) return
            lastKey = key
            // A due reminder whose alarm got replaced (process restart) is posted now instead of being lost.
            postDue(context)
            val am = context.getSystemService(AlarmManager::class.java)
            val at = nextReminderAt(ui.running, ui.settings, Clock.System.now(), ui.zone)
            if (at == null) {
                am.cancel(pending(context))
                if (ui.running == null) context.getSystemService(NotificationManager::class.java).cancel(ID)
            } else {
                // Window of 10 min, no exact-alarm permission needed (an inexact alarm was observed with a 1 h window).
                am.setWindow(AlarmManager.RTC_WAKEUP, at.toEpochMilliseconds(), 10 * 60_000L, pending(context))
            }
        }
    }
}
