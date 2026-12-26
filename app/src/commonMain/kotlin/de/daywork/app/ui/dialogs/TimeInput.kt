package de.daywork.app.ui.dialogs

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Accepts `8`, `830`, `8:30`, `08.30`, `0830`; null for anything else. */
fun parseTimeInput(text: String): LocalTime? {
    val s = text.trim()
    val (h, m) = when {
        Regex("""\d{1,2}""").matches(s) -> s.toInt() to 0
        Regex("""\d{3,4}""").matches(s) -> s.dropLast(2).toInt() to s.takeLast(2).toInt()
        Regex("""\d{1,2}[:.]\d{2}""").matches(s) -> s.split(':', '.').let { it[0].toInt() to it[1].toInt() }
        else -> return null
    }
    return if (h in 0..23 && m in 0..59) LocalTime(h, m) else null
}

/** Accepts `24.11.2026`, `24. 11. 2026`, `24.11.` (in [defaultYear]), day-first `24/11/2026`, `2026-11-24`; null for invalid dates. */
fun parseDateInput(text: String, defaultYear: Int): LocalDate? {
    val s = text.trim()
    return runCatching {
        Regex("""(\d{1,2})\. ?(\d{1,2})\. ?(\d{4})?|(\d{1,2})/(\d{1,2})(?:/(\d{4}))?""").matchEntire(s)?.let {
            val (d, m, y) = it.groupValues.drop(1).chunked(3).first { g -> g[0].isNotEmpty() }
            LocalDate(y.ifEmpty { "$defaultYear" }.toInt(), m.toInt(), d.toInt())
        } ?: Regex("""\d{4}-\d{2}-\d{2}""").matchEntire(s)?.let { LocalDate.parse(s) }
    }.getOrNull()
}

/**
 * Local date + time → instant. In a DST gap (e.g. 02:30 on the spring change) the first valid instant after the gap
 * start is used (03:00); in the autumn overlap the earlier offset.
 */
fun combine(date: LocalDate, time: LocalTime, zone: TimeZone): Instant {
    val wanted = LocalDateTime(date, time)
    var t = wanted.toInstant(zone)
    if (t.toLocalDateTime(zone) != wanted) {
        while ((t - 1.minutes).toLocalDateTime(zone) >= wanted) t -= 1.minutes
    }
    return t
}

/** End of a section entered as times on [date]: an end not after the start lies on the next day. */
fun endInstant(date: LocalDate, start: LocalTime, end: LocalTime, zone: TimeZone): Instant =
    combine(if (end <= start) date.plus(1, DateTimeUnit.DAY) else date, end, zone)
