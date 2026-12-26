package de.daywork.app.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.settings.HourFormat
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.cardRadiusDp
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.styledCard
import org.jetbrains.compose.resources.stringResource

/** „Jahr 2026“: all twelve months with Ist / Soll, green when reached, red when not, „Soll / –“ for months to come. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YearOverview(year: Int, months: List<YearMonth>, f: HourFormat, wide: Boolean, onMonth: (Int) -> Unit) {
    val a = appearance
    Column(Modifier.fillMaxWidth().styledCard(a, cardRadiusDp(a), colors.surface, colors.line).padding(14.dp)) {
        Text(stringResource(Res.string.year_box_title, "$year"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp), maxItemsInEachRow = if (wide) 4 else 2,
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (m in months) MonthCell(m, f, Modifier.weight(1f), onMonth)
        }
    }
}

@Composable
private fun MonthCell(m: YearMonth, f: HourFormat, modifier: Modifier, onMonth: (Int) -> Unit) {
    val name = Format.monthName(m.month)
    val soll = Format.duration(m.soll, f)
    val ist = m.ist?.let { Format.duration(it, f) } ?: "–"
    val color = when (m.state) {
        MonthState.REACHED, MonthState.RUNNING_REACHED -> colors.positive
        MonthState.MISSED, MonthState.RUNNING_MISSED -> colors.negative
        MonthState.FUTURE, MonthState.NO_SOLL -> colors.ink2
    }
    val status = stringResource(
        when (m.state) {
            MonthState.REACHED, MonthState.RUNNING_REACHED -> Res.string.month_reached
            MonthState.MISSED, MonthState.RUNNING_MISSED -> Res.string.month_missed
            MonthState.FUTURE -> Res.string.month_open
            MonthState.NO_SOLL -> Res.string.month_no_soll
        },
    )
    val running = m.state == MonthState.RUNNING_REACHED || m.state == MonthState.RUNNING_MISSED
    val runningText = stringResource(Res.string.month_running)
    val desc = stringResource(Res.string.month_row_desc, name, ist, soll, status) + if (running) ", $runningText" else ""
    val clickable = m.state != MonthState.FUTURE
    Row(
        modifier.heightIn(min = 48.dp).background(colors.elevated, RoundedCornerShape(10.dp))
            .then(if (clickable) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { onMonth(m.month) } else Modifier)
            .clearAndSetSemantics { contentDescription = desc }.padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(36.dp).background(color, RoundedCornerShape(2.dp)))
        Column(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (running) Text(runningText, color = colors.ink2, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (m.ist == null) "$soll / –" else "$ist / $soll", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                m.diff?.let { Text(Format.diff(it, f), color = color, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
