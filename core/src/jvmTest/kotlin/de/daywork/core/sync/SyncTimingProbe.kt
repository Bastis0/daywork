package de.daywork.core.sync

import de.daywork.core.DayWorkCore
import de.daywork.core.TempDir
import de.daywork.core.command.WorkCommands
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
import kotlin.time.Instant
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone

/** Measures sync timing against the real Nextcloud. Runs only with DAYWORK_TIMING=1 and spike.env. */
class SyncTimingProbe {
    private class Timed(val inner: RemoteFs) : RemoteFs {
        val log = mutableListOf<String>()
        private suspend fun <T> t(name: String, block: suspend () -> T): T {
            val (v, d) = measureTimedValue { block() }
            log += "$name ${d.inWholeMilliseconds} ms"
            return v
        }
        override suspend fun list(dir: String) = t("LIST $dir") { inner.list(dir) }
        override suspend fun get(path: String) = t("GET $path") { inner.get(path) }
        override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?) = t("PUT $path") { inner.put(path, bytes, ifMatch) }
        override suspend fun mkdirs(dir: String) = t("MKDIRS $dir") { inner.mkdirs(dir) }
    }

    @Test
    fun probe() = runBlocking {
        val envFile = File(System.getProperty("user.home"), ".config/daywork/spike.env")
        if (System.getenv("DAYWORK_TIMING") != "1" || !envFile.exists()) return@runBlocking
        val e = envFile.readLines().mapNotNull { l0 ->
            val l = l0.trim().removePrefix("export ").trim()
            if ('=' !in l) null else l.substringBefore('=') to l.substringAfter('=').trim().trim('"', '\'')
        }.toMap()
        val folder = "DayWork-Test-" + Random.nextInt().toUInt().toString(16)
        val config = SyncConfig(e.getValue("DAYWORK_DAV_URL"), e.getValue("DAYWORK_DAV_USER"), e.getValue("DAYWORK_DAV_PASS"), folder)
        val zone = TimeZone.of("Europe/Berlin")
        val dirs = mutableListOf<TempDir>()
        val fs = mutableListOf<WebDavRemoteFs>()
        fun node(name: String): Triple<DayWorkCore, Syncer, Timed> {
            val dir = TempDir().also { dirs += it }
            val clock = FakeClock(Instant.parse("2026-11-24T07:00:00Z"))
            val info = LocalDevice.loadOrCreate(dir.path, name, "test")
            val store = FileEventStore(dir.path, info.id, zone)
            val timed = Timed(WebDavRemoteFs(config).also { fs += it })
            return Triple(DayWorkCore(store, zone, clock), Syncer(dir.path, info, timed, clock, store), timed)
        }
        try {
            val (a, sa, ta) = node("Desktop")
            val (b, sb, _) = node("Phone")
            a.sync(sa); b.sync(sb); a.sync(sa)
            ta.log.clear()
            println("PROBE idle sync: " + measureTime { a.sync(sa) } + " " + ta.log)
            val before = WebDavRemoteFs(config).also { fs += it }.list("devices")!!.associate { it.name to it.etag }
            b.act(sb) { p -> WorkCommands.start(p, Instant.parse("2026-11-24T07:30:00Z"), null) }
            val after = WebDavRemoteFs(config).also { fs += it }.list("devices")!!.associate { it.name to it.etag }
            println("PROBE folder etags before=$before after=$after changedForPhone=${before.filterKeys { it.startsWith("Phone") } != after.filterKeys { it.startsWith("Phone") }}")
            ta.log.clear()
            println("PROBE action (start): " + measureTime { a.act(sa) { p -> WorkCommands.start(p, Instant.parse("2026-11-24T07:00:00Z"), null) } } + " " + ta.log)
        } finally {
            fs.forEach { it.close() }
            HttpClient(CIO) { expectSuccess = false }.use { c ->
                val st = c.request(config.baseUrl.trimEnd('/') + "/" + folder) { method = HttpMethod.Delete; basicAuth(config.user, config.appPassword) }.status.value
                println("PROBE DELETE $folder → $st")
            }
            dirs.forEach { it.delete() }
        }
    }
}
