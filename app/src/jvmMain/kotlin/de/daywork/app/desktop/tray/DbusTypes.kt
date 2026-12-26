@file:Suppress("FunctionName")

package de.daywork.app.desktop.tray

import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

class Pixmap(@field:Position(0) val w: Int, @field:Position(1) val h: Int, @field:Position(2) val data: ByteArray) : Struct()

class ToolTip(
    @field:Position(0) val icon: String,
    @field:Position(1) val pixmaps: List<Pixmap>,
    @field:Position(2) val title: String,
    @field:Position(3) val text: String,
) : Struct()

@DBusInterfaceName("org.kde.StatusNotifierItem")
interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
}

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

/** One menu node: (ia{sv}av). */
class MenuLayout(
    @field:Position(0) val id: Int,
    @field:Position(1) val props: Map<String, Variant<*>>,
    @field:Position(2) val children: List<Variant<*>>,
) : Struct()

/** dbus-java needs generic tuples to learn the out types. */
class Tuple2<A, B>(@field:Position(0) val a: A, @field:Position(1) val b: B) : Tuple()

class ItemProperties(@field:Position(0) val id: Int, @field:Position(1) val props: Map<String, Variant<*>>) : Struct()

class MenuEvent(
    @field:Position(0) val id: Int,
    @field:Position(1) val eventId: String,
    @field:Position(2) val data: Variant<*>,
    @field:Position(3) val timestamp: UInt32,
) : Struct()


/** Menu protocol Plasma renders natively for the `Menu` property of an SNI item. */
@DBusInterfaceName("com.canonical.dbusmenu")
interface DBusMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): Tuple2<UInt32, MenuLayout>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProperties>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun EventGroup(events: List<MenuEvent>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): Tuple2<List<Int>, List<Int>>

    class LayoutUpdated(path: String, val revision: UInt32, val parent: Int) : DBusSignal(path, revision, parent)
}
