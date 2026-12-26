package de.daywork.app.ui.plan

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Monday of the ISO week of [d]. */
fun mondayOf(d: LocalDate): LocalDate = d.minus(d.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

/** Monday to Sunday from [monday]. */
fun weekDays(monday: LocalDate): List<LocalDate> = (0 until 7).map { monday.plus(it, DateTimeUnit.DAY) }

/** Seven columns fill [available]; below 120 dp each the row scrolls instead. */
fun planColumnWidth(available: Dp, gap: Dp): Dp = max(120.dp, (available - gap * 6) / 7)
