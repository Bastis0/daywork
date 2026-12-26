package de.daywork.app.desktop.tray

import de.daywork.app.platform.StatusSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class TrayLogicTest {
    private val s = StatusSnapshot(
        running = false, runningSince = null, place = null, todayIstMinutes = 0, todaySollMinutes = 480, todayDiffMinutes = -480,
        todayLine = "", weekLine = "", monthLine = "", tooltip = "Arbeit 0:00 / 8:00 · −8:00", date = LocalDate(2026, 11, 24), syncConfigured = true,
    )

    @Test
    fun throttle() {
        val t = TrayThrottle()
        assertTrue(t.shouldSend(s, 0))
        assertFalse(t.shouldSend(s, 1_000))                                       // nothing changed
        assertFalse(t.shouldSend(s.copy(tooltip = "Arbeit 0:01 …"), 30_000))     // text change within 60 s
        assertTrue(t.shouldSend(s.copy(tooltip = "Arbeit 0:01 …"), 61_000))      // after 60 s
        assertTrue(t.shouldSend(s.copy(tooltip = "Arbeit 0:01 …", running = true), 62_000))   // state change at once
        assertTrue(t.shouldSend(s.copy(tooltip = "Arbeit 0:01 …", running = true, date = LocalDate(2026, 11, 25)), 63_000))
    }

    @Test
    fun throttleSendsAProtectionProblemAtOnce() {
        val t = TrayThrottle()
        assertTrue(t.shouldSend(s, 0))
        assertTrue(t.shouldSend(s.copy(protectionProblem = "Passwort nötig"), 1_000))
        assertTrue(t.shouldSend(s, 2_000))
    }

    @Test
    fun menuStopped() {
        val m = trayMenu(s, windowVisible = false)
        assertEquals(listOf("▶ Büro", "▶ Homeoffice", "Jetzt synchronisieren", "Öffnen", "Beenden"), m.map { it.label })
        assertTrue(m.all { it.enabled })
    }

    @Test
    fun menuRunningAndNoSync() {
        val m = trayMenu(s.copy(running = true, syncConfigured = false), windowVisible = true)
        assertEquals(listOf("■ Stopp", "Jetzt synchronisieren", "Schließen", "Beenden"), m.map { it.label })
        assertFalse(m.first { it.action == TrayAction.SYNC }.enabled)
    }

    @Test
    fun ownMenuGroupsLabelsAndPosition() {
        val m = trayMenu(s, windowVisible = false)
        assertEquals(listOf("Büro", "Homeoffice", "Jetzt synchronisieren", "Öffnen", "Beenden"), m.map { plainLabel(it) })
        assertEquals(m, trayMenuGroups(m).flatten())
        assertEquals(listOf(2, 2, 1), trayMenuGroups(m).map { it.size })
        val screen = java.awt.Rectangle(0, 0, 1920, 1040)
        // Pointer on the taskbar below the usable area: the menu stays above it.
        assertEquals(java.awt.Point(1800 - 272, 1040 - 300 - 8), trayMenuPosition(java.awt.Point(1800, 1070), 272, 300, listOf(screen)))
        assertEquals(java.awt.Point(8, 8), trayMenuPosition(java.awt.Point(2, 2), 272, 300, listOf(screen)))
    }

    @Test
    fun pixmapsCarryTheIcon() {
        for (running in listOf(false, true)) for (p in appTrayPixmaps(running)) {
            assertEquals(p.size * p.size * 4, p.argb.size)
            val icon = goldTrayIcon(running, p.size)
            val back = p.toImage()
            for (y in 0 until p.size) for (x in 0 until p.size) assertEquals(icon.getRGB(x, y), back.getRGB(x, y))
        }
    }

    @Test
    fun windowsWindowIconIsGreenOnTransparent() {
        val icons = de.daywork.app.desktop.windowIcons("Windows 11").map { it as java.awt.image.BufferedImage }
        assertEquals(listOf(16, 20, 24, 32, 40, 48, 64, 256), icons.map { it.width })
        for (i in icons) assertEquals(0, i.getRGB(0, 0) ushr 24)
        assertEquals(0xFF3A8F5C.toInt(), icons.last().getRGB(160, 96))
    }

    @Test
    fun linuxWindowIconUnchanged() {
        val big = de.daywork.app.desktop.windowIcons("Linux").last() as java.awt.image.BufferedImage
        assertEquals(0xFF14171A.toInt(), big.getRGB(30, 128))   // the dark disc
    }

    /** The EXE's icon: the same drawing in all sizes (packaging/windows/icon.py). */
    @Test
    fun icoHoldsAllSizes() {
        val b = java.io.File("../packaging/windows/daywork.ico").readBytes()
        fun u16(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        fun i32(o: Int) = u16(o) or (u16(o + 2) shl 16)
        val entries = (0 until u16(4)).map { n -> 6 + 16 * n }
        assertEquals(setOf(16, 20, 24, 32, 40, 48, 64, 256), entries.map { (b[it].toInt() and 0xFF).let { w -> if (w == 0) 256 else w } }.toSet())
        for (e in entries) {
            val size = (b[e].toInt() and 0xFF).let { if (it == 0) 256 else it }
            val img = javax.imageio.ImageIO.read(b.copyOfRange(i32(e + 12), i32(e + 12) + i32(e + 8)).inputStream())
            val gold = goldTrayIcon(false, size)
            for (y in 0 until size) for (x in 0 until size) {
                val want = gold.getRGB(x, y)
                // Edges may be smoothed a little differently on another system.
                if (want ushr 24 == 0 || want ushr 24 == 255) assertTrue(if (want ushr 24 == 0) img.getRGB(x, y) ushr 24 < 16 else img.getRGB(x, y) and 0xFFFFFF == want and 0xFFFFFF, "$size $x,$y")
            }
        }
    }

    /** Input of packaging/windows/icon.py; 512 and 1024 also for the website (docs/website/logo). */
    @Test
    fun writeIcons() {
        val dir = System.getenv("DAYWORK_ICONS") ?: return
        for (z in listOf(16, 20, 24, 32, 40, 48, 64, 256, 512, 1024)) javax.imageio.ImageIO.write(goldTrayIcon(false, z), "png", java.io.File(dir, "$z.png"))
    }

    @Test
    fun runningDotStandsOutFromClock() {
        assertTrue(dotStandsOut(TrayColors.ORANGE), "orange")
        assertTrue(dotStandsOut(TrayColors.GREEN), "green")
        val green = java.awt.Color(0x3A, 0x8F, 0x5C)
        assertTrue(!dotStandsOut(TrayColors(green, java.awt.Color(0x74, 0xB5, 0x8C))), "green dot on a green clock must be rejected")
        assertEquals(0xFF3A8F5C.toInt(), goldTrayIcon(running = false, size = 64, colors = TrayColors.GREEN).getRGB(40, 24))
        assertEquals(0xFFF2B85C.toInt(), goldTrayIcon(running = true, size = 64, colors = TrayColors.GREEN).getRGB(49, 49))
    }

    /** Orange vs green, idle vs running, on a light and a dark panel, for Bastian to compare (design refresh, task 5). */
    @Test
    fun writeIconComparison() {
        val dir = System.getenv("DAYWORK_ICON_COMPARE") ?: return
        val sizes = listOf(16, 22, 32, 64)
        val panels = listOf(java.awt.Color(0xEF, 0xF0, 0xF1), java.awt.Color(0x1E, 0x21, 0x24))
        val variants = listOf(TrayColors.ORANGE, TrayColors.GREEN)
        val cell = 80
        val img = java.awt.image.BufferedImage(cell * sizes.size * 2, cell * variants.size * panels.size, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        for ((pi, panel) in panels.withIndex()) for ((vi, v) in variants.withIndex()) {
            val y = (pi * variants.size + vi) * cell
            g.color = panel; g.fillRect(0, y, img.width, cell)
            for ((si, z) in sizes.withIndex()) for ((ri, running) in listOf(false, true).withIndex()) {
                val x = (si * 2 + ri) * cell
                g.drawImage(goldTrayIcon(running, z, v), x + (cell - z) / 2, y + (cell - z) / 2, null)
            }
        }
        g.dispose()
        javax.imageio.ImageIO.write(img, "png", java.io.File(dir, "tray-orange-vs-green.png"))
    }

    @Test
    fun goldIconIsTransparentAround() {
        val off = goldTrayIcon(running = false, size = 64)
        assertEquals(0xFF3A8F5C.toInt(), off.getRGB(40, 24))            // filled from 12 to 4 o'clock
        for ((x, y) in listOf(0 to 0, 24 to 24, 24 to 40, 36 to 46)) assertEquals(0, off.getRGB(x, y) ushr 24, "$x,$y")
        assertEquals(0xFFF2B85C.toInt(), goldTrayIcon(running = true, size = 64).getRGB(49, 49))
        System.getenv("PROBE")?.let { d ->
            for ((n, r) in listOf("off" to false, "on" to true)) for (z in listOf(16, 22, 32)) {
                javax.imageio.ImageIO.write(goldTrayIcon(r, z), "png", java.io.File(d, "gold-$n-$z.png"))
            }
        }
    }

    @Test
    fun menuFromKeyboardIsToldApartFromTheMouse() {
        var now = 0L
        val m = RecentMouse { now }
        assertTrue(m.keyboard())          // nothing pressed yet
        m.pressed()
        now += 300
        assertFalse(m.keyboard())         // the same right click
        now += 1_000
        assertTrue(m.keyboard())
    }

    @Test
    fun keyboardMenuOpensAtTheTaskbarCorner() {
        val screens = listOf(java.awt.Rectangle(0, 0, 1920, 1040))
        assertEquals(java.awt.Point(1920, 1040), trayCorner(screens))
        assertEquals(java.awt.Point(1920 - 272 - 8, 1040 - 300 - 8), trayMenuPosition(trayCorner(screens), 272, 300, screens))
        assertEquals(java.awt.Point(0, 0), trayCorner(emptyList()))
    }
}
