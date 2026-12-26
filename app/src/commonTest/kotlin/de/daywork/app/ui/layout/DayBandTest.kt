package de.daywork.app.ui.layout

import de.daywork.app.ui.today.BlockKind
import de.daywork.app.ui.today.TimelineBlock
import de.daywork.core.model.EntityId
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Task
import de.daywork.core.recurrence.DayTask
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class DayBandTest {
    private val day = LocalDate(2026, 11, 24)
    private fun task(title: String, time: PlannedTime?, done: Boolean = false) =
        DayTask(Task(EntityId.random(), title, day, null, done, "", 0.0, null, null, false, emptyList(), time), false)

    @Test
    fun bandEmptyDay() {
        assertEquals(420 to 1140, bandRange(emptyList(), emptyList(), emptyList(), 600))
        assertEquals(420 to 1140, bandRange(emptyList(), emptyList(), emptyList(), null))
    }

    @Test
    fun bandClipsAndExtends() {
        val sinceYesterday = TimelineBlock(BlockKind.RUNNING, 0, 600, null)   // timelineBlocks already clips to the day
        assertEquals(0, bandRange(listOf(sinceYesterday), emptyList(), emptyList(), 600).first)
        val planned = plannedBlocks(listOf(
            task("Spät", PlannedTime(LocalTime(19, 30), LocalTime(20, 15))),
            task("Erledigt", PlannedTime(LocalTime(9, 0), LocalTime(10, 0)), done = true),
            task("Ohne Zeit", null),
            task("Früh", PlannedTime(LocalTime(8, 0), LocalTime(8, 30))),
        ))
        assertEquals(listOf("Früh", "Spät"), planned.map { it.title })
        assertEquals(1170, planned.last().fromMin)
        assertEquals(420 to 1260, bandRange(emptyList(), emptyList(), planned, 600))
        assertEquals(420 to 1320, bandRange(emptyList(), emptyList(), emptyList(), 1290))   // now line at 21:30
    }

    @Test
    fun hourLabels() {
        assertEquals("07", bandHourLabel(420, true))
        assertEquals("7", bandHourLabel(420, false))
        assertEquals("1", bandHourLabel(780, false))
        assertEquals("12", bandHourLabel(720, false))
        assertEquals("12", bandHourLabel(0, false))
    }

    @Test
    fun plannedAcrossMidnightEndsAtMidnight() {
        val b = plannedBlocks(listOf(task("Nacht", PlannedTime(LocalTime(23, 0), LocalTime(0, 30)))))
        assertEquals(1380, b.single().fromMin)
        assertEquals(1440, b.single().toMin)
    }
}
