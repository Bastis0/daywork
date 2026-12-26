package de.daywork.app.ui.today

import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.projection.Section
import de.daywork.core.projection.Timer
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus

enum class BlockKind { WORK, GAP, RUNNING }

/** A block of the day timeline in minutes since local midnight (0..1440). */
data class TimelineBlock(val kind: BlockKind, val fromMin: Int, val toMin: Int, val place: Place?)

/**
 * Work blocks of [date] (overlaps shown once, like the sums), gaps between them, the running section up to [now].
 * Times are clipped to the day; minutes are counted from the day's start, so DST days stay consistent.
 */
fun timelineBlocks(sections: List<Section>, date: LocalDate, zone: TimeZone, now: Instant): List<TimelineBlock> {
    val dayStart = date.atStartOfDayIn(zone)
    val dayEnd = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    fun minutes(t: Instant) = ((t - dayStart).inWholeMinutes).toInt()
    data class Span(var from: Instant, var to: Instant, var running: Boolean, val place: Place?)
    val spans = sections
        .map { Span(maxOf(it.start, dayStart), minOf(it.end ?: now, dayEnd), it.end == null, it.place) }
        .filter { it.to > it.from }
        .sortedBy { it.from }
    val merged = mutableListOf<Span>()
    for (s in spans) {
        val last = merged.lastOrNull()
        if (last != null && s.from <= last.to) {
            if (s.to > last.to) last.to = s.to
            last.running = last.running || s.running
        } else merged += s.copy()
    }
    val result = mutableListOf<TimelineBlock>()
    merged.forEachIndexed { i, s ->
        if (i > 0) result += TimelineBlock(BlockKind.GAP, minutes(merged[i - 1].to), minutes(s.from), null)
        result += TimelineBlock(if (s.running) BlockKind.RUNNING else BlockKind.WORK, minutes(s.from), minutes(s.to), s.place)
    }
    return result
}

/** A time entry on the day timeline (lane right of the work track), minutes since local midnight. */
data class QuestBlock(val timer: EntityId, val task: EntityId, val quest: EntityId?, val fromMin: Int, val toMin: Int, val running: Boolean)

/** Time entries of [date], cut at midnight; a running one up to [now]. */
fun questBlocks(timers: List<Timer>, date: LocalDate, zone: TimeZone, now: Instant): List<QuestBlock> {
    val dayStart = date.atStartOfDayIn(zone)
    val dayEnd = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return timers.mapNotNull { t ->
        val from = maxOf(t.start, dayStart)
        val to = minOf(t.end ?: now, dayEnd)
        if (to <= from) null
        else QuestBlock(t.id, t.task, t.quest, (from - dayStart).inWholeMinutes.toInt(), (to - dayStart).inWholeMinutes.toInt(), t.end == null)
    }.sortedBy { it.fromMin }
}

/** Shown hours: 06:00–22:00, extended to full hours around blocks and the now line. */
fun visibleRange(blocks: List<TimelineBlock>, now: Int?): Pair<Int, Int> {
    val mins = blocks.flatMap { listOf(it.fromMin, it.toMin) } + listOfNotNull(now)
    val from = minOf(6 * 60, (mins.minOrNull() ?: 6 * 60) / 60 * 60)
    val to = maxOf(22 * 60, ((mins.maxOrNull() ?: 0) + 59) / 60 * 60).coerceAtMost(24 * 60)
    return from to to
}
