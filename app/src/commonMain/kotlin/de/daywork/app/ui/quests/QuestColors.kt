package de.daywork.app.ui.quests

import androidx.compose.ui.graphics.Color
import de.daywork.core.model.QuestColor

/** The 10 quest tones, dark and light, plus own colors. */
object QuestColors {
    val PALETTE_DARK = listOf(0xFFE3686A, 0xFFE2895A, 0xFFAAC75A, 0xFF5CC185, 0xFF3EBFAE, 0xFF49B0D6, 0xFF6090EA, 0xFF8385E8, 0xFFAD7AE2, 0xFFD973BF).map { Color(it) }
    val PALETTE_LIGHT = listOf(0xFFBF3B3D, 0xFFB45E16, 0xFF587515, 0xFF207944, 0xFF087966, 0xFF077596, 0xFF2866C2, 0xFF4A4CC4, 0xFF823BC1, 0xFFAC368E).map { Color(it) }

    fun color(c: QuestColor?, dark: Boolean, none: Color): Color = when (c) {
        null -> none
        is QuestColor.Palette -> (if (dark) PALETTE_DARK else PALETTE_LIGHT)[c.index]
        is QuestColor.Custom -> parse(c.hex) ?: none
    }

    fun parse(hex: String): Color? = if (QuestColor.isHex(hex)) Color(0xFF000000 or hex.drop(1).toLong(16)) else null
}
