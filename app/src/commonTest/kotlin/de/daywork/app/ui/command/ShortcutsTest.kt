package de.daywork.app.ui.command

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShortcutsTest {
    @Test
    fun lettersIgnoredWhileTyping() {
        assertNull(shortcutFor(Key.N, ctrl = false, shift = false, typing = true, hasTask = false))
        assertNull(shortcutFor(Key.X, ctrl = false, shift = false, typing = true, hasTask = true))
        assertNull(shortcutFor(Key.Spacebar, ctrl = false, shift = false, typing = true, hasTask = true))
        assertEquals(Shortcut.NEW_TASK, shortcutFor(Key.N, ctrl = false, shift = false, typing = false, hasTask = false))
    }

    @Test
    fun ctrlKAlwaysWorks() {
        assertEquals(Shortcut.PALETTE, shortcutFor(Key.K, ctrl = true, shift = false, typing = true, hasTask = false))
        assertEquals(Shortcut.ESCAPE, shortcutFor(Key.Escape, ctrl = false, shift = false, typing = true, hasTask = false))
        assertNull(shortcutFor(Key.Z, ctrl = true, shift = false, typing = true, hasTask = false))   // text undo wins
        assertEquals(Shortcut.UNDO, shortcutFor(Key.Z, ctrl = true, shift = false, typing = false, hasTask = false))
    }

    @Test
    fun taskShortcutsNeedTask() {
        assertNull(shortcutFor(Key.X, ctrl = false, shift = false, typing = false, hasTask = false))
        assertEquals(Shortcut.TASK_DONE, shortcutFor(Key.X, ctrl = false, shift = false, typing = false, hasTask = true))
        assertEquals(Shortcut.TASK_TOMORROW, shortcutFor(Key.D, ctrl = false, shift = false, typing = false, hasTask = true))
        assertEquals(Shortcut.TASK_DELETE, shortcutFor(Key.Backspace, ctrl = true, shift = false, typing = false, hasTask = true))
        assertEquals(Shortcut.GO_PLAN, shortcutFor(Key.P, ctrl = false, shift = false, typing = false, hasTask = true))
        assertEquals(Shortcut.HELP, shortcutFor(Key.Slash, ctrl = false, shift = true, typing = false, hasTask = false))
    }
}
