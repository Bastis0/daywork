package de.daywork.app.ui.calendar

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/** Time entry look: base 12 % of the quest color, diagonal stripes 34 %. */
fun DrawScope.hatch(color: Color, topLeft: Offset, size: Size, radius: Float = 4f, spacing: Float = 6f * density) {
    drawRoundRect(color.copy(alpha = 0.12f), topLeft, size, CornerRadius(radius, radius))
    val r = Rect(topLeft, size)
    clipRect(r.left, r.top, r.right, r.bottom) {
        var x = r.left - r.height
        while (x < r.right) {
            drawLine(color.copy(alpha = 0.34f), Offset(x, r.bottom), Offset(x + r.height, r.top), strokeWidth = 1.5f * density)
            x += spacing
        }
    }
    drawRect(color.copy(alpha = 0.8f), topLeft, Size(2f * density, size.height))
}
