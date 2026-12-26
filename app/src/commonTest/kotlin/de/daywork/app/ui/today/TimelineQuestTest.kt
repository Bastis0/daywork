package de.daywork.app.ui.today

import de.daywork.core.model.EntityId
import de.daywork.core.projection.Timer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class TimelineQuestTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private fun t(s: String) = Instant.parse(s)
    private val q = EntityId("q")

    @Test
    fun questBlocksSplitAtMidnight() {
        val timer = Timer(EntityId("t"), EntityId("task"), q, t("2026-11-24T22:30:00Z"), t("2026-11-24T23:30:00Z"))
        val day1 = questBlocks(listOf(timer), LocalDate(2026, 11, 24), zone, t("2026-11-25T10:00:00Z"))
        val day2 = questBlocks(listOf(timer), LocalDate(2026, 11, 25), zone, t("2026-11-25T10:00:00Z"))
        assertEquals(listOf(QuestBlock(timer.id, timer.task, q, 23 * 60 + 30, 1440, false)), day1)
        assertEquals(listOf(QuestBlock(timer.id, timer.task, q, 0, 30, false)), day2)
    }

    @Test
    fun runningBlockGrowsToNow() {
        val timer = Timer(EntityId("t"), EntityId("task"), null, t("2026-11-24T08:00:00Z"), null)
        val b = questBlocks(listOf(timer), LocalDate(2026, 11, 24), zone, t("2026-11-24T09:15:00Z")).single()
        assertEquals(9 * 60 to 10 * 60 + 15, b.fromMin to b.toMin)
        assertEquals(true, b.running)
    }
}
