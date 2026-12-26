package de.daywork.app.state

import de.daywork.app.settings.SyncInterval
import de.daywork.app.settings.minutesOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Automatic sync while the app runs: right after (re)configuration, then every interval. Requests during a run
 * coalesce into one more run. "Jetzt synchronisieren" ([syncNow]) works with every interval, also "Aus".
 */
class SyncScheduler(
    private val scope: CoroutineScope,
    private val runSync: suspend () -> Unit,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private var interval: SyncInterval = SyncInterval.DEFAULT
    private var enabled = false
    private var timer: Job? = null
    private var lastRun: TimeMark? = null

    init {
        scope.launch {
            for (r in requests) {
                if (!enabled) continue
                _running.value = true
                try {
                    runSync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // the next run tries again; the status shows the problem
                } finally {
                    lastRun = timeSource.markNow()
                    _running.value = false
                }
            }
        }
    }

    fun configure(interval: SyncInterval, enabled: Boolean) {
        this.interval = interval
        this.enabled = enabled
        timer?.cancel()
        timer = null
        val minutes = interval.minutesOrNull ?: return
        if (!enabled) return
        timer = scope.launch {
            while (true) {
                requests.trySend(Unit)
                delay(minutes.minutes)
            }
        }
    }

    fun syncNow() {
        if (enabled) requests.trySend(Unit)
    }

    /** Back in the foreground: sync if the last run is older than the interval. */
    fun onResume() {
        val minutes = interval.minutesOrNull ?: return
        if (!enabled) return
        val last = lastRun
        if (last == null || last.elapsedNow() >= minutes.minutes) requests.trySend(Unit)
    }
}
