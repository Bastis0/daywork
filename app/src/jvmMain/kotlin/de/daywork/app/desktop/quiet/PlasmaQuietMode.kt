@file:Suppress("FunctionName")

package de.daywork.app.desktop.quiet

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

@DBusInterfaceName("org.freedesktop.Notifications")
interface NotificationInhibitor : DBusInterface {
    fun Inhibit(desktopEntry: String, reason: String, hints: Map<String, Variant<*>>): UInt32
    fun UnInhibit(cookie: UInt32)
}

/**
 * KDE Plasma. The inhibition belongs to our own bus connection: Plasma ends it when the connection closes, so a crash
 * never leaves the system silent.
 */
class PlasmaQuietMode private constructor(private val conn: DBusConnection, private val reason: () -> String) : QuietMode {
    override val support = QuietSupport.FULL
    private val remote = conn.getRemoteObject(NAME, PATH, NotificationInhibitor::class.java)
    private var cookie: UInt32? = null

    override fun on() {
        if (cookie == null) cookie = remote.Inhibit("", reason(), emptyMap())
    }

    override fun off() {
        val c = cookie ?: return
        cookie = null
        remote.UnInhibit(c)
    }

    override fun close() {
        runCatching { conn.close() }
    }

    companion object {
        private const val NAME = "org.freedesktop.Notifications"
        private const val PATH = "/org/freedesktop/Notifications"

        /** null without a session bus, or if the desktop has no inhibitions (GNOME and others). */
        fun tryStart(reason: () -> String): QuietMode? = try {
            val conn = DBusConnectionBuilder.forSessionBus().withShared(false).build()
            try {
                conn.getRemoteObject(NAME, PATH, Properties::class.java).Get<Boolean>(NAME, "Inhibited")
                PlasmaQuietMode(conn, reason)
            } catch (e: Throwable) {
                runCatching { conn.close() }
                null
            }
        } catch (e: Throwable) {   // also LinkageError, as with the tray
            null
        }
    }
}
