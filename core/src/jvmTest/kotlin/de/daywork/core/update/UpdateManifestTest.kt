package de.daywork.core.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateManifestTest {
    @Test
    fun versionsCompareNumerically() {
        assertTrue(isNewer("1.5.0", "1.4.2"))
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertFalse(isNewer("1.4.2", "1.4.2"))
        assertFalse(isNewer("1.4.1", "1.4.2"))
        assertTrue(isNewer("v1.5", "1.4.9"))
        assertFalse(isNewer("1.5.0-beta", "1.4.0"))
    }

    private fun manifest(name: String = "DayWork-1.5.0.apk", extra: String = "") = """
        {"version":"1.5.0","date":"2026-12-28","notes":{"de":"Neu","en":"New"},$extra
         "files":{"linux":{"name":"DayWork-x86_64-1.5.0.AppImage","size":10,"sha256":"aa"},
                  "windows":{"name":"DayWork-1.5.0-windows.zip","size":20,"sha256":"bb"},
                  "android":{"name":"$name","size":30,"sha256":"cc"}}}
    """.trimIndent().encodeToByteArray()

    @Test
    fun readsTheManifest() {
        val m = assertNotNull(parseManifest(manifest()))
        assertEquals("1.5.0", m.version)
        assertEquals(UpdateFile("DayWork-1.5.0-windows.zip", 20, "bb"), m.file(UpdatePlatform.WINDOWS))
        assertEquals("New", m.notesFor("en"))
        assertEquals("Neu", m.notesFor("cs"))
        assertNotNull(parseManifest(manifest(extra = "\"foo\":1,")))
    }

    @Test
    fun rejectsPathsAndBrokenFiles() {
        assertNull(parseManifest(manifest("../x.apk")))
        assertNull(parseManifest(manifest("a/b.apk")))
        assertNull(parseManifest(manifest("a\\\\b.apk")))
        assertNull(parseManifest(manifest("")))
        assertNull(parseManifest("{nope".encodeToByteArray()))
        assertNull(parseManifest("""{"version":"","date":"x","files":{}}""".encodeToByteArray()))
    }
}
