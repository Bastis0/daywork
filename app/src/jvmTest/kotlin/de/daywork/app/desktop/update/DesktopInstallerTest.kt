package de.daywork.app.desktop.update

import de.daywork.core.update.UpdateFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.io.path.isExecutable
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path as IoPath

class DesktopInstallerTest {
    private fun tmp(): Path = Files.createTempDirectory("dw-inst")
    private fun io(p: Path) = IoPath(p.toString())

    @Test
    fun appImageIsSwappedUnderTheSameName() = runTest {
        val dir = tmp()
        val app = dir.resolve("DayWork-x86_64.AppImage").also { it.writeBytes(byteArrayOf(1)) }
        val launched = mutableListOf<List<String>>()
        var exited = false
        val inst = AppImageInstaller(app, pid = 42, launch = { launched += it }, exit = { exited = true })
        assertTrue(inst.canInstall)
        val file = UpdateFile("DayWork-x86_64-1.5.0.AppImage", 1, "x")
        val dl = inst.downloadTarget(file)
        Path.of(dl.toString()).also { Files.createDirectories(it.parent) }.writeBytes(byteArrayOf(2))
        assertTrue(inst.install(dl, "1.5.0"))
        assertTrue(app.readBytes().contentEquals(byteArrayOf(2)))
        assertTrue(app.isExecutable())
        assertTrue(dir.resolve("DayWork-x86_64.AppImage.vorher").readBytes().contentEquals(byteArrayOf(1)))
        // A second update replaces the older backup.
        Path.of(dl.toString()).writeBytes(byteArrayOf(3))
        assertTrue(inst.install(dl, "1.6.0"))
        assertTrue(dir.resolve("DayWork-x86_64.AppImage.vorher").readBytes().contentEquals(byteArrayOf(2)))
        inst.restart()
        assertTrue(exited)
        val cmd = launched.single().joinToString(" ")
        assertTrue(app.toString() in cmd && "kill -0 42" in cmd, cmd)
    }

    @Test
    fun readOnlyFolderCannotInstall() {
        // POSIX permissions: the AppImage installer is Linux only.
        org.junit.Assume.assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        val dir = tmp()
        val app = dir.resolve("DayWork-x86_64.AppImage").also { it.writeBytes(byteArrayOf(1)) }
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-xr-xr-x"))
        try {
            assertFalse(AppImageInstaller(app, pid = 1, launch = {}, exit = {}).canInstall)
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"))
        }
    }

    @Test
    fun startMarksAndRollbackReport() {
        val dir = tmp()
        val app = dir.resolve("DayWork-x86_64.AppImage").also { it.writeBytes(byteArrayOf(1)) }
        val inst = AppImageInstaller(app, pid = 1, launch = {}, exit = {})
        inst.confirmStarted("1.5.0")
        assertTrue(dir.resolve(".DayWork-update/gestartet-1.5.0").exists())
        assertNull(inst.failedUpdate())
        Files.writeString(dir.resolve(".DayWork-update/fehlgeschlagen-1.5.0"), "")
        assertEquals("1.5.0", inst.failedUpdate())
        assertNull(inst.failedUpdate())
    }

    private fun zip(target: Path, vararg entries: String) {
        ZipOutputStream(Files.newOutputStream(target)).use { z ->
            for (e in entries) { z.putNextEntry(ZipEntry(e)); if (!e.endsWith("/")) z.write(e.encodeToByteArray()); z.closeEntry() }
        }
    }

    private fun windows(): Pair<Path, WindowsInstaller> {
        val prog = tmp().resolve("DayWork").also { Files.createDirectories(it.resolve("data")) }
        prog.resolve("DayWork.exe").writeBytes(byteArrayOf(1))
        return prog to WindowsInstaller(prog.resolve("DayWork.exe"), pid = 77, launch = {}, exit = {})
    }

    @Test
    fun windowsZipIsCheckedAndStaged() = runTest {
        val (prog, inst) = windows()
        assertTrue(inst.canInstall)
        val good = prog.resolve("good.zip")
        zip(good, "LICENSE.txt", "DayWork/", "DayWork/DayWork.exe", "DayWork/app/DayWork.cfg", "DayWork/runtime/bin/java.dll", "DayWork/DayWork-Handbuch.html")
        assertTrue(inst.install(io(good), "1.5.0"))
        assertTrue(prog.resolve(".update/neu/DayWork/runtime/bin/java.dll").exists())
        assertTrue(prog.resolve(".update/update.cmd").exists())
        assertFalse(good.exists(), "the downloaded ZIP is removed after unpacking")

        val slip = prog.resolve("slip.zip")
        zip(slip, "DayWork/DayWork.exe", "DayWork/app/a", "DayWork/runtime/r", "../evil.txt")
        assertFalse(inst.install(io(slip), "1.5.0"))
        assertFalse(prog.resolve(".update/evil.txt").exists() || prog.resolveSibling("evil.txt").exists() || prog.resolve("evil.txt").exists())

        val noRuntime = prog.resolve("bad.zip")
        zip(noRuntime, "DayWork/DayWork.exe", "DayWork/app/a")
        assertFalse(inst.install(io(noRuntime), "1.5.0"))
        assertTrue(prog.resolve("data").exists())
    }

    @Test
    fun windowsScriptNeverTouchesData() {
        val s = windowsUpdateScript("C:\\Tools\\DayWork", "C:\\Tools\\DayWork\\.update\\neu\\DayWork", "1.5.0", 4711)
        assertFalse(s.contains("data", ignoreCase = true), s)
        for (x in listOf("DayWork.exe.vorher", "app.vorher", "runtime.vorher", "gestartet-1.5.0", "fehlgeschlagen-1.5.0", "4711", "DayWork-Handbuch.html"))
            assertTrue(x in s, "script lacks $x")
        assertTrue(s.lines().none { it.contains("rmdir") && !it.contains(".vorher") && !it.contains("\\app\"") && !it.contains("\\runtime\"") && !it.contains("\\neu\"") }, "rmdir only on known folders")
    }

    @Test
    fun unpackagedRunsOnlyLink() {
        assertFalse(desktopInstaller(emptyMap(), emptyMap(), "Linux", pid = 1, exit = {}).canInstall)
        assertFalse(desktopInstaller(emptyMap(), emptyMap(), "Windows 11", pid = 1, exit = {}).canInstall)
    }
}
