package de.daywork.android

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.daywork.app.AndroidAppState
import de.daywork.app.platform.backgroundPeriodMinutes
import java.util.concurrent.TimeUnit

/** Periodic background sync (WorkManager, ≥ 15 min, only with network). Problems show up in the app. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        StatusRenderer.start(applicationContext)
        AndroidAppState.get(applicationContext).syncAndWait()
        return Result.success()
    }

    companion object {
        private const val NAME = "daywork-sync"
        @Volatile private var lastPeriod: Int? = -1

        /** Enqueues, updates or cancels the periodic work to match the settings. */
        fun schedule(context: Context) {
            val ui = AndroidAppState.get(context).ui.value
            val period = backgroundPeriodMinutes(ui.settings.syncInterval, ui.sync.configured)
            if (period == lastPeriod) return
            lastPeriod = period
            val wm = WorkManager.getInstance(context)
            if (period == null) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(period.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
