package de.daywork.app.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged

/** Which text field has focus (null = none); single-letter shortcuts are off while one has (Quest §3.8). */
val LocalTyping = staticCompositionLocalOf<MutableState<Any?>?> { null }

/** Marks a text input: while it has focus, the shell ignores letter shortcuts. */
fun Modifier.typingField(): Modifier = composed {
    val typing = LocalTyping.current
    val key = remember { Any() }
    onFocusChanged { f ->
        if (typing == null) return@onFocusChanged
        if (f.isFocused) typing.value = key else if (typing.value === key) typing.value = null
    }
}
