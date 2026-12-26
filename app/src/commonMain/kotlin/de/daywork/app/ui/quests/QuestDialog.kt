package de.daywork.app.ui.quests

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.text.MarkdownEditor
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.QuestColor
import de.daywork.core.projection.Quest
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** `#rrggbb` or `rrggbb` (any case) → custom color; null for anything else. */
fun parseCustomColor(text: String): QuestColor.Custom? {
    val t = text.trim().let { if (it.startsWith("#")) it else "#$it" }.lowercase()
    return if (QuestColor.isHex(t)) QuestColor.Custom(t) else null
}

/**
 * New quest (Abbrechen / Quest erstellen) or edit an existing one (saves automatically; abschließen, löschen).
 * Switch "Zählt als Arbeit" couples its timers to work time (spec 4.2 B).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestDialog(existing: Quest?, ui: UiState, state: AppState, onDismiss: () -> Unit) {
    val live = existing?.let { ui.quests.quests[it.id] } ?: existing
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var icon by remember { mutableStateOf(existing?.icon ?: QuestIcons.DEFAULT) }
    var color by remember { mutableStateOf<QuestColor?>(existing?.color) }
    var custom by remember { mutableStateOf((existing?.color as? QuestColor.Custom)?.hex ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var work by remember { mutableStateOf(existing?.countsAsWork ?: false) }
    var tried by remember { mutableStateOf(false) }
    // Last saved values: only what the user changed in this dialog is sent (never stale values over newer ones).
    var saved by remember { mutableStateOf(listOf<Any?>(existing?.name, existing?.icon, existing?.color, existing?.description)) }
    val customBad = custom.isNotBlank() && parseCustomColor(custom) == null

    fun save() {
        val q = live ?: return
        val n = name.trim()
        if (n.isEmpty()) return
        val c = color
        val (sName, sIcon, sColor, sDesc) = saved
        val newName = n.takeIf { it != sName }
        val newIcon = icon.takeIf { it != sIcon }
        val newColor = c?.takeIf { it != sColor }
        val newDesc = description.takeIf { it != sDesc }
        if (newName != null || newIcon != null || newColor != null || newDesc != null) {
            state.changeQuest(q.id, newName, newIcon, newColor, newDesc)
            saved = listOf(n, icon, c ?: sColor, description)
        }
    }
    if (existing != null) LaunchedEffect(name, icon, color, description) { delay(600); save() }

    AlertDialog(
        onDismissRequest = { save(); onDismiss() },
        title = { Text(stringResource(if (existing == null) Terms.itemNew.res else Terms.itemDialogEdit.res)) },
        confirmButton = {
            if (existing == null) Button(onClick = {
                tried = true
                if (name.isNotBlank() && !customBad) { state.createQuest(name, icon, color, description, work); onDismiss() }
            }) { Text(stringResource(Terms.itemCreate.res)) }
            else TextButton(onClick = { save(); onDismiss() }) { Text(stringResource(Res.string.close)) }
        },
        dismissButton = {
            if (existing == null) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            else Row {
                val q = live!!
                TextButton(onClick = { if (q.done) state.reopenQuest(q.id) else state.completeQuest(q.id) }) {
                    Text(stringResource(if (q.done) Terms.itemReopen.res else Terms.itemComplete.res))
                }
                TextButton(onClick = { state.deleteQuest(q.id); onDismiss() }) { Text(stringResource(Terms.itemDelete.res), color = colors.negative) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                live?.let { q -> ui.quests.hints.firstOrNull { it.entity == q.id && it.event.value !in ui.settings.seenHints }?.let { de.daywork.app.ui.tasks.HintRow(it, ui, state) } }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.quest_name)) },
                    placeholder = { Text(stringResource(Res.string.quest_name_placeholder)) }, isError = tried && name.isBlank(),
                    supportingText = if (tried && name.isBlank()) ({ Text(stringResource(Res.string.quest_name_required), color = colors.negative) }) else null,
                )
                Text(stringResource(Res.string.quest_symbol), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((id, vector) in QuestIcons.all) {
                        val desc = stringResource(Res.string.quest_symbol_n, id)
                        Box(
                            Modifier.size(44.dp).background(if (id == icon) colors.elevated else colors.overlay, RoundedCornerShape(6.dp))
                                .selectable(id == icon, role = Role.RadioButton) { icon = id }.semantics { contentDescription = desc },
                            contentAlignment = Alignment.Center,
                        ) { Icon(vector, null, Modifier.size(22.dp), tint = if (id == icon) colors.ink1 else colors.ink2) }
                    }
                }
                Text(stringResource(Res.string.quest_color), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
                val palette = if (colors.dark) QuestColors.PALETTE_DARK else QuestColors.PALETTE_LIGHT
                val used = ui.quests.activeQuests.filter { it.id != existing?.id }.map { it.color }.toSet()
                val shown = color ?: (0 until QuestColor.PALETTE_SIZE).map { QuestColor.Palette(it) }.firstOrNull { it !in used } ?: QuestColor.Palette(0)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    palette.forEachIndexed { i, c ->
                        val selected = shown == QuestColor.Palette(i)
                        val desc = stringResource(Res.string.quest_color_n, i + 1)
                        Box(
                            Modifier.size(44.dp).selectable(selected, role = Role.RadioButton) { color = QuestColor.Palette(i); custom = "" }
                                .semantics { contentDescription = desc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(28.dp).background(c, CircleShape).border(if (selected) 2.dp else 0.dp, colors.ink1, CircleShape))
                        }
                    }
                }
                OutlinedTextField(
                    custom, { custom = it; parseCustomColor(it)?.let { c -> color = c } }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(Res.string.quest_color_custom)) }, isError = customBad,
                    supportingText = if (customBad) ({ Text(stringResource(Res.string.quest_color_invalid), color = colors.negative) }) else null,
                )
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(work, role = Role.Switch) {
                        work = it
                        live?.let { q -> state.setCountsAsWork(q.id, it) }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.quest_counts_as_work))
                        Text(stringResource(Res.string.quest_counts_as_work_desc), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = work, onCheckedChange = null)
                }
                MarkdownEditor(description, { description = it }, stringResource(Res.string.task_description))
            }
        },
    )
}
