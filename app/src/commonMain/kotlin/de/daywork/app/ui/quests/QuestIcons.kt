package de.daywork.app.ui.quests

import androidx.compose.ui.graphics.vector.ImageVector
import de.daywork.app.ui.Icons
import de.daywork.app.ui.Icons.circle

/** Own quest symbols (line icons in the app's style). Unknown ids fall back to the rocket. */
object QuestIcons {
    private val rocket = Icons.icon("q-rocket") { moveTo(12f, 3f); curveTo(15.5f, 5.5f, 16.5f, 10f, 15f, 15f); lineTo(9f, 15f)
        curveTo(7.5f, 10f, 8.5f, 5.5f, 12f, 3f); close(); circle(12f, 9f, 1.5f); moveTo(9f, 15f); lineTo(6.5f, 18f); lineTo(9f, 17.5f)
        moveTo(15f, 15f); lineTo(17.5f, 18f); lineTo(15f, 17.5f); moveTo(12f, 17f); lineTo(12f, 21f) }
    private val star = Icons.icon("q-star") { moveTo(12f, 3.5f); lineTo(14.6f, 9f); lineTo(20.5f, 9.6f); lineTo(16f, 13.6f); lineTo(17.3f, 19.5f)
        lineTo(12f, 16.5f); lineTo(6.7f, 19.5f); lineTo(8f, 13.6f); lineTo(3.5f, 9.6f); lineTo(9.4f, 9f); close() }
    private val book = Icons.icon("q-book") { moveTo(4f, 5f); quadTo(8f, 4f, 12f, 6f); quadTo(16f, 4f, 20f, 5f); lineTo(20f, 19f)
        quadTo(16f, 18f, 12f, 20f); quadTo(8f, 18f, 4f, 19f); close(); moveTo(12f, 6f); lineTo(12f, 20f) }
    private val heart = Icons.icon("q-heart") { moveTo(12f, 20f); curveTo(5f, 15f, 3f, 11.5f, 3.5f, 8.5f); curveTo(4f, 5.5f, 8f, 4f, 12f, 7.5f)
        curveTo(16f, 4f, 20f, 5.5f, 20.5f, 8.5f); curveTo(21f, 11.5f, 19f, 15f, 12f, 20f); close() }
    private val home = Icons.icon("q-home") { moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f); moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f)
        lineTo(18f, 9.5f); moveTo(10f, 20f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 20f) }
    private val briefcase = Icons.icon("q-briefcase") { moveTo(3.5f, 8f); lineTo(20.5f, 8f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close()
        moveTo(9f, 8f); lineTo(9f, 5f); lineTo(15f, 5f); lineTo(15f, 8f); moveTo(3.5f, 13f); lineTo(20.5f, 13f) }
    private val run = Icons.icon("q-run") { circle(14.5f, 4.5f, 1.8f); moveTo(9f, 21f); lineTo(11.5f, 15f); lineTo(14.5f, 17f); lineTo(15.5f, 21f)
        moveTo(11.5f, 15f); lineTo(12.5f, 9f); lineTo(16f, 12f); lineTo(19f, 12f); moveTo(12.5f, 9f); lineTo(8.5f, 10f); lineTo(6f, 13f) }
    private val music = Icons.icon("q-music") { moveTo(9f, 17f); lineTo(9f, 5f); lineTo(19f, 3.5f); lineTo(19f, 15.5f); circle(6.8f, 17f, 2.2f); circle(16.8f, 15.5f, 2.2f) }
    private val leaf = Icons.icon("q-leaf") { moveTo(5f, 19f); curveTo(4f, 10f, 10f, 4.5f, 20f, 4f); curveTo(19.5f, 14f, 14f, 20f, 5f, 19f); close()
        moveTo(5f, 19f); lineTo(14f, 10f) }
    private val code = Icons.icon("q-code") { moveTo(8.5f, 7f); lineTo(3.5f, 12f); lineTo(8.5f, 17f); moveTo(15.5f, 7f); lineTo(20.5f, 12f); lineTo(15.5f, 17f)
        moveTo(13.5f, 5f); lineTo(10.5f, 19f) }
    private val people = Icons.icon("q-people") { circle(9f, 8f, 3f); moveTo(3.5f, 19f); curveTo(4f, 14.5f, 14f, 14.5f, 14.5f, 19f)
        circle(16.5f, 9f, 2.3f); moveTo(16f, 14f); curveTo(18.5f, 14f, 20.5f, 15.5f, 20.5f, 18.5f) }
    private val flag = Icons.icon("q-flag") { moveTo(5f, 21f); lineTo(5f, 4f); moveTo(5f, 4.5f); lineTo(18f, 4.5f); lineTo(15.5f, 8.5f); lineTo(18f, 12.5f); lineTo(5f, 12.5f) }

    val all: List<Pair<String, ImageVector>> = listOf(
        "rocket" to rocket, "star" to star, "book" to book, "heart" to heart, "home" to home, "briefcase" to briefcase,
        "run" to run, "music" to music, "leaf" to leaf, "code" to code, "people" to people, "flag" to flag,
    )

    const val DEFAULT = "rocket"

    fun of(id: String): ImageVector = all.firstOrNull { it.first == id }?.second ?: rocket
}
