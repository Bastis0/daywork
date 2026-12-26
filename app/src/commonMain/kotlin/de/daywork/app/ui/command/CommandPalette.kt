package de.daywork.app.ui.command

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
private fun groupLabel(g: CommandGroup): StringResource = when (g) {
    CommandGroup.ACTIONS -> Res.string.group_actions
    CommandGroup.GO_TO -> Res.string.group_goto
    CommandGroup.QUESTS -> Terms.groupItems.res
    CommandGroup.TASKS -> Res.string.group_tasks
}

/** Command palette and search (Ctrl+K): type to filter, ↑↓ to choose, Enter runs, Esc closes. */
@Composable
fun CommandPalette(commands: List<Command>, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }
    val shown = filterCommands(commands, query)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun run(c: Command) { onDismiss(); c.run() }
    val fieldDesc = stringResource(Res.string.search_field)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().background(colors.overlay, RoundedCornerShape(12.dp)).padding(12.dp)) {
            OutlinedTextField(
                query, { query = it; selected = 0 },
                Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = fieldDesc }.onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (it.key) {
                        Key.DirectionDown -> { selected = (selected + 1).coerceAtMost(shown.lastIndex.coerceAtLeast(0)); true }
                        Key.DirectionUp -> { selected = (selected - 1).coerceAtLeast(0); true }
                        Key.Enter, Key.NumPadEnter -> { shown.getOrNull(selected)?.let { c -> run(c) }; true }
                        Key.Escape -> { onDismiss(); true }
                        else -> false
                    }
                },
                singleLine = true, placeholder = { Text(stringResource(Res.string.search_placeholder)) },
            )
            if (shown.isEmpty()) Text(stringResource(Res.string.search_none), Modifier.padding(12.dp), color = colors.ink2)
            LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 6.dp)) {
                var lastGroup: CommandGroup? = null
                shown.forEachIndexed { i, c ->
                    if (c.group != lastGroup) {
                        lastGroup = c.group
                        item(key = "g-${c.group}") {
                            Text(stringResource(groupLabel(c.group)), Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                        }
                    }
                    item(key = c.id) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).background(if (i == selected) colors.elevated else colors.overlay, RoundedCornerShape(6.dp))
                                .clickable { run(c) }.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.label, Modifier.weight(1f))
                            c.shortcut?.let { Text(it, color = colors.ink3, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        }
    }
}
