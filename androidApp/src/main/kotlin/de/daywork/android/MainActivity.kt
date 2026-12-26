package de.daywork.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.provider.Settings
import de.daywork.app.platform.PhoneOptions
import de.daywork.core.command.TaskReminders
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.fragment.app.FragmentActivity
import de.daywork.app.platform.BiometricConfirm
import de.daywork.app.platform.LocalConfirmUser
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import de.daywork.app.AndroidAppState
import de.daywork.app.App
import de.daywork.core.model.EntityId
import kotlinx.datetime.LocalDate

/** A [FragmentActivity]: the fingerprint prompt needs one. */
class MainActivity : FragmentActivity() {
    /** Google's consent screen for "Mit Google anmelden"; the result intent, null if cancelled. */
    private var consentResult: kotlinx.coroutines.CompletableDeferred<Intent?>? = null
    private val googleConsent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        consentResult?.complete(if (r.resultCode == RESULT_OK) r.data else null)
        consentResult = null
    }
    private val consent: suspend (android.content.IntentSender) -> Intent? = { sender ->
        val d = kotlinx.coroutines.CompletableDeferred<Intent?>()
        consentResult?.complete(null)
        consentResult = d
        googleConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
        d.await()
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) StatusRenderer.renderNow(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AndroidFilePort.attach(this)
        val state = AndroidAppState.get(this)
        StatusRenderer.start(this)
        state.updates?.start()
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (savedInstanceState == null) openTask(intent)
        val confirm = BiometricConfirm(this)
        setContent {
            CompositionLocalProvider(LocalConfirmUser provides confirm) { App(state, AndroidAppState.dataDir.path, files = AndroidFilePort, phone = phone) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTask(intent)
    }

    /** From a reminder: open the task, or start its focus time and show the focus view. */
    private fun openTask(intent: Intent?) {
        // Reopened from Recents: the system delivers the old intent again; never start a timer from it a second time.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val id = intent.getStringExtra(TaskReminderReceiver.EXTRA_TASK) ?: return
        val date = runCatching { LocalDate.parse(intent.getStringExtra(TaskReminderReceiver.EXTRA_DATE).orEmpty()) }.getOrNull() ?: return
        val state = AndroidAppState.get(this)
        if (!intent.getBooleanExtra(EXTRA_FOCUS, false)) { state.requestTask(EntityId(id), date); return }
        val notification = intent.getIntExtra(TaskReminderReceiver.EXTRA_NOTIFICATION, 0)
        if (notification != 0) getSystemService(NotificationManager::class.java).cancel(notification)
        val t = TaskReminders.find(state.ui.value.projection, EntityId(id), date) ?: return
        // Idempotent: the reminder over the lock screen may have started it already.
        state.startFocus(t)
        state.requestFocus(t)
    }

    override fun onResume() {
        super.onResume()
        AndroidAppState.google.consent = consent
        AndroidAppState.get(this).onResume()
        phone.fullScreenAllowed.value = Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }

    override fun onDestroy() {
        if (AndroidAppState.google.consent === consent) AndroidAppState.google.consent = null
        consentResult?.complete(null)
        super.onDestroy()
    }

    private val phone = object : PhoneOptions {
        override val fullScreenAllowed = MutableStateFlow(true)
        override fun allowFullScreen() {
            if (Build.VERSION.SDK_INT < 34) return
            val pkg = Uri.parse("package:$packageName")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            } catch (e: android.content.ActivityNotFoundException) {
                // Some device makers leave out this page: the app's own system page instead.
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
            }
        }
    }

    companion object {
        const val EXTRA_FOCUS = "focus"

        fun taskIntent(context: Context, task: String, date: LocalDate, focus: Boolean): Intent =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setAction(if (focus) "de.daywork.action.FOCUS" else "de.daywork.action.OPEN_TASK")
                .putExtra(TaskReminderReceiver.EXTRA_TASK, task).putExtra(TaskReminderReceiver.EXTRA_DATE, date.toString())
                .putExtra(EXTRA_FOCUS, focus)
    }
}
