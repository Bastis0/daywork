package de.daywork.app.ui.quests

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.EmptyState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.theme.colors
import de.daywork.core.projection.Quest
import de.daywork.core.report.QuestReport
import org.jetbrains.compose.resources.stringResource

/** Quests area (Quest §3.5): metrics, Aktiv/Abgeschlossen, tiles with sparkline, "+ Neue Quest". */
@Composable
fun QuestsScreen(ui: UiState, state: AppState, showNewButton: Boolean = true, onOpen: (Quest?) -> Unit) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val totals = QuestReport.questTotals(ui.projection, ui.now)
    val week = QuestReport.weekMinutes(ui.projection, ui.today.date, ui.zone, ui.now).totalByQuest
    val active = ui.quests.activeQuests
    val done = ui.quests.doneQuests
    val list = if (showDone) done else active
    LazyVerticalGrid(GridCells.Adaptive(200.dp), Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.quests_subtitle), Modifier.weight(1f), color = colors.ink2)
                    if (showNewButton) Button(onClick = { onOpen(null) }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                        Icon(Icons.Add, null, Modifier.size(16.dp)); Text(stringResource(Terms.itemNew.res), Modifier.padding(start = 4.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(8.dp)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Metric(stringResource(Res.string.kpi_quest_hours_total), "${Format.questHours(totals.values.sum())} h", Modifier.weight(1f))
                    Metric(stringResource(Res.string.kpi_in_progress), active.size.toString(), Modifier.weight(1f))
                    Metric(stringResource(Res.string.kpi_done_quests), done.size.toString(), Modifier.weight(1f))
                }
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(!showDone, { showDone = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(Res.string.seg_active, active.size)) }
                    SegmentedButton(showDone, { showDone = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(Res.string.seg_done, done.size)) }
                }
                if (active.isEmpty() && done.isEmpty()) EmptyState(stringResource(Terms.itemsEmpty.res), stringResource(Terms.itemsEmptyHint.res))
            }
        }
        items(list, key = { it.id.value }) { q ->
            QuestTile(q, ui, week[q.id] ?: 0, totals[q.id] ?: 0, canMove = !showDone, index = list.indexOf(q), count = list.size,
                onOpen = { onOpen(q) }, onMove = { state.moveQuest(q.id, it) })
        }
        if (!showDone) item {
            val line = colors.lineStrong
            Box(
                Modifier.fillMaxWidth().heightIn(min = 120.dp).drawBehind {
                    drawRoundRect(line, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))), cornerRadius = CornerRadius(8.dp.toPx()))
                }.clickable { onOpen(null) },
                contentAlignment = Alignment.Center,
            ) { Text("+ " + stringResource(Terms.itemNew.res), color = colors.ink2) }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = colors.ink2, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun QuestTile(
    q: Quest, ui: UiState, weekMin: Int, totalMin: Int, canMove: Boolean, index: Int, count: Int,
    onOpen: () -> Unit, onMove: (Int) -> Unit,
) {
    val c = QuestColors.color(q.color, colors.dark, colors.ink3)
    val spark = QuestReport.sparkline(ui.projection, q.id, 8, ui.today.date, ui.zone, ui.now)
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 120.dp).background(colors.surface, shape).border(BorderStroke(1.dp, colors.line), shape)
            .clickable(onClickLabel = stringResource(Res.string.quest_open, q.name)) { onOpen() }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(QuestIcons.of(q.icon), null, Modifier.size(20.dp), tint = c)
            Text(q.name, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (q.countsAsWork) Text(stringResource(Res.string.tile_work), color = colors.positive, style = MaterialTheme.typography.labelSmall)
        }
        Text(stringResource(Res.string.tile_week, Format.questHours(weekMin)), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
        val sparkDesc = stringResource(Res.string.tile_spark_desc, spark.joinToString(" · ") { Format.questHours(it) })
        Sparkline(spark, c, Modifier.fillMaxWidth().height(24.dp).semantics { contentDescription = sparkDesc })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.tile_total, Format.questHours(totalMin)), Modifier.weight(1f), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
            if (canMove && count > 1) {
                IconButton(onClick = { onMove(index - 1) }, enabled = index > 0) { Icon(Icons.Back, stringResource(Res.string.quest_earlier, q.name), Modifier.size(16.dp)) }
                IconButton(onClick = { onMove(index + 1) }, enabled = index < count - 1) { Icon(Icons.Forward, stringResource(Res.string.quest_later, q.name), Modifier.size(16.dp)) }
            }
        }
    }
}
