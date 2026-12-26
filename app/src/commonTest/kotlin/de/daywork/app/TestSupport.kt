package de.daywork.app

import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SettingsStore
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.state.AppState
import de.daywork.core.model.DeviceId
import de.daywork.core.store.DeviceInfo
import de.daywork.core.sync.crypto.KdfParams
import de.daywork.core.sync.crypto.StoredProtection
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

class FakeClock(var now: Instant = Instant.parse("2026-11-24T07:00:00Z")) : Clock {
    override fun now() = now
}

class MemorySecretStore(var unavailable: String? = null) : SecretStore {
    override val kind = SecretStoreKind.FALLBACK_FILE
    var stored: SyncCredentials? = null
    override fun load(): SecretResult = unavailable?.let { SecretResult.Unavailable(it) }
        ?: stored?.let { SecretResult.Found(it) } ?: SecretResult.Empty
    var failSave = false
    override fun save(c: SyncCredentials) { if (failSave) throw de.daywork.app.settings.SecretStoreException("no"); stored = c }
    override fun clear() { stored = null }
    var protection: StoredProtection? = null
    var protectionLookups = 0
    override fun loadProtection() = protection.also { protectionLookups++ }
    override fun saveProtection(p: StoredProtection) { if (failSave) throw de.daywork.app.settings.SecretStoreException("no"); protection = p }
    override fun clearProtection() { protection = null }
}

val TEST_CREDS = SyncCredentials.WebDav("https://cloud.example.org/remote.php/dav/files/anna/", "anna", "pw-Test-4711")

/** AppState on a temp folder; zone Europe/Berlin (07:00Z = 08:00 local in November). */
class Fixture(
    val scope: TestScope,
    val remote: FakeRemoteFs = FakeRemoteFs(),
    val secrets: MemorySecretStore = MemorySecretStore(),
    val clock: FakeClock = FakeClock(),
    deviceId: String = "Test-PC_0001",
    /** A second Fixture on the same folder is the app after a restart. */
    val dir: TempDir = TempDir(),
) {
    val settings = SettingsStore(dir.path).also { it.save(de.daywork.app.settings.DeviceSettings(zoneId = "Europe/Berlin")) }
    val device = DeviceInfo(DeviceId(deviceId), "Test-PC", "linux", "0.1.0")
    var remoteBuilt = 0
    val state = AppState(
        dir.path, device, settings, secrets, clock, scope.backgroundScope,
        remoteFactory = { _, _ -> remoteBuilt++; remote },
        dispatcher = StandardTestDispatcher(scope.testScheduler),
        protectionKdf = KdfParams(memoryKiB = 64, iterations = 1, parallelism = 1),
    )
}
