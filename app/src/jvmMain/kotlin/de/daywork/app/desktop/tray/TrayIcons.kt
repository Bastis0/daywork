package de.daywork.app.desktop.tray

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage

/** ARGB32 pixels in network byte order (as the StatusNotifierItem spec wants). */
class TrayPixmap(val size: Int, val argb: ByteArray) {
    fun toImage(): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until size) for (x in 0 until size) {
            val i = (y * size + x) * 4
            val v = ((argb[i].toInt() and 0xFF) shl 24) or ((argb[i + 1].toInt() and 0xFF) shl 16) or
                ((argb[i + 2].toInt() and 0xFF) shl 8) or (argb[i + 3].toInt() and 0xFF)
            img.setRGB(x, y, v)
        }
        return img
    }
}

/** Colours of the tray clock and its „Arbeit läuft" dot. GREEN ships since 1.3.0 (Bastian, 27.11.2026); ORANGE was the old icon. */
class TrayColors(val clock: Color, val dot: Color) {
    companion object {
        val ORANGE = TrayColors(Color(0xF2, 0xB8, 0x5C), Color(0x74, 0xB5, 0x8C))
        /** Mid fir green reads on light and dark panels (about 3.5:1 and 4:1); the dot turns amber so it is not green on green. */
        val GREEN = TrayColors(Color(0x3A, 0x8F, 0x5C), Color(0xF2, 0xB8, 0x5C))
    }
}

/** The dot must be told apart from the clock: a clearly different hue (at least 60°) or 3:1 contrast. */
fun dotStandsOut(c: TrayColors): Boolean {
    fun hue(x: Color) = Color.RGBtoHSB(x.red, x.green, x.blue, null)[0] * 360f
    val d = kotlin.math.abs(hue(c.clock) - hue(c.dot)).let { minOf(it, 360f - it) }
    fun lum(x: Color): Double {
        fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(x.red) + 0.7152 * ch(x.green) + 0.0722 * ch(x.blue)
    }
    val (a, b) = lum(c.clock) to lum(c.dot)
    return d >= 60f || (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05) >= 3.0
}

/** The clock of the app icon without its dark disc (Bastian, 24.11.2026); a dot bottom right while work runs. */
fun goldTrayIcon(running: Boolean, size: Int, colors: TrayColors = TrayColors.GREEN): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    val c = size / 2.0
    val r = size * .46
    val hole = r * .67   // proportions of the app icon
    val clock = Area(Ellipse2D.Double(c - r, c - r, 2 * r, 2 * r))
    // Cut out from 4 to 12 o'clock (angles count from 3 o'clock, counterclockwise).
    clock.subtract(Area(Arc2D.Double(c - hole, c - hole, 2 * hole, 2 * hole, 90.0, 240.0, Arc2D.PIE)))
    fun dot(d: Double) = Area(Ellipse2D.Double(size - size * .23 - d / 2, size - size * .23 - d / 2, d, d))
    if (running) clock.subtract(dot(size * .56))   // a gap keeps the dot apart from the gold
    g.color = colors.clock
    g.fill(clock)
    if (running) {
        g.color = colors.dot
        g.fill(dot(size * .42))
    }
    g.dispose()
    return img
}

/** Computed once per state, panels ask for it often. */
private val appPixmaps: Map<Boolean, List<TrayPixmap>> by lazy {
    listOf(false, true).associateWith { running -> listOf(16, 22, 24, 32, 44, 48, 64).map { goldTrayIcon(running, it).toPixmap() } }
}

fun appTrayPixmaps(running: Boolean): List<TrayPixmap> = appPixmaps.getValue(running)

internal fun BufferedImage.toPixmap(): TrayPixmap {
    val data = ByteArray(width * height * 4)
    for (y in 0 until height) for (x in 0 until width) {
        val v = getRGB(x, y)
        for (n in 0..3) data[(y * width + x) * 4 + n] = (v ushr (24 - 8 * n)).toByte()
    }
    return TrayPixmap(width, data)
}
