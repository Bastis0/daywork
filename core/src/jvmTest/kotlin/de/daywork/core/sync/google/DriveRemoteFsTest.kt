package de.daywork.core.sync.google

import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteEntry
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.RemoteRead
import de.daywork.core.sync.crypto.ProtectedRemoteFs
import de.daywork.core.sync.crypto.SyncCipher
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.errors.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Google Drive as sync target (plan 9.9, task 3). Nothing is ever deleted. */
class DriveRemoteFsTest {
    private val drive = FakeDrive()
    private var tokenCalls = 0
    private fun fs(pageSize: Int = 1000) = DriveRemoteFs({ force -> tokenCalls++; if (force) drive.token else drive.token }, "DayWork", drive.engine, pageSize)
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun missingFolderIsNull() = runTest {
        assertNull(fs().list(""))
        assertNull(fs().list("devices"))
        assertNull(fs().get("devices/a/device.json"))
    }

    @Test
    fun mkdirsListPutGet() = runTest {
        val fs = fs()
        fs.mkdirs("devices/a/events")
        fs.mkdirs("devices/a/events")   // existing folders are fine
        assertEquals(listOf(RemoteEntry("a", true, null)), fs.list("devices"))
        val r = fs.put("devices/a/events/2026-11-26.jsonl", "eins\n".encodeToByteArray(), null)
        assertTrue(r is PutResult.Ok && r.etag != null)
        val (bytes, etag) = fs.get("devices/a/events/2026-11-26.jsonl")!!
        assertEquals("eins\n", bytes.decodeToString())
        assertEquals((r as PutResult.Ok).etag, etag)
        assertEquals(listOf(RemoteEntry("2026-11-26.jsonl", false, etag)), fs.list("devices/a/events"))
        assertEquals(1, drive.files.values.count { it.name == "DayWork" && it.folder })
    }

    @Test
    fun createOnly() = runTest {
        val fs = fs()
        fs.mkdirs("x")
        assertTrue(fs.put("x/f.jsonl", "a\n".encodeToByteArray(), null) is PutResult.Ok)
        assertEquals(PutResult.PreconditionFailed, fs.put("x/f.jsonl", "b\n".encodeToByteArray(), null))
        assertEquals("a\n", fs.get("x/f.jsonl")!!.first.decodeToString())
    }

    @Test
    fun oldEtagIsRefused() = runTest {
        val fs = fs()
        fs.mkdirs("x")
        val first = (fs.put("x/f.jsonl", "a\n".encodeToByteArray(), null) as PutResult.Ok).etag
        val second = (fs.put("x/f.jsonl", "a\nb\n".encodeToByteArray(), first) as PutResult.Ok).etag
        assertEquals(PutResult.PreconditionFailed, fs.put("x/f.jsonl", "a\nc\n".encodeToByteArray(), first))
        assertEquals("a\nb\n", fs.get("x/f.jsonl")!!.first.decodeToString())
        assertTrue(fs.put("x/f.jsonl", "a\nb\nc\n".encodeToByteArray(), second) is PutResult.Ok)
        assertEquals(1, drive.files.values.count { it.name == "f.jsonl" }, "updated in place, not a second file")
    }

    @Test
    fun twoFoldersOfOneNameAreOne() = runTest {
        // Two devices created "DayWork" at the same time.
        val a = drive.add("DayWork", folder = true)
        val b = drive.add("DayWork", folder = true)
        drive.add("x.jsonl", a.id, content = "von a\n")
        drive.add("y.jsonl", b.id, content = "von b\n")
        val fs = fs()
        assertEquals(setOf("x.jsonl", "y.jsonl"), fs.list("")!!.map { it.name }.toSet())
        assertEquals("von b\n", fs.get("y.jsonl")!!.first.decodeToString())
        fs.put("z.jsonl", "neu\n".encodeToByteArray(), null)
        assertEquals(1, drive.child(a.id, "z.jsonl").size, "new files go into the oldest folder")
        assertEquals(2, drive.files.values.count { it.name == "DayWork" && !it.trashed }, "nothing deleted")
    }

