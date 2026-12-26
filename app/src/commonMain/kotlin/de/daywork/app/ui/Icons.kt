package de.daywork.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Own line icons (24 × 24, stroke 1.6); no third-party icon set. */
object Icons {
    internal fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        ).build()

    internal fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy); arcTo(r, r, 0f, true, true, cx + r, cy); arcTo(r, r, 0f, true, true, cx - r, cy); close()
    }

    val Today = icon("today") { circle(12f, 12f, 4f); moveTo(12f, 3f); lineTo(12f, 5f); moveTo(12f, 19f); lineTo(12f, 21f)
        moveTo(3f, 12f); lineTo(5f, 12f); moveTo(19f, 12f); lineTo(21f, 12f) }
    val Plan = icon("plan") { moveTo(4f, 5f); lineTo(4f, 19f); moveTo(10f, 5f); lineTo(10f, 19f); moveTo(16f, 5f); lineTo(16f, 19f)
        moveTo(20f, 5f); lineTo(20f, 19f) }
    val Calendar = icon("calendar") { moveTo(4f, 6f); lineTo(20f, 6f); lineTo(20f, 20f); lineTo(4f, 20f); close()
        moveTo(4f, 10f); lineTo(20f, 10f); moveTo(8f, 3f); lineTo(8f, 7f); moveTo(16f, 3f); lineTo(16f, 7f) }
    val Quests = icon("quests") { circle(12f, 12f, 8f); circle(12f, 12f, 3.5f) }
    val Review = icon("review") { moveTo(5f, 20f); lineTo(5f, 12f); moveTo(10f, 20f); lineTo(10f, 6f); moveTo(15f, 20f); lineTo(15f, 10f)
        moveTo(20f, 20f); lineTo(20f, 4f) }
    val More = icon("more") { circle(5f, 12f, 1f); circle(12f, 12f, 1f); circle(19f, 12f, 1f) }
    val Sync = icon("sync") { moveTo(19f, 9f); arcTo(7.5f, 7.5f, 0f, false, false, 5.5f, 9f); moveTo(19f, 4f); lineTo(19f, 9f); lineTo(14f, 9f)
        moveTo(5f, 15f); arcTo(7.5f, 7.5f, 0f, false, false, 18.5f, 15f); moveTo(5f, 20f); lineTo(5f, 15f); lineTo(10f, 15f) }
    val Play = icon("play") { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    val Stop = icon("stop") { moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close() }
    val Edit = icon("edit") { moveTo(4f, 20f); lineTo(8f, 19f); lineTo(19f, 8f); lineTo(16f, 5f); lineTo(5f, 16f); close() }
    val Close = icon("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Back = icon("back") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    val Forward = icon("forward") { moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f) }
    val Warning = icon("warning") { moveTo(12f, 4f); lineTo(21f, 20f); lineTo(3f, 20f); close(); moveTo(12f, 10f); lineTo(12f, 14f)
        moveTo(12f, 17f); lineTo(12f, 17.2f) }
    val Add = icon("add") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val ExpandMore = icon("expand") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val ExpandLess = icon("collapse") { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }

    val Pause = icon("pause") { moveTo(9f, 6f); lineTo(9f, 18f); moveTo(15f, 6f); lineTo(15f, 18f) }
    val Bell = icon("bell") { moveTo(6f, 17f); lineTo(6f, 11f); arcTo(6f, 6f, 0f, false, true, 18f, 11f); lineTo(18f, 17f); moveTo(4f, 17f); lineTo(20f, 17f); moveTo(10f, 20f); lineTo(14f, 20f); moveTo(12f, 3f); lineTo(12f, 5f) }
    val Check = icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17f); lineTo(19f, 7f) }
    val Drag = icon("drag") { circle(9f, 7f, 0.8f); circle(15f, 7f, 0.8f); circle(9f, 12f, 0.8f); circle(15f, 12f, 0.8f)
        circle(9f, 17f, 0.8f); circle(15f, 17f, 0.8f) }
    val Filter = icon("filter") { moveTo(4f, 6f); lineTo(20f, 6f); lineTo(14f, 13f); lineTo(14f, 19f); lineTo(10f, 17f); lineTo(10f, 13f); close() }
    val Eye = icon("eye") { moveTo(2.5f, 12f); curveTo(5f, 7f, 8.5f, 5f, 12f, 5f); curveTo(15.5f, 5f, 19f, 7f, 21.5f, 12f)
        curveTo(19f, 17f, 15.5f, 19f, 12f, 19f); curveTo(8.5f, 19f, 5f, 17f, 2.5f, 12f); close(); circle(12f, 12f, 3f) }
    val EyeOff = icon("eyeOff") { moveTo(2.5f, 12f); curveTo(5f, 7f, 8.5f, 5f, 12f, 5f); curveTo(15.5f, 5f, 19f, 7f, 21.5f, 12f)
        curveTo(19f, 17f, 15.5f, 19f, 12f, 19f); curveTo(8.5f, 19f, 5f, 17f, 2.5f, 12f); close(); moveTo(4f, 4f); lineTo(20f, 20f) }
    val Search = icon("search") { circle(10.5f, 10.5f, 6f); moveTo(15f, 15f); lineTo(20f, 20f) }
    val Repeat = icon("repeat") { moveTo(4f, 11f); lineTo(4f, 9f); quadTo(4f, 7f, 6f, 7f); lineTo(18f, 7f); moveTo(15f, 4f); lineTo(18f, 7f)
        lineTo(15f, 10f); moveTo(20f, 13f); lineTo(20f, 15f); quadTo(20f, 17f, 18f, 17f); lineTo(6f, 17f); moveTo(9f, 14f); lineTo(6f, 17f); lineTo(9f, 20f) }
    val Trash = icon("trash") { moveTo(4f, 7f); lineTo(20f, 7f); moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
        moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f) }
    val ArrowUp = icon("arrowUp") { moveTo(12f, 19f); lineTo(12f, 5f); moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f) }
    val ArrowDown = icon("arrowDown") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(6f, 13f); lineTo(12f, 19f); lineTo(18f, 13f) }
    val Focus = icon("focus") { moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f); moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
        moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f); moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f); circle(12f, 12f, 2.5f) }
    val Office = icon("office") { moveTo(6f, 21f); lineTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 21f); moveTo(3f, 21f); lineTo(21f, 21f)
        moveTo(10f, 7f); lineTo(10f, 8f); moveTo(14f, 7f); lineTo(14f, 8f); moveTo(10f, 12f); lineTo(10f, 13f); moveTo(14f, 12f); lineTo(14f, 13f)
        moveTo(10f, 21f); lineTo(10f, 17f); lineTo(14f, 17f); lineTo(14f, 21f) }
    val Home = icon("home") { moveTo(3f, 12f); lineTo(12f, 4f); lineTo(21f, 12f); moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f)
        moveTo(10f, 20f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 20f) }
    val Window = icon("window") { moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 19f); lineTo(4f, 19f); close(); moveTo(4f, 9f); lineTo(20f, 9f) }
    val Power = icon("power") { moveTo(12f, 3f); lineTo(12f, 11f); moveTo(7.5f, 6f); arcTo(7.5f, 7.5f, 0f, true, false, 16.5f, 6f) }
    val Minimize = icon("minimize") { moveTo(5f, 19f); lineTo(19f, 19f); moveTo(14f, 5f); lineTo(19f, 5f); lineTo(19f, 10f); moveTo(19f, 5f); lineTo(12f, 12f) }
}
