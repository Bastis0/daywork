package de.daywork.app.desktop

import de.daywork.app.secrets.ProcessResult
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutostartTest {
    @Test
    fun linuxWritesAndDeletesDesktopFile() {
        val home = Files.createTempDirectory("dw-autostart")
        val a = LinuxAutostart(home, "/home/a/My Apps/DayWork-x86_64.AppImage")
        assertTrue(a.supported)
        assertFalse(a.enabled())
        assertTrue(a.set(true).isSuccess)
        val file = home.resolve("autostart/daywork.desktop")
        assertEquals(
            "[Desktop Entry]\nType=Application\nName=DayWork\nExec=\"/home/a/My Apps/DayWork-x86_64.AppImage\" --autostart\nX-GNOME-Autostart-enabled=true\n",
            file.readText(),
        )
        assertTrue(a.enabled())
        a.set(false)
        assertFalse(file.exists())
    }

    @Test
    fun linuxUnsupportedWithoutAppImage() {
        assertFalse(LinuxAutostart(Files.createTempDirectory("dw"), null).supported)
        assertTrue(LinuxAutostart(Files.createTempDirectory("dw"), null).set(true).isFailure)
    }

    @Test
    fun windowsCommands() {
        val calls = mutableListOf<List<String>>()
        var exit = 0
        val a = WindowsAutostart("C:\\Apps\\DayWork\\DayWork.exe") { args -> calls += args; ProcessResult(exit, "") }
        assertTrue(a.set(true).isSuccess)
        assertEquals(
            listOf("reg", "add", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run", "/v", "DayWork", "/t", "REG_SZ",
                "/d", "\\\"C:\\Apps\\DayWork\\DayWork.exe\\\" --autostart", "/f"),
            calls.last(),
        )
        a.set(false)
        assertEquals(listOf("reg", "delete", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run", "/v", "DayWork", "/f"), calls.last())
        assertTrue(a.enabled())
        assertEquals(listOf("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run", "/v", "DayWork"), calls.last())
        exit = 1
        assertFalse(a.enabled())
        assertTrue(a.set(true).isFailure)
        assertFalse(WindowsAutostart(null) { ProcessResult(0, "") }.supported)
    }
}
