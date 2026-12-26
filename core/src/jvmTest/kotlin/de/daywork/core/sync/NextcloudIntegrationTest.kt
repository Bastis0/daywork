package de.daywork.core.sync

import de.daywork.core.DayWorkCore
import de.daywork.core.TempDir
import de.daywork.core.command.WorkCommands
import de.daywork.core.report.PeriodKind
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.LocalDevice
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.basicAuth
import io.ktor.client.request.request
import io.ktor.http.HttpMethod
import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Instant
import kotlin.time.measureTime
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone

/**
 * Sync against Bastian's real Nextcloud (user `daywork`). Credentials from ~/.config/daywork/spike.env;
 * skipped if the file is missing. Uses a random folder `DayWork-Test-<hex>` and deletes only that folder.
 */
class NextcloudIntegrationTest {
    private val envFile = File(System.getProperty("user.home"), ".config/daywork/spike.env")

    private fun env(): Map<String, String> = envFile.readLines().mapNotNull { line ->
        val l = line.trim().removePrefix("export ").trim()
        if ('=' !in l || l.startsWith("#")) null else l.substringBefore('=') to l.substringAfter('=').trim().trim('"', '\'')
    }.toMap()

    @Test
    fun twoDevicesConvergeOnRealNextcloud() = runBlocking {
        if (!envFile.exists()) {
            println("NextcloudIntegrationTest SKIPPED: ${envFile.path} missing")
            return@runBlocking
        }
        val e = env()
        val folder = "DayWork-Test-" + Random.nextInt().toUInt().toString(16)
        val config = SyncConfig(e.getValue("DAYWORK_DAV_URL"), e.getValue("DAYWORK_DAV_USER"), e.getValue("DAYWORK_DAV_PASS"), folder)
        val zone = TimeZone.of("Europe/Berlin")
        val dirs = mutableListOf<TempDir>()
        val remotes = mutableListOf<WebDavRemoteFs>()

        class Node(name: String) {
            val dir = TempDir().also { dirs += it }
            val clock = FakeClock(Instant.parse("2026-11-24T07:00:00Z"))
            val info = LocalDevice.loadOrCreate(dir.path, name, "test")
            val store = FileEventStore(dir.path, info.id, zone)
            val syncer = Syncer(dir.path, info, WebDavRemoteFs(config).also { remotes += it }, clock, store)
            val core = DayWorkCore(store, zone, clock)
            fun at(utc: String) = apply { clock.now = Instant.parse("2026-11-24T$utc:00Z") }
        }

        try {
            val took = measureTime {
                val a = Node("Pixel")
                val b = Node("Laptop")
                a.at("07:00").core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
                b.at("07:05").core.execute(WorkCommands.start(b.core.projection, b.clock.now(), null))
                a.at("11:00").core.execute(WorkCommands.stop(a.core.projection, a.clock.now()))
                b.at("11:00").core.execute(WorkCommands.stop(b.core.projection, b.clock.now()))
                val first = a.core.sync(a.syncer)
                assertFalse(first.offline, "first sync offline: ${first.problems}")
                b.core.sync(b.syncer)
                a.core.sync(a.syncer)
                assertEquals(a.core.today(), b.core.today())
                assertEquals(240, a.core.today().workMinutes)
                assertEquals(1, a.core.syncStatus(a.syncer).conflicts)
                assertEquals(emptyList(), a.core.syncStatus(a.syncer).problems)

                val c = Node("Tablet").at("11:00")
                c.core.sync(c.syncer)
                assertEquals(a.core.period(PeriodKind.WEEK), c.core.period(PeriodKind.WEEK))
            }
            println("NextcloudIntegrationTest: folder $folder, took $took")
        } finally {
            remotes.forEach { it.close() }
            HttpClient(CIO) { expectSuccess = false }.use { client ->
                val status = client.request(config.baseUrl.trimEnd('/') + "/" + folder) {
                    method = HttpMethod.Delete
                    basicAuth(config.user, config.appPassword)
                }.status.value
                println("NextcloudIntegrationTest: DELETE $folder → $status")
            }
            dirs.forEach { it.delete() }
        }
    }
}
