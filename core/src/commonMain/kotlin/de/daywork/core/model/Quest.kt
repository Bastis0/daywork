package de.daywork.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A quest's color: one of the 10 palette tones (index 0..9) or an own `#rrggbb`. */
@Serializable
sealed interface QuestColor {
    @Serializable @SerialName("palette")
    data class Palette(val index: Int) : QuestColor {
        init {
            require(index in 0 until PALETTE_SIZE) { "Palette index must be 0..${PALETTE_SIZE - 1}: $index" }
        }
    }

    @Serializable @SerialName("custom")
    data class Custom(val hex: String) : QuestColor {
        init {
            require(isHex(hex)) { "Color must be #rrggbb: $hex" }
        }
    }

    companion object {
        const val PALETTE_SIZE = 10

        fun isHex(s: String) = s.length == 7 && s[0] == '#' && s.drop(1).all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }
    }
}

@Serializable
enum class RepeatUnit { DAY, WEEK, MONTH, YEAR }

/** Where a recurring task's occurrences are placed in the day list. */
@Serializable
enum class Pin { NONE, TOP, BOTTOM }
