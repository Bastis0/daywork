package de.daywork.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.daywork.app.settings.Appearance

/** Corner radius of the visible cards: WEICH round, RUHIG squarer. */
fun cardRadiusDp(a: Appearance): Int = when (a) { Appearance.WEICH -> 18; Appearance.RUHIG -> 10 }

/** Shadow of the visible cards: only WEICH has one. */
fun cardElevationDp(a: Appearance): Int = when (a) { Appearance.WEICH -> 2; Appearance.RUHIG -> 0 }

/** RUHIG draws a hairline border instead of a shadow. */
fun cardHairline(a: Appearance): Boolean = a == Appearance.RUHIG

/** Corner radius of list rows (task rows): a little tighter than cards. */
fun rowRadiusDp(a: Appearance): Int = when (a) { Appearance.WEICH -> 14; Appearance.RUHIG -> 6 }

/** Background, shadow (WEICH) or hairline (RUHIG, or always with [forceLine]) of a card or row. Content is clipped to the shape. */
fun Modifier.styledCard(a: Appearance, radiusDp: Int, bg: Color, line: Color, forceLine: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radiusDp.dp)
    val e = cardElevationDp(a)
    val base = if (e > 0) shadow(e.dp, shape, clip = false) else this
    val filled = base.clip(shape).background(bg, shape)
    return if (cardHairline(a) || forceLine) filled.border(1.dp, line, shape) else filled
}
