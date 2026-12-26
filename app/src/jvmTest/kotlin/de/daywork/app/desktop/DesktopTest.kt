package de.daywork.app.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DesktopTest {
    @Test
    fun propertyWins() {
        assertEquals(Path.of("/tmp/dw"), dataRoot(mapOf("daywork.dataDir" to "/tmp/dw"), mapOf("HOME" to "/home/a"), "Linux"))
    }

    @Test
    fun envVariableForTesting() {
        assertEquals(Path.of("/tmp/test"), dataRoot(emptyMap(), mapOf("DAYWORK_DATA_DIR" to "/tmp/test", "HOME" to "/home/a"), "Linux"))
        assertEquals(Path.of("/tmp/p"), dataRoot(mapOf("daywork.dataDir" to "/tmp/p"), mapOf("DAYWORK_DATA_DIR" to "/tmp/test"), "Linux"))
    }

    @Test
    fun windowsPortableDataFolder() {
        assertEquals(
            Path.of("C:\\Apps\\DayWork", "data"),
            dataRoot(mapOf("jpackage.app-path" to "C:\\Apps\\DayWork\\DayWork.exe"), emptyMap(), "Windows 11", separator = '\\'),
        )
    }

    @Test
    fun linuxXdgAndHome() {
        assertEquals(Path.of("/x/data/DayWork"), dataRoot(emptyMap(), mapOf("XDG_DATA_HOME" to "/x/data", "HOME" to "/home/a"), "Linux"))
        assertEquals(Path.of("/home/a/.local/share/DayWork"), dataRoot(emptyMap(), mapOf("HOME" to "/home/a"), "Linux"))
    }

    @Test
    fun lockFiles() {
        assertEquals(Path.of("/run/user/1000/daywork.lock"), lockFile(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "HOME" to "/home/a"), "Linux"))
        assertEquals(Path.of("/home/a/.local/share/DayWork/daywork.lock"), lockFile(mapOf("HOME" to "/home/a"), "Linux"))
        assertEquals(Path.of("C:\\Users\\a\\AppData\\Local", "DayWork", "daywork.lock"),
            lockFile(mapOf("LOCALAPPDATA" to "C:\\Users\\a\\AppData\\Local"), "Windows 10"))
    }

    @Test
    fun secondAcquireInSameProcessFails() {
        val f = Files.createTempDirectory("dw-lock").resolve("daywork.lock")
        val first = assertNotNull(InstanceLock.tryAcquire(f))
        assertNull(InstanceLock.tryAcquire(f))
        first.close()
        assertNotNull(InstanceLock.tryAcquire(f)).close()
    }

    @Test
    fun secondProcessIsRefused() {
        val f = Files.createTempDirectory("dw-lock").resolve("daywork.lock")
        val java = ProcessHandle.current().info().command().get()
        val cp = System.getProperty("java.class.path")
        val child = ProcessBuilder(java, "-cp", cp, "de.daywork.app.desktop.LockHolderMain", f.toString()).redirectErrorStream(true).start()
        try {
            val line = child.inputStream.bufferedReader().readLine()
            assertEquals("LOCKED", line)
            assertNull(InstanceLock.tryAcquire(f))
        } finally {
            child.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
        }
        // Windows may release the lock of a killed process with a delay.
        var lock = InstanceLock.tryAcquire(f)
        for (i in 1..100) if (lock == null) { Thread.sleep(100); lock = InstanceLock.tryAcquire(f) }
        assertNotNull(lock).close()
    }

    private val winEnv = mapOf("LOCALAPPDATA" to "C:\\Users\\a\\AppData\\Local")
    private fun choose(exe: String?, writable: (Path) -> Boolean, env: Map<String, String?> = winEnv, props: Map<String, String?> = emptyMap()) =
        chooseDataRoot(props + mapOf("jpackage.app-path" to exe), env, "Windows 11", '\\', writable)

    @Test
    fun writableFolderIsUsed() =
        assertEquals(DataRoot(Path.of("D:\\DayWork", "data"), false), choose("D:\\DayWork\\DayWork.exe", { true }))

    @Test
    fun unwritableFolderFallsBack() =
        assertEquals(DataRoot(Path.of("C:\\Users\\a\\AppData\\Local", "DayWork"), true), choose("C:\\Program Files\\DayWork\\DayWork.exe", { false }))

    @Test
    fun buildFolderIsNeverUsedForData() =
        assertEquals(DataRoot(Path.of("C:\\Users\\a\\AppData\\Local", "DayWork"), true),
            choose("E:\\quelle\\app\\build\\compose\\binaries\\main\\app\\DayWork\\DayWork.exe", { true }))

    @Test
    fun explicitFolderNeverFallsBack() {
        assertEquals(DataRoot(Path.of("/tmp/x"), false), choose(null, { false }, winEnv + ("DAYWORK_DATA_DIR" to "/tmp/x")))
        assertEquals(false, chooseDataRoot(emptyMap(), mapOf("HOME" to "/home/a"), "Linux") { false }.fallback)
    }

    @Test
    fun writableCheckLeavesNothingBehind() {
        val dir = Files.createTempDirectory("dw-w")
        assertEquals(true, isWritableFolder(dir.resolve("data")))
        assertEquals(0, Files.list(dir.resolve("data")).use { it.count() })
        val file = Files.createFile(dir.resolve("file"))
        assertEquals(false, isWritableFolder(file.resolve("data")))
    }
}
