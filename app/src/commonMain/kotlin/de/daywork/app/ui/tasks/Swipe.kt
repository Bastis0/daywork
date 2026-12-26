package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** Share of the width a swipe must travel to act. */
const val SWIPE_THRESHOLD = 0.35f

/** Decides what a finished horizontal drag of [dx] on a row [width] wide does: 1 = right (done), -1 = left (tomorrow). */
fun swipeResult(dx: Float, width: Float): Int = when {
    width <= 0f -> 0
    dx >= width * SWIPE_THRESHOLD -> 1
    dx <= -width * SWIPE_THRESHOLD -> -1
    else -> 0
}

/** Phone gesture (spec 7.2): swipe right = erledigt, left = auf morgen. The same actions are in the task menu. */
@Composable
fun SwipeRow(enabled: Boolean, onRight: () -> Unit, onLeft: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    var dx by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = with(LocalDensity.current) { maxWidth.toPx() }
        Box(Modifier.matchParentSize().background(if (dx >= 0) colors.positive.copy(alpha = 0.25f) else colors.accent.copy(alpha = 0.25f), RoundedCornerShape(5.dp))) {
            if (dx > 0) Text(stringResource(Res.string.swipe_done), Modifier.align(Alignment.CenterStart).padding(start = 16.dp), style = MaterialTheme.typography.labelLarge)
            if (dx < 0) Text(stringResource(Res.string.swipe_tomorrow), Modifier.align(Alignment.CenterEnd).padding(end = 16.dp), style = MaterialTheme.typography.labelLarge)
        }
        Box(
            Modifier.offset { IntOffset(dx.roundToInt(), 0) }.pointerInput(width) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        when (swipeResult(dx, width)) { 1 -> onRight(); -1 -> onLeft() }
                        dx = 0f
                    },
                    onDragCancel = { dx = 0f },
                ) { _, amount -> dx = (dx + amount).coerceIn(-width, width) }
            },
        ) { content() }
    }
}
