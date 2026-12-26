package de.daywork.android

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import de.daywork.app.ui.tasks.ReminderScreen
import de.daywork.app.AndroidAppState
import de.daywork.core.model.EntityId
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * The planned-task reminder over the lock screen: switches the screen on like an alarm clock and shows title and time
 * (Bastian, 26.11.2026). „Fokus starten“ starts the time at once, also while locked; Öffnen and the focus view need unlocking.
 */
class ReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        StatusRenderer.start(this)
        val state = AndroidAppState.get(this)
        shown.value = parse(intent) ?: run { finish(); return }
        setContent {
            val scope = rememberCoroutineScope()
            val (id, date, notification) = shown.value ?: return@setContent
            key(id, date) {
                ReminderScreen(
                    state, EntityId(id), date,
                    onGone = { cancel(notification); finish() },
                    onOpen = { cancel(notification); unlockThen(main(id, date, focus = false)) },
                    onClose = { cancel(notification); finish() },
                    onFocus = { r ->
                        scope.launch {
                            state.startFocus(r.task).await()
                            cancel(notification)
                            unlockThen(main(id, date, focus = true))
                        }
                    },
                )
            }
        }
    }

    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { visible = false; super.onStop() }

    /** A further reminder while this one is still shown (singleTop): show the newer one, the older stays in the shade. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parse(intent)?.let { shown.value = it }
    }

    private data class Shown(val id: String, val date: LocalDate, val notification: Int)

    private val shown = mutableStateOf<Shown?>(null)

    private fun parse(intent: Intent): Shown? {
        val id = intent.getStringExtra(TaskReminderReceiver.EXTRA_TASK) ?: return null
        val date = runCatching { LocalDate.parse(intent.getStringExtra(TaskReminderReceiver.EXTRA_DATE).orEmpty()) }.getOrNull() ?: return null
        return Shown(id, date, intent.getIntExtra(TaskReminderReceiver.EXTRA_NOTIFICATION, 0))
    }

    private fun main(id: String, date: LocalDate, focus: Boolean) = MainActivity.taskIntent(this, id, date, focus)

    private fun cancel(notification: Int) {
        if (notification != 0) getSystemService(NotificationManager::class.java).cancel(notification)
    }

    /** Opens [next] once the device is unlocked; stays on the lock screen if the user cancels. */
    private fun unlockThen(next: Intent) {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { startActivity(next); finish(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { startActivity(next); finish() }
        })
    }

    companion object {
        /**
         * Shown right now. Android then counts the phone as in use and turns a further full-screen reminder into a plain
         * notification; [TaskReminderReceiver] hands it over directly instead.
         */
        @Volatile var visible = false

        fun intent(context: Context, task: String, date: LocalDate, notification: Int): Intent =
            Intent(context, ReminderActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                .putExtra(TaskReminderReceiver.EXTRA_TASK, task).putExtra(TaskReminderReceiver.EXTRA_DATE, date.toString())
                .putExtra(TaskReminderReceiver.EXTRA_NOTIFICATION, notification)
    }
}
