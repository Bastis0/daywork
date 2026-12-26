package de.daywork.app.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

data class Bar(val label: String, val ist: Int, val soll: Int, val kind: BarKind, val description: String, val value: String = "")

/** Bars with a dashed soll line (mockup "Arbeitszeit pro Tag"); ABSENCE is outlined, not only colored. */
@Composable
fun DayBars(bars: List<Bar>) {
    val shape = RoundedCornerShape(8.dp)
    val sollLine = bars.filter { it.soll > 0 }.maxOfOrNull { it.soll }
    Column(Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.line, shape).padding(12.dp)) {
        Text(stringResource(Res.string.chart_title), style = MaterialTheme.typography.labelSmall, color = colors.ink2)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp)) {
            // The hours above each bar, as soon as a bar is wide enough for „10:30“ (week always, month on wide screens).
            val labels = bars.isNotEmpty() && (maxWidth - 3.dp * (bars.size - 1)) / bars.size >= 28.dp && bars.any { it.value.isNotEmpty() }
            val top = (bars.maxOfOrNull { maxOf(it.ist, it.soll) } ?: 0).coerceAtLeast(60)
            val maxValue = if (labels) top * 5 / 4 else top
            val line = colors.ink2
            if (sollLine != null) Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1f - sollLine.toFloat() / maxValue)
                drawLine(line, Offset(0f, y), Offset(size.width, y), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            }
            val chartHeight = maxHeight
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                for (b in bars) {
                    val frac = (b.ist.toFloat() / maxValue).coerceIn(0f, 1f)
                    val color = when (b.kind) {
                        BarKind.OK -> colors.positive.copy(alpha = 0.7f)
                        BarKind.LOW -> colors.negative.copy(alpha = 0.7f)
                        BarKind.ABSENCE -> colors.surface
                        BarKind.WEEKEND, BarKind.FUTURE -> colors.ink4.copy(alpha = 0.4f)
                    }
                    val shown = maxOf(frac, if (b.kind == BarKind.WEEKEND || b.kind == BarKind.FUTURE) 0.02f else 0.01f)
                    Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = b.description }, contentAlignment = Alignment.BottomCenter) {
                        val m = Modifier.fillMaxWidth().fillMaxHeight(shown)
                            .background(color, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        Box(if (b.kind == BarKind.ABSENCE) m.border(1.5.dp, colors.ink2, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)) else m)
                        if (labels && b.ist > 0) Text(
                            b.value, Modifier.padding(bottom = chartHeight * shown + 2.dp),
                            style = MaterialTheme.typography.labelSmall, color = colors.ink2, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
        if (bars.size <= 12) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (b in bars) Text(b.label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.ink2, maxLines = 1)
        }
    }
}
