package de.daywork.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import de.daywork.app.platform.StatusSnapshot
import de.daywork.app.platform.chronometerWallBase
import de.daywork.app.platform.notificationText
import de.daywork.app.platform.notificationTitle
import kotlin.time.Clock

/** Ongoing notification while work runs; the system chronometer shows today's Ist live (no service needed). */
object WorkNotification {
    const val CHANNEL = "work"
    private const val ID = 1

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val texts = context.localized()
        nm.createNotificationChannel(NotificationChannel(CHANNEL, texts.getString(R.string.channel_work), NotificationManager.IMPORTANCE_LOW)
            .apply { description = texts.getString(R.string.channel_work_desc); setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(ReminderReceiver.CHANNEL, texts.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = texts.getString(R.string.channel_reminders_desc) })
        nm.createNotificationChannel(NotificationChannel(TaskReminderReceiver.CHANNEL, texts.getString(R.string.channel_planned), NotificationManager.IMPORTANCE_HIGH)
            .apply { description = texts.getString(R.string.channel_planned_desc) })
    }

    fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun broadcast(context: Context, action: String, request: Int): PendingIntent = PendingIntent.getBroadcast(
        context, request, ActionReceiver.intent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun render(context: Context, s: StatusSnapshot) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!s.running) {
            nm.cancel(ID)
            return
        }
        ensureChannels(context)
        val stop = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_stop), context.localized().getString(R.string.action_stop),
            broadcast(context, ActionReceiver.STOP, 10),
        ).build()
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_work)
            .setContentTitle(notificationTitle(s))
            .setContentText(notificationText(s))
            .setStyle(Notification.BigTextStyle().bigText("${notificationText(s)}\n${s.monthLine}"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setWhen(chronometerWallBase(s, Clock.System.now()))
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(context))
            .setDeleteIntent(broadcast(context, ActionReceiver.RESTORE, 11))   // swiped away → shown again
            .addAction(stop)
            .build()
        try {
            nm.notify(ID, n)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS denied: the app keeps working; the settings explain how to enable it.
        }
    }
}
