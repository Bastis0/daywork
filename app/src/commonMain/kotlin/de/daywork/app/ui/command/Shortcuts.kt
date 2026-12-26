package de.daywork.app.ui.command

import androidx.compose.ui.input.key.Key

enum class Shortcut {
    NEW_TASK, FOCUS, GO_TODAY, GO_PLAN, GO_CALENDAR, GO_QUESTS, GO_REVIEW, TOGGLE_OTHER, HELP, PALETTE, UNDO, SETTINGS,
    TASK_TIMER, TASK_DONE, TASK_TODAY, TASK_TOMORROW, TASK_NEXT_WEEK, TASK_DELETE, ESCAPE,
}

/**
 * Keyboard shortcuts. Letters and Space never fire while [typing] in a text field; Ctrl+K and
 * Esc always do; Ctrl+Z in a text field stays the field's own undo. Task keys need a task under the pointer/focus.
 * Tab/Shift+Tab stay focus navigation (keyboard accessibility).
 */
fun shortcutFor(key: Key, ctrl: Boolean, shift: Boolean, typing: Boolean, hasTask: Boolean): Shortcut? {
    if (ctrl) return when (key) {
        Key.K -> Shortcut.PALETTE
        Key.Z -> if (typing) null else Shortcut.UNDO
        Key.Comma -> Shortcut.SETTINGS
        Key.Backspace -> if (!typing && hasTask) Shortcut.TASK_DELETE else null
        else -> null
    }
    if (key == Key.Escape) return Shortcut.ESCAPE
    if (typing) return null
    if (shift && key == Key.Slash) return Shortcut.HELP
    if (hasTask) when (key) {
        Key.Spacebar -> return Shortcut.TASK_TIMER
        Key.X -> return Shortcut.TASK_DONE
        Key.T -> return Shortcut.TASK_TODAY
        Key.D -> return Shortcut.TASK_TOMORROW
        Key.W -> return Shortcut.TASK_NEXT_WEEK
        else -> Unit
    }
    return when (key) {
        Key.N -> Shortcut.NEW_TASK
        Key.F -> Shortcut.FOCUS
        Key.H -> Shortcut.GO_TODAY
        Key.P -> Shortcut.GO_PLAN
        Key.C -> Shortcut.GO_CALENDAR
        Key.Q -> Shortcut.GO_QUESTS
        Key.R -> Shortcut.GO_REVIEW
        Key.V -> Shortcut.TOGGLE_OTHER
        else -> null
    }
}
