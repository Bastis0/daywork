package de.daywork.app.ui.today

import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.projection.Section
import de.daywork.app.ui.today.BlockKind.GAP
import de.daywork.app.ui.today.BlockKind.RUNNING
import de.daywork.app.ui.today.BlockKind.WORK
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class TimelineTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val day = LocalDate.parse("2026-11-24")
    private fun at(hhmm: String, d: LocalDate = day): Instant = LocalDateTime.parse("${d}T$hhmm").toInstant(zone)
    private fun s(from: String, to: String?, place: Place? = Place.OFFICE, d: LocalDate = day) =
        Section(EntityId.random(), at(from, d), to?.let { at(it) }, place, DeviceId("x_0001"), false, emptyList())
    private fun m(hhmm: String) = hhmm.substringBefore(':').toInt() * 60 + hhmm.substringAfter(':').toInt()

    @Test
    fun timelineBlocksFromSections() {
        val blocks = timelineBlocks(listOf(s("08:02", "10:15"), s("11:40", "12:30"), s("13:10", null)), day, zone, at("15:47"))
        assertEquals(
            listOf(
                TimelineBlock(WORK, m("08:02"), m("10:15"), Place.OFFICE),
                TimelineBlock(GAP, m("10:15"), m("11:40"), null),
                TimelineBlock(WORK, m("11:40"), m("12:30"), Place.OFFICE),
                TimelineBlock(GAP, m("12:30"), m("13:10"), null),
                TimelineBlock(RUNNING, m("13:10"), m("15:47"), Place.OFFICE),
            ),
            blocks,
        )
    }

    @Test
    fun timelineClipsSectionFromYesterday() {
        val yesterday = LocalDate.parse("2026-11-23")
        val blocks = timelineBlocks(listOf(s("22:00", "01:00", d = yesterday)), day, zone, at("09:00"))
        assertEquals(listOf(TimelineBlock(WORK, 0, 60, Place.OFFICE)), blocks)
    }

    @Test
    fun overlappingSectionsAreShownOnce() {
        val blocks = timelineBlocks(listOf(s("08:00", "12:00"), s("11:00", "13:00", Place.HOME)), day, zone, at("15:00"))
        assertEquals(listOf(TimelineBlock(WORK, m("08:00"), m("13:00"), Place.OFFICE)), blocks)
    }

    @Test
    fun rangeCoversSixToTwentyTwoAndExtends() {
        assertEquals(6 * 60 to 22 * 60, visibleRange(emptyList(), now = null))
        assertEquals(5 * 60 to 23 * 60, visibleRange(listOf(TimelineBlock(WORK, m("05:30"), m("22:30"), null)), now = null))
    }
}
