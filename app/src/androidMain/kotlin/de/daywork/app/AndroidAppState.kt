package de.daywork.app

import android.content.Context
import android.os.Build
import de.daywork.app.secrets.AndroidKeystoreStore
import de.daywork.app.settings.SettingsStore
import de.daywork.app.state.AppState
import de.daywork.core.store.LocalDevice
import java.io.File
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path

/** One AppState per process; survives activity recreation (rotation). */
object AndroidAppState {
    @Volatile private var instance: AppState? = null
    lateinit var dataDir: File
        private set

    /** Google sign-in; the visible activity sets its consent screen ([de.daywork.app.platform.AndroidGoogleSignIn.consent]). */
    lateinit var google: de.daywork.app.platform.AndroidGoogleSignIn
        private set

    fun get(context: Context): AppState = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    private fun create(app: Context): AppState {
        dataDir = File(app.filesDir, "daywork").apply { mkdirs() }
        val root = Path(dataDir.path)
        val device = LocalDevice.loadOrCreate(root, Build.MODEL ?: "Android", "android")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        google = de.daywork.app.platform.AndroidGoogleSignIn(app)
        return AppState(root, device, SettingsStore(root), AndroidKeystoreStore(dataDir), Clock.System, scope, googleSignIn = google,
            updatePlatform = de.daywork.app.update.LinkOnlyInstaller(de.daywork.core.update.UpdatePlatform.ANDROID), startUpdates = false)
            .also { it.startTicker() }
    }
}
