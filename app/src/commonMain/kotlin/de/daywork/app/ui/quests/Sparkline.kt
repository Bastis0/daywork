package de.daywork.app.ui.quests

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** Small line of weekly minutes, oldest first, with a dot on the last value. */
@Composable
fun Sparkline(values: List<Int>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val stepX = size.width / (values.size - 1)
        fun y(v: Int) = size.height - 2f - (v / max) * (size.height - 4f)
        val path = Path().apply {
            moveTo(0f, y(values[0]))
            values.drop(1).forEachIndexed { i, v -> lineTo((i + 1) * stepX, y(v)) }
        }
        drawPath(path, color, style = Stroke(width = 1.5f * density, cap = StrokeCap.Round))
        drawCircle(color, 2.5f * density, Offset(size.width, y(values.last())))
    }
}
