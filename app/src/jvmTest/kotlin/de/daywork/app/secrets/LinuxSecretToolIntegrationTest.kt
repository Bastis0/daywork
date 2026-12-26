package de.daywork.app.secrets

import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SyncCredentials
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** Runs only with DAYWORK_SECRET_IT=1 and secret-tool installed; uses its own attribute and removes it. */
class LinuxSecretToolIntegrationTest {
    @Test
    fun storeLookupClear() {
        if (System.getenv("DAYWORK_SECRET_IT") != "1" || !hasSecretTool()) return
        val s = LinuxSecretToolStore(entry = "sync-test-" + Random.nextInt().toUInt().toString(16))
        val c = SyncCredentials.WebDav("https://cloud.example.org/remote.php/dav/files/test/", "test", "dummy-" + Random.nextInt())
        try {
            s.save(c)
            assertEquals(SecretResult.Found(c), s.load())
        } finally {
            s.clear()
        }
        assertEquals(SecretResult.Empty, s.load())
    }
}
