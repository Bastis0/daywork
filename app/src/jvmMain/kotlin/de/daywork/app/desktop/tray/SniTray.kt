package de.daywork.app.desktop.tray

import de.daywork.app.platform.StatusSnapshot
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/**
 * Linux tray: own StatusNotifierItem over D-Bus (spike: AWT tray crashes under KDE Wayland) with a native
 * `com.canonical.dbusmenu` menu. Updates are throttled; the status is always "Active" (never NeedsAttention).
 */
class SniTray private constructor(
    private val conn: DBusConnection,
    private val busName: String,
    private val actions: TrayActions,
) : Tray {
    @Volatile private var snapshot: StatusSnapshot? = null
    @Volatile private var windowVisible = true
    @Volatile private var menu: List<TrayMenuItem> = emptyList()
    @Volatile private var revision = 1L
    private val throttle = TrayThrottle()
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "daywork-tray").apply { isDaemon = true } }
    private var lostTimer: ScheduledFuture<*>? = null

    private val item = object : StatusNotifierItem, Properties {
        override fun getObjectPath() = ITEM_PATH
        override fun Activate(x: Int, y: Int) = actions.toggleWindow()
        override fun SecondaryActivate(x: Int, y: Int) = actions.toggleWindow()
        override fun ContextMenu(x: Int, y: Int) = Unit   // Plasma uses the Menu property
        override fun Scroll(delta: Int, orientation: String) = Unit

        private fun props(): Map<String, Variant<*>> {
            val s = snapshot
            val running = s?.running == true
            return mapOf(
                "Category" to Variant("ApplicationStatus"),
                "Id" to Variant("daywork"),
                "Title" to Variant("DayWork"),
                "Status" to Variant("Active"),
                "ItemIsMenu" to Variant(false),
                "Menu" to Variant(DBusPath(MENU_PATH)),
                "IconName" to Variant(""),
                "IconPixmap" to Variant(appTrayPixmaps(running).map { Pixmap(it.size, it.size, it.argb) }, "a(iiay)"),
                "ToolTip" to Variant(ToolTip("", emptyList(), "DayWork", s?.tooltip ?: ""), "(sa(iiay)ss)"),
            )
        }

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String?, prop: String?): A = props()[prop]?.value as A
        override fun <A : Any?> Set(iface: String?, prop: String?, value: A) = Unit
        override fun GetAll(iface: String?): Map<String, Variant<*>> = props()
    }

    private val menuObject = object : DBusMenu, Properties {
        override fun getObjectPath() = MENU_PATH

        private fun node(i: TrayMenuItem) = MenuLayout(
            i.id, mapOf("label" to Variant(i.label), "enabled" to Variant(i.enabled), "visible" to Variant(true)), emptyList(),
        )

        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): Tuple2<UInt32, MenuLayout> {
            val items = menu
            val root = MenuLayout(0, mapOf("children-display" to Variant("submenu")), items.map { Variant(node(it), "(ia{sv}av)") })
            val layout = if (parentId == 0) root else items.firstOrNull { it.id == parentId }?.let { node(it) } ?: root
            return Tuple2(UInt32(revision), layout)
        }

        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProperties> =
            menu.filter { ids.isEmpty() || it.id in ids }.map { ItemProperties(it.id, node(it).props) }

        override fun GetProperty(id: Int, name: String): Variant<*> =
            menu.firstOrNull { it.id == id }?.let { node(it).props[name] } ?: Variant("")

        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            if (eventId == "clicked") menu.firstOrNull { it.id == id && it.enabled }?.let { item -> timer.execute { actions.run(item.action) } }
        }

        override fun EventGroup(events: List<MenuEvent>): List<Int> {
            events.forEach { Event(it.id, it.eventId, it.data, it.timestamp) }
            return emptyList()
        }

        override fun AboutToShow(id: Int) = false
        override fun AboutToShowGroup(ids: List<Int>): Tuple2<List<Int>, List<Int>> = Tuple2(emptyList(), emptyList())

        private val props = mapOf(
            "Version" to Variant(UInt32(3)), "TextDirection" to Variant("ltr"), "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as"),
        )

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String?, prop: String?): A = props[prop]?.value as A
        override fun <A : Any?> Set(iface: String?, prop: String?, value: A) = Unit
        override fun GetAll(iface: String?): Map<String, Variant<*>> = props
    }

    private fun register() {
        conn.getRemoteObject(WATCHER, "/StatusNotifierWatcher", StatusNotifierWatcher::class.java).RegisterStatusNotifierItem(busName)
    }

    override fun update(s: StatusSnapshot, windowVisible: Boolean) {
        val oldRunning = snapshot?.running
        snapshot = s
        this.windowVisible = windowVisible
        // A disabled first line in Plasma's menu (the own Windows menu shows it in its header).
        val problem = s.protectionProblem?.let { TrayMenuItem(7, TrayAction.TOGGLE_WINDOW, "⚠ $it", enabled = false) }
        val newMenu = listOfNotNull(problem) + trayMenu(s, windowVisible)
        if (newMenu != menu) {
            menu = newMenu
            revision++
            runCatching { conn.sendMessage(DBusMenu.LayoutUpdated(MENU_PATH, UInt32(revision), 0)) }
        }
        if (throttle.shouldSend(s, System.currentTimeMillis())) {
            runCatching {
                if (oldRunning != s.running) conn.sendMessage(StatusNotifierItem.NewIcon(ITEM_PATH))
                conn.sendMessage(StatusNotifierItem.NewToolTip(ITEM_PATH))
            }
        }
    }

    private fun watchHost() {
        conn.addSigHandler(DBus.NameOwnerChanged::class.java) { sig ->
            if (sig.name != WATCHER) return@addSigHandler
            if (sig.newOwner.isNullOrEmpty()) {
                // Host gone (e.g. plasmashell restarts): give it 10 s to come back, otherwise show the window.
                lostTimer = timer.schedule({ actions.trayLost() }, 10, TimeUnit.SECONDS)
            } else {
                lostTimer?.cancel(false)
                runCatching { register() }
                actions.trayBack()
            }
        }
    }

    override fun close() {
        timer.shutdownNow()
        runCatching { conn.releaseBusName(busName) }
        runCatching { conn.close() }
    }

    companion object {
        const val WATCHER = "org.kde.StatusNotifierWatcher"
        private const val ITEM_PATH = "/StatusNotifierItem"
        private const val MENU_PATH = "/MenuBar"

        /** null when there is no session bus or no tray host (StatusNotifierWatcher) → window fallback. */
        fun tryStart(actions: TrayActions): SniTray? = try {
            val conn = DBusConnectionBuilder.forSessionBus().build()
            val dbus = conn.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            if (!dbus.NameHasOwner(WATCHER)) {
                conn.close()
                null
            } else {
                val name = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
                conn.requestBusName(name)
                val tray = SniTray(conn, name, actions)
                conn.exportObject(ITEM_PATH, tray.item)
                conn.exportObject(MENU_PATH, tray.menuObject)
                tray.register()
                tray.watchHost()
                tray
            }
        } catch (e: Throwable) {   // also LinkageError (e.g. a module missing in the packaged runtime): fall back to the window
            System.err.println("DayWork: tray not available: ${e::class.simpleName}: ${e.message}")
            e.printStackTrace()
            null
        }
    }
}
