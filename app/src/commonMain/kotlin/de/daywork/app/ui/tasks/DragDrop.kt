package de.daywork.app.ui.tasks

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import de.daywork.core.model.EntityId
import de.daywork.core.recurrence.DayTask
import kotlinx.datetime.LocalDate

/** Insert position for a drop at [y] among items given as (top, bottom): number of items whose center is above. */
fun dropIndex(items: List<Pair<Float, Float>>, y: Float): Int = items.count { (top, bottom) -> y > (top + bottom) / 2 }

/** Column under [x]; in a gap the nearer column; outside all columns null. */
fun columnAt(cols: List<ClosedFloatingPointRange<Float>>, x: Float): Int? {
    if (cols.isEmpty()) return null
    cols.indexOfFirst { x in it }.takeIf { it >= 0 }?.let { return it }
    if (x < cols.first().start || x > cols.last().endInclusive) return null
    return cols.indices.minBy { i -> minOf(kotlin.math.abs(cols[i].start - x), kotlin.math.abs(cols[i].endInclusive - x)) }
}

/**
 * Where to draw the dragged card inside a container at [container] (root coordinates): it keeps its offset to the
 * pointer from the moment it was grabbed.
 */
fun overlayOffset(cardTopLeft: Offset, startPointer: Offset, pointer: Offset, container: Offset): Offset =
    cardTopLeft + (pointer - startPointer) - container

/** Drag & drop of tasks between day columns ("Plan"). Positions are in root coordinates. */
class DragState {
    var dragging by mutableStateOf<DayTask?>(null)
    var pointer by mutableStateOf(Offset.Zero)
    var grab by mutableStateOf(Offset.Zero)
    /** Card's top left and the pointer when the drag started (root coordinates). */
    var cardTopLeft by mutableStateOf(Offset.Zero)
    var startPointer by mutableStateOf(Offset.Zero)
    val columns = mutableStateMapOf<LocalDate, Rect>()
    val items = mutableStateMapOf<EntityId, Pair<LocalDate, Rect>>()
    internal val sources = HashMap<String, Rect>()

    /** Where a drop at the pointer lands: date and the task to insert before (null = end). */
    fun target(): Pair<LocalDate, EntityId?>? {
        val cols = columns.entries.sortedBy { it.value.left }
        val i = columnAt(cols.map { it.value.left..it.value.right }, pointer.x) ?: return null
        val date = cols[i].key
        val inColumn = items.entries.filter { it.value.first == date && it.key != dragging?.task?.id }.sortedBy { it.value.second.top }
        val idx = dropIndex(inColumn.map { it.value.second.top to it.value.second.bottom }, pointer.y)
        return date to inColumn.getOrNull(idx)?.key
    }
}

/** Long press (phone, mouse) or [immediate] drag (desktop handle) starts dragging [t]. */
fun Modifier.dragSource(
    state: DragState, t: DayTask, onDrop: (DayTask, LocalDate, EntityId?) -> Unit, immediate: Boolean = false,
    /** The card registers its bounds as drop position; a handle inside it does not. */
    register: Boolean = !immediate,
): Modifier {
    // Bounds live in the state: the gesture coroutine outlives recompositions, a local variable would go stale.
    val key = "${t.task.id.value}:$immediate"
    val start: (Offset) -> Unit = { o ->
        val src = state.sources[key] ?: Rect.Zero
        state.dragging = t
        state.grab = o
        state.pointer = src.topLeft + o
        state.startPointer = state.pointer
        state.cardTopLeft = state.items[t.task.id]?.second?.topLeft ?: src.topLeft
    }
    val end: () -> Unit = {
        val target = state.target()
        val dragged = state.dragging
        state.dragging = null
        if (dragged != null && target != null) onDrop(dragged, target.first, target.second)
    }
    return this.onGloballyPositioned {
        val b = it.boundsInRoot()
        state.sources[key] = b
        if (register) state.items[t.task.id] = t.task.date to b
    }.pointerInput(key) {
        if (immediate) detectDragGestures(onDragStart = start, onDragEnd = end, onDragCancel = { state.dragging = null }) { c, d -> c.consume(); state.pointer += d }
        else detectDragGesturesAfterLongPress(onDragStart = start, onDragEnd = end, onDragCancel = { state.dragging = null }) { c, d -> c.consume(); state.pointer += d }
    }
}
