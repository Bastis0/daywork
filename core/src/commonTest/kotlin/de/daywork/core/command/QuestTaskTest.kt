package de.daywork.core.command

import de.daywork.core.event.Event
import de.daywork.core.event.EventCodec
import de.daywork.core.event.Payload
import de.daywork.core.event.TaskChanged
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.WorkStarted
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.QuestColor
import de.daywork.core.projection.Projection
import de.daywork.core.projection.Projector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class QuestTaskTest {
    private val a = DeviceId("Pixel-8_a3f2")
    private val b = DeviceId("Laptop_0b1c")
    private val events = mutableListOf<Event>()
    private var minute = 0
    private val day = LocalDate(2026, 11, 24)

    private fun now() = Instant.parse("2026-11-24T08:00:00Z").plus(kotlin.time.Duration.parse("${minute}m"))
    private fun add(ps: List<Payload>, device: DeviceId = a): List<Event> {
        minute++
        val es = ps.map { Event(EntityId.random(), device, events.size + 1L, now(), 60, it) }
        events += es
        return es
    }
    private val p: Projection get() = Projector.project(events)
    private val s get() = p.quests

    @Test
    fun questLifecycle() {
        add(QuestCommands.create(s, "Cast-NG", "rocket", null, ""))
        add(QuestCommands.create(s, "Familie", "heart", null, ""))
        val cast = s.activeQuests.first()
        assertEquals(listOf("Cast-NG", "Familie"), s.activeQuests.map { it.name })
        assertEquals(QuestColor.Palette(0), cast.color)
        assertEquals(QuestColor.Palette(1), s.activeQuests[1].color)
        add(QuestCommands.complete(s, cast.id))
        assertEquals(listOf("Cast-NG"), s.doneQuests.map { it.name })
        add(QuestCommands.reopen(s, cast.id))
        assertEquals(2, s.activeQuests.size)
        add(QuestCommands.delete(s, cast.id))
        assertEquals(listOf("Familie"), s.activeQuests.map { it.name })
        add(QuestCommands.restore(s, cast.id))
        assertEquals(cast.copy(history = s.quests.getValue(cast.id).history), s.quests.getValue(cast.id))
    }

    @Test
    fun questMoveTo() {
        listOf("A", "B", "C").forEach { add(QuestCommands.create(s, it, "rocket", null, "")) }
        add(QuestCommands.moveTo(s, s.activeQuests.last().id, 0))
        assertEquals(listOf("C", "A", "B"), s.activeQuests.map { it.name })
    }

    @Test
    fun taskCreateTopAndBottom() {
        add(TaskCommands.create(s, "a", day, null, top = false))
        add(TaskCommands.create(s, "b", day, null, top = false))
        add(TaskCommands.create(s, "c", day, null, top = true))
        assertEquals(listOf("c", "a", "b"), s.tasksOn(day).map { it.title })
    }

    @Test
    fun taskFieldsLatestWins() {
        add(TaskCommands.create(s, "Bericht", day, null, top = false))
        val t = s.tasksOn(day).single()
        val base = t.history.last().id
        val lost = add(listOf(TaskChanged(t.id, title = "Bericht A", base = base)), a).single()
        add(listOf(TaskChanged(t.id, title = "Bericht B", base = base)), b)
        assertEquals("Bericht B", s.tasks.getValue(t.id).title)
        val hint = s.hints.single()
        assertEquals("title", hint.field)
        assertEquals("Bericht B", hint.kept)
        assertEquals("Bericht A", hint.lost)
        assertEquals(lost.id, hint.event)
    }

    @Test
    fun sequentialEditsGiveNoHint() {
        add(TaskCommands.create(s, "Bericht", day, null, top = false))
        val t = s.tasksOn(day).single()
        add(TaskCommands.change(s, t.id, title = "A"), a)
        add(TaskCommands.change(s, t.id, title = "B"), b)
        assertEquals("B", s.tasks.getValue(t.id).title)
        assertTrue(s.hints.isEmpty())
    }

    @Test
    fun restoreAfterDeleteIsAnEvent() {
        add(TaskCommands.create(s, "Mail", day, null, top = false))
        val t = s.tasksOn(day).single()
        add(TaskCommands.delete(s, t.id))
        // Device B only sees A's events (copied file): same projection.
        val onB = Projector.project(events.toList()).quests
        assertTrue(onB.tasksOn(day).isEmpty())
        add(TaskCommands.restore(s, t.id))
        val again = Projector.project(events.toList()).quests
        assertEquals(listOf("Mail"), again.tasksOn(day).map { it.title })
        assertEquals(listOf("task.created", "task.deleted", "task.restored"),
            again.tasks.getValue(t.id).history.map { EventCodec.encodeLine(it).substringAfter("\"type\":\"").substringBefore('"') })
    }

    @Test
    fun deleteKeepsTimers() {
        add(TaskCommands.create(s, "Mail", day, null, top = false))
        val t = s.tasksOn(day).single()
        add(listOf(TaskTimerStarted(EntityId.random(), t.id, null, now())))
        add(TaskCommands.delete(s, t.id))
        assertEquals(1, p.timers.size)
    }

    @Test
    fun reorderMidpoint() {
        add(TaskCommands.create(s, "a", day, null, top = false))
        add(TaskCommands.create(s, "b", day, null, top = false))
        add(TaskCommands.create(s, "c", day, null, top = false))
        val (ta, tb, tc) = s.tasksOn(day)
        add(TaskCommands.reorder(s, tc.id, before = tb.id))
        assertEquals((ta.order + tb.order) / 2, s.tasks.getValue(tc.id).order)
        assertEquals(listOf("a", "c", "b"), s.tasksOn(day).map { it.title })
        add(TaskCommands.reorder(s, ta.id, before = null))
        assertEquals(listOf("c", "b", "a"), s.tasksOn(day).map { it.title })
    }

    @Test
    fun moveAndDone() {
        add(TaskCommands.create(s, "Mail", day, null, top = false))
        val t = s.tasksOn(day).single()
        add(TaskCommands.move(s, t.id, day.plusDays(1)))
        add(TaskCommands.setDone(s, t.id, true))
        val moved = s.tasks.getValue(t.id)
        assertEquals(day.plusDays(1), moved.date)
        assertTrue(moved.done)
        add(TaskCommands.change(s, t.id, quest = null, clearQuest = true))
        assertEquals(null, s.tasks.getValue(t.id).quest)
    }

    @Test
    fun newTypesWriteV2() {
        val task = add(TaskCommands.create(s, "Mail", day, null, top = false)).single()
        val work = add(listOf(WorkStarted(EntityId.random(), now(), null))).single()
        assertTrue(EventCodec.encodeLine(task).contains("\"v\":2"))
        assertTrue(EventCodec.encodeLine(work).contains("\"v\":1"))
        assertEquals(task, EventCodec.decodeLine(EventCodec.encodeLine(task)))
    }

    @Test
    fun blankTitleRejected() {
        assertFailsWith<IllegalArgumentException> { TaskCommands.create(s, "  ", day, null, top = false) }
        assertFailsWith<IllegalArgumentException> { QuestCommands.create(s, "", "rocket", null, "") }
        assertFailsWith<IllegalArgumentException> { TaskCommands.delete(s, EntityId.random()) }
    }

    @Test
    fun changeBeforeCreateWaits() {
        val t = EntityId.random()
        add(listOf(TaskChanged(t, title = "später")), b)
        assertFalse(t in s.tasks)
        add(listOf(de.daywork.core.event.TaskCreated(t, "früher", day, null, 1.0)), a)
        // created at a later "at" here, but the change waits for the creation and applies afterwards
        assertEquals("später", s.tasks.getValue(t).title)
    }

    private fun LocalDate.plusDays(n: Int) = LocalDate.fromEpochDays(toEpochDays() + n)
}
