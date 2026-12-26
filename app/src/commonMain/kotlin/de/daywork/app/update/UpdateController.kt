package de.daywork.app.update

import de.daywork.app.settings.DeviceSettings
import de.daywork.core.AppInfo
import de.daywork.core.update.UPDATE_BASE
import de.daywork.core.update.UpdateCheck
import de.daywork.core.update.UpdateManifest
import de.daywork.core.update.UpdateSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data object Offline : UpdateUi
    data object Invalid : UpdateUi
    /** [linkOnly]: this version was rolled back here once; only the download link is offered for it. */
    data class Available(val manifest: UpdateManifest, val showDialog: Boolean, val downloadFailed: Boolean = false, val linkOnly: Boolean = false) : UpdateUi
    data class Downloading(val manifest: UpdateManifest, val done: Long, val total: Long) : UpdateUi
    /** Installed; takes effect with the next start ([showDialog] false: restart offered under Über). */
    data class Ready(val version: String, val showDialog: Boolean = true) : UpdateUi
    /** The update to [version] did not start and was rolled back. */
    data class Failed(val version: String) : UpdateUi
}

/**
 * Looks for new versions 15 s after start and every 24 h (if enabled), or on request, and installs them on request.
 * Automatic checks stay silent unless an update is found; the dialog shows once per version.
 */
class UpdateController(
    private val source: UpdateSource,
    val installer: UpdateInstaller,
    private val settings: () -> DeviceSettings,
    private val saveSettings: ((DeviceSettings) -> DeviceSettings) -> Unit,
    private val scope: CoroutineScope,
    private val startDelay: Duration = 15.seconds,
    private val interval: Duration = 24.hours,
    private val currentVersion: String = AppInfo.version,
) {
    private val _ui = MutableStateFlow<UpdateUi>(UpdateUi.Idle)
    val ui: StateFlow<UpdateUi> = _ui.asStateFlow()
    private var download: Job? = null
    private var started = false

    /** Starts the schedule; further calls do nothing (Android calls it from every new activity). */
    fun start() {
        if (started) return
        started = true
        installer.confirmStarted(currentVersion)
        installer.failedUpdate()?.let { v ->
            saveSettings { it.copy(updateDismissed = v, updateFailed = v) }
            _ui.value = UpdateUi.Failed(v)
        }
        scope.launch {
            delay(startDelay)
            while (true) {
                if (settings().autoUpdateCheck) check(manual = false)
                delay(interval)
            }
        }
    }

    fun checkNow() {
        scope.launch { check(manual = true) }
    }

    private fun busy() = _ui.value.let { it is UpdateUi.Downloading || it is UpdateUi.Ready }

    private suspend fun check(manual: Boolean) {
        if (busy() || !manual && _ui.value is UpdateUi.Failed) return
        if (manual) _ui.value = UpdateUi.Checking
        val r = source.check()
        // A download may have started meanwhile; a report of a rollback stays until it is closed.
        if (busy() || !manual && _ui.value is UpdateUi.Failed) return
        when (r) {
            is UpdateCheck.Available -> {
                val v = r.manifest.version
                _ui.value = UpdateUi.Available(r.manifest, showDialog = manual || v != settings().updateDismissed, linkOnly = v == settings().updateFailed)
            }
            UpdateCheck.UpToDate -> if (manual) _ui.value = UpdateUi.UpToDate
            UpdateCheck.Offline -> if (manual) _ui.value = UpdateUi.Offline
            UpdateCheck.Invalid -> if (manual) _ui.value = UpdateUi.Invalid
        }
    }

    /** Closes the dialog; for an update: not again for this version. */
    fun later() {
        when (val s = _ui.value) {
            is UpdateUi.Available -> {
                saveSettings { it.copy(updateDismissed = s.manifest.version) }
                _ui.value = s.copy(showDialog = false, downloadFailed = false)
            }
            is UpdateUi.Failed -> _ui.value = UpdateUi.Idle
            is UpdateUi.Ready -> _ui.value = s.copy(showDialog = false)
            else -> Unit
        }
    }

    /** Opens the dialog again (after „Später“). */
    fun show() {
        (_ui.value as? UpdateUi.Available)?.let { _ui.value = it.copy(showDialog = true) }
    }

    /** True if this copy may replace itself with the offered version. */
    fun canInstall(s: UpdateUi.Available) = installer.canInstall && !s.linkOnly && s.manifest.file(installer.platform) != null

    fun install() {
        val s = _ui.value as? UpdateUi.Available ?: return
        val file = s.manifest.file(installer.platform) ?: return
        if (!canInstall(s) || download?.isActive == true) return
        _ui.value = UpdateUi.Downloading(s.manifest, 0, file.size)
        download = scope.launch {
            val target = installer.downloadTarget(file)
            val ok = source.download(file, target) { done ->
                if (_ui.value is UpdateUi.Downloading) _ui.value = UpdateUi.Downloading(s.manifest, done, file.size)
            } && installer.install(target, s.manifest.version)
            _ui.value = if (ok) UpdateUi.Ready(s.manifest.version) else UpdateUi.Available(s.manifest, showDialog = true, downloadFailed = true)
        }
    }

    fun cancel() {
        val s = _ui.value as? UpdateUi.Downloading ?: return
        download?.cancel()
        download = null
        _ui.value = UpdateUi.Available(s.manifest, showDialog = true)
    }

    fun restart() = installer.restart()

    /** Address of this platform's package of the offered version. */
    fun downloadUrl(): String? = when (val s = _ui.value) {
        is UpdateUi.Available -> s.manifest.file(installer.platform)?.let { UPDATE_BASE + it.name }
        is UpdateUi.Downloading -> s.manifest.file(installer.platform)?.let { UPDATE_BASE + it.name }
        else -> null
    }
}