    @Test
    fun twoFilesOfOneNameAreMerged() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id, content = "a\nb\n")
        drive.add("f.jsonl", root.id, content = "a\nc\n")
        val fs = fs()
        val (bytes, etag) = fs.get("f.jsonl")!!
        assertEquals("a\nb\nc\n", bytes.decodeToString())
        assertEquals(etag, fs.list("")!!.single().etag)
        // Writing the merged content goes into every file of that name; none is deleted.
        assertTrue(fs.put("f.jsonl", "a\nb\nc\nd\n".encodeToByteArray(), etag) is PutResult.Ok)
        assertEquals("a\nb\nc\nd\n", fs.get("f.jsonl")!!.first.decodeToString())
        assertEquals(2, drive.child(root.id, "f.jsonl").size)
    }

    @Test
    fun putWritesEveryCopy() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id, content = "a\n")
        drive.add("f.jsonl", root.id, content = "b\n")
        val fs = fs()
        val written = fs.put("f.jsonl", "a\nb\nc\n".encodeToByteArray(), fs.get("f.jsonl")!!.second) as PutResult.Ok
        assertEquals(listOf("a\nb\nc\n", "a\nb\nc\n"), drive.child(root.id, "f.jsonl").map { it.content.decodeToString() })
        assertEquals(fs.list("")!!.single().etag, written.etag)
        assertTrue(fs.put("f.jsonl", "a\nb\nc\nd\n".encodeToByteArray(), written.etag) is PutResult.Ok)
    }

    /** A copy that appears while we write was never read: our etag must not cover it, or the next write destroys it. */
    @Test
    fun copyAppearingDuringPutIsNotCoveredByTheReturnedEtag() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id, content = "a\n")
        val fs = fs()
        val etag = fs.get("f.jsonl")!!.second
        var once = true
        drive.before = { r ->
            if (once && r.url.encodedPath.startsWith("/upload")) { once = false; drive.add("f.jsonl", root.id, content = "fremd\n") }
            null
        }
        val written = fs.put("f.jsonl", "a\nb\n".encodeToByteArray(), etag) as PutResult.Ok
        assertEquals(PutResult.PreconditionFailed, fs.put("f.jsonl", "a\nb\nc\n".encodeToByteArray(), written.etag))
        assertEquals("a\nb\nfremd\n", fs.get("f.jsonl")!!.first.decodeToString())
    }

    /** A copy whose download failed was not read: the etag of that read must not allow overwriting it. */
    @Test
    fun copyMissingFromTheDownloadIsNotCoveredByTheEtag() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id, content = "a\n")
        val second = drive.add("f.jsonl", root.id, content = "b\n")
        drive.goneOnDownload += second.id
        val fs = fs()
        val (bytes, etag) = fs.get("f.jsonl")!!
        drive.goneOnDownload.clear()
        assertEquals(PutResult.PreconditionFailed, fs.put("f.jsonl", bytes, etag))
        assertEquals("a\nb\n", fs.get("f.jsonl")!!.first.decodeToString())
    }

    private val key = ByteArray(32) { 2 }
    private fun protectedFs() = ProtectedRemoteFs(fs(), mapOf("g" to key), "g" to key)
    private fun sealed(path: String, text: String) = SyncCipher.encrypt(key, "g", path, text.encodeToByteArray())

    @Test
    fun duplicatesMixedFormsAreUnited() = runTest {
        val fs = protectedFs()
        fs.mkdirs("x")
        fs.put("x/f.jsonl", "a\nb\n".encodeToByteArray(), null)
        val x = drive.child(drive.child("root", "DayWork").single().id, "x").single()
        drive.add("f.jsonl", x.id, content = "a\nc\n")
        assertEquals("a\nb\nc\n", fs.get("x/f.jsonl")!!.first.decodeToString())
        assertEquals(setOf("x/f.jsonl"), fs.plainPaths)
    }

    @Test
    fun putThroughDecoratorLeavesNoPlaintextCopy() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id).content = sealed("f.jsonl", "b\n")
        drive.add("f.jsonl", root.id, content = "a\n")   // younger: writing only the oldest would leave it
        val fs = protectedFs()
        assertTrue(fs.put("f.jsonl", "a\nb\nc\n".encodeToByteArray(), fs.get("f.jsonl")!!.second) is PutResult.Ok)
        val copies = drive.child(root.id, "f.jsonl")
        assertEquals(2, copies.size)
        assertTrue(copies.all { SyncCipher.isEncrypted(it.content) })
        assertEquals("a\nb\nc\n", fs.get("f.jsonl")!!.first.decodeToString())
    }

    @Test
    fun duplicateCiphertextIsNeverUnitedRaw() = runTest {
        val root = drive.add("DayWork", folder = true)
        val first = sealed("f.jsonl", "a\n")
        val second = sealed("f.jsonl", "b\n")
        drive.add("f.jsonl", root.id).content = first
        drive.add("f.jsonl", root.id).content = second
        val (copies, etag) = fs().getCopies("f.jsonl")!!
        assertEquals(listOf(first.toList(), second.toList()), copies.map { it.toList() })
        assertEquals(fs().list("")!!.single().etag, etag)
        assertEquals("a\nb\n", protectedFs().get("f.jsonl")!!.first.decodeToString())
    }

    @Test
    fun oneUndecodableCopyMakesTheWholeFileUnreadable() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("f.jsonl", root.id, content = "a\n")
        drive.add("f.jsonl", root.id).content = sealed("elsewhere.jsonl", "b\n")
        val fs = protectedFs()
        assertTrue(fs.read("f.jsonl") is RemoteRead.Unreadable)
        assertNull(fs.get("f.jsonl"))
        assertEquals(setOf("f.jsonl"), fs.unreadablePaths)
    }

    @Test
    fun duplicateNonEventFileDecodesTheOldest() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("device.json", root.id).content = sealed("device.json", "alt")
        drive.add("device.json", root.id).content = sealed("device.json", "neu")
        assertEquals("alt", protectedFs().get("device.json")!!.first.decodeToString())
    }

    /** `put` overwrites every copy: a readable one must not stand in for an unreadable one. */
    @Test
    fun undecodableOldestNonEventFileIsNotReplacedByANewerCopy() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("device.json", root.id).content = sealed("elsewhere.json", "alt")
        drive.add("device.json", root.id).content = sealed("device.json", "neu")
        assertTrue(protectedFs().read("device.json") is RemoteRead.Unreadable)
    }

    @Test
    fun duplicateNonEventFileTakesTheOldest() = runTest {
        val root = drive.add("DayWork", folder = true)
        drive.add("device.json", root.id, content = """{"name":"alt"}""")
        drive.add("device.json", root.id, content = """{"name":"neu"}""")
        assertEquals("""{"name":"alt"}""", fs().get("device.json")!!.first.decodeToString())
    }

    @Test
    fun concurrentCreateOfTheSameFileIsReported() = runTest {
        val fs = fs()
        fs.mkdirs("x")
        val root = drive.child("root", "DayWork").single()
        val x = drive.child(root.id, "x").single()
        // Another device creates the file between our check and our upload.
        var once = true
        drive.before = { r ->
            if (once && r.url.encodedPath == "/upload/drive/v3/files") { once = false; drive.add("f.jsonl", x.id, content = "fremd\n", created = "2026-01-01T00:00:00.000Z") }
            null
        }
        assertEquals(PutResult.PreconditionFailed, fs.put("f.jsonl".let { "x/$it" }, "meins\n".encodeToByteArray(), null))
        assertEquals("fremd\nmeins\n", fs.get("x/f.jsonl")!!.first.decodeToString(), "both kept, merged when read")
    }

    @Test
    fun moreThanOnePage() = runTest {
        val root = drive.add("DayWork", folder = true)
        repeat(5) { drive.add("f$it.jsonl", root.id, content = "$it\n") }
        assertEquals(5, fs(pageSize = 2).list("")!!.size)
        assertEquals("4\n", fs(pageSize = 2).get("f4.jsonl")!!.first.decodeToString())
    }

    @Test
    fun trashedFolderIsCreatedAnew() = runTest {
        val fs = fs()
        fs.mkdirs("x")
        drive.child("root", "DayWork").single().trashed = true
        assertNull(fs.list("x"), "a folder in the trash does not count")
        fs.mkdirs("x")
        assertTrue(fs.put("x/f.jsonl", "a\n".encodeToByteArray(), null) is PutResult.Ok)
        assertEquals(1, drive.child("root", "DayWork").size)
    }

    @Test
    fun rateLimitAndServerErrorsAreOffline() = runTest {
        drive.before = { respond("""{"error":{"code":403,"errors":[{"reason":"userRateLimitExceeded"}]}}""", HttpStatusCode.Forbidden, json) }
        assertTrue(assertFailsWith<RemoteException> { fs().list("") }.offline)
        drive.before = { respond("", HttpStatusCode.TooManyRequests) }
        assertTrue(assertFailsWith<RemoteException> { fs().list("") }.offline)
        drive.before = { respond("", HttpStatusCode.InternalServerError) }
        assertTrue(assertFailsWith<RemoteException> { fs().list("") }.offline)
        drive.before = { throw IOException("no route") }
        assertTrue(assertFailsWith<RemoteException> { fs().list("") }.offline)
    }

    @Test
    fun storageFullIsShown() = runTest {
        val fs = fs()
        fs.mkdirs("x")
        drive.before = { r -> if (r.url.encodedPath.startsWith("/upload")) respond("""{"error":{"code":403,"errors":[{"reason":"storageQuotaExceeded"}]}}""", HttpStatusCode.Forbidden, json) else null }
        val e = assertFailsWith<RemoteException> { fs.put("x/f.jsonl", "a\n".encodeToByteArray(), null) }
        assertFalse(e.offline)
        assertEquals(DriveRemoteFs.STORAGE_FULL, e.status)
    }

    @Test
    fun expiredTokenRetriesOnce() = runTest {
        var token = "old"
        val fs = DriveRemoteFs({ force -> tokenCalls++; if (force) { token = drive.token }; token }, "DayWork", drive.engine)
        assertNull(fs.list(""))
        assertEquals(2, tokenCalls, "one normal, one forced")
        drive.token = "newer"
        token = "stale"
        val e = assertFailsWith<RemoteException> { DriveRemoteFs({ "never-valid" }, "DayWork", drive.engine).list("") }
        assertEquals(401, e.status)
        assertFalse(e.offline)
    }

    @Test
    fun signInRequiredIsAuthenticationError() = runTest {
        val e = assertFailsWith<RemoteException> { DriveRemoteFs({ throw SignInRequired() }, "DayWork", drive.engine).list("") }
        assertEquals(401, e.status)
    }

    @Test
    fun quotesInNamesAreEscaped() = runTest {
        val fs = DriveRemoteFs({ drive.token }, "Bastian's DayWork", drive.engine)
        fs.mkdirs("x")
        assertTrue(fs.put("x/f.jsonl", "a\n".encodeToByteArray(), null) is PutResult.Ok)
        assertNotNull(fs.get("x/f.jsonl"))
        assertEquals(1, drive.child("root", "Bastian's DayWork").size)
    }

    @Test
    fun tokenNeverInMessages() = runTest {
        drive.before = { respond("", HttpStatusCode.InternalServerError) }
        val e = assertFailsWith<RemoteException> { DriveRemoteFs({ "tok-SECRET" }, "DayWork", drive.engine).list("") }
        assertFalse("SECRET" in (e.message ?: ""))
    }

    /** Review: Drive may list a new folder only seconds later; that must not create a second one. */
    @Test
    fun listingLagCreatesNoSecondFolder() = runTest {
        drive.folderLag = 5
        val fs = fs()
        fs.mkdirs("devices/a/events")
        fs.put("devices/a/events/1.jsonl", "a\n".encodeToByteArray(), null)
        fs.put("devices/a/events/2.jsonl", "b\n".encodeToByteArray(), null)
        fs.mkdirs("devices/a/events")
        for (name in listOf("DayWork", "devices", "a", "events")) assertEquals(1, drive.files.values.count { it.folder && it.name == name }, name)
    }

    /** Review: a file that vanished between listing and download must not become an empty local copy. */
    @Test
    fun vanishedFileIsMissingNotEmpty() = runTest {
        val root = drive.add("DayWork", folder = true)
        val f = drive.add("device.json", root.id, content = """{"name":"x"}""")
        drive.goneOnDownload += f.id
        assertNull(fs().get("device.json"))
    }
}
