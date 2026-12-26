package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.ui.Icons
import de.daywork.app.ui.typingField
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Quest
import org.jetbrains.compose.resources.stringResource

/** One choice of the `#` list: an existing quest or "Neue Quest „query“". */
sealed interface QuestChoice {
    data class Existing(val quest: Quest) : QuestChoice
    data class New(val name: String) : QuestChoice
}

fun questChoices(quests: List<Quest>, query: String): List<QuestChoice> {
    val q = query.trim()
    val matches = quests.filter { it.name.contains(q, ignoreCase = true) }.map { QuestChoice.Existing(it) }
    val exact = quests.any { it.name.equals(q, ignoreCase = true) }
    return if (q.isNotEmpty() && !exact) matches + QuestChoice.New(q) else matches
}

/**
 * Input line "Aufgabe hinzufügen…" with ↑ Oben / ↓ Unten (Quest §3.1). Typing `#` lists the quests filtered by the
 * text after it; picking one assigns it and removes `#query`. With [requireQuest], Enter without a quest appends `#`
 * and opens the list (Quest §5b). [onCreateQuest] creates a quest by name; it is assigned as soon as it appears in
 * [quests] (an Enter meanwhile waits for it).
 */
@Composable
fun TaskInput(
    placeholder: String,
    requireQuest: Boolean,
    quests: List<Quest>,
    onCreate: (title: String, quest: EntityId?, top: Boolean) -> Unit,
    onCreateQuest: (name: String) -> Unit,
    modifier: Modifier = Modifier,
    fixedQuest: EntityId? = null,
    label: String = placeholder,
) {
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var quest by remember { mutableStateOf<Quest?>(null) }
    var top by remember { mutableStateOf(false) }
    var highlighted by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    var pendingQuest by remember { mutableStateOf<String?>(null) }
    var submitWhenReady by remember { mutableStateOf(false) }
    val hash = parseHash(value.text)
    val choices = hash?.let { questChoices(quests, it.query) }.orEmpty()

    fun pick(c: QuestChoice) {
        val title = hash?.title ?: value.text
        when (c) {
            is QuestChoice.Existing -> quest = c.quest
            is QuestChoice.New -> { pendingQuest = c.name; onCreateQuest(c.name) }
        }
        value = TextFieldValue(if (title.isEmpty()) "" else "$title ", TextRange(if (title.isEmpty()) 0 else title.length + 1))
        error = false
        runCatching { focus.requestFocus() }
    }

    fun submit() {
        // Enter picks an existing quest only; "Neue Quest" needs an explicit tap (a literal "#123" stays text).
        val choice = choices.getOrNull(highlighted.coerceIn(0, (choices.size - 1).coerceAtLeast(0)))
        if (hash != null && choice is QuestChoice.Existing) { pick(choice); return }
        val title = value.text.trim()
        if (title.isEmpty()) return
        if (pendingQuest != null) { submitWhenReady = true; return }
        val q = quest?.id ?: fixedQuest
        if (requireQuest && q == null) {
            val text = if (title.endsWith("#")) title else "$title #"
            value = TextFieldValue(text, TextRange(text.length)); error = true; return
        }
        onCreate(title, q, top)
        value = TextFieldValue("")
        error = false
    }

    // The quest created from "Neue Quest „…“" arrives with the next state: assign it, then run a waiting Enter.
    // A quest that never arrives (saving failed) must not block the input.
    androidx.compose.runtime.LaunchedEffect(pendingQuest) {
        if (pendingQuest != null) { kotlinx.coroutines.delay(5000); pendingQuest = null; submitWhenReady = false }
    }
    androidx.compose.runtime.LaunchedEffect(quests, pendingQuest) {
        val name = pendingQuest ?: return@LaunchedEffect
        val created = quests.lastOrNull { it.name.equals(name, ignoreCase = true) } ?: return@LaunchedEffect
        quest = created
        pendingQuest = null
        if (submitWhenReady) { submitWhenReady = false; submit() }
    }

    val shape = RoundedCornerShape(5.dp)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.surface, shape).border(1.dp, if (error) colors.negative else colors.line, shape)
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            quest?.let { q ->
                Box(Modifier.size(7.dp).background(QuestColors.color(q.color, colors.dark, colors.ink3), CircleShape))
                Text(q.name, Modifier.padding(start = 4.dp, end = 8.dp).clickable { quest = null }, color = colors.ink2, style = MaterialTheme.typography.labelSmall)
            }
            Box(Modifier.weight(1f)) {
                if (value.text.isEmpty()) Text(placeholder, color = colors.ink3, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                BasicTextField(
                    value = value,
                    onValueChange = { value = it; highlighted = 0; if (error && parseHash(it.text) == null) error = false },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink1),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).typingField().semantics { contentDescription = label }.onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (it.key) {
                            Key.Enter, Key.NumPadEnter -> { submit(); true }
                            Key.DirectionDown -> if (choices.isNotEmpty()) { highlighted = (highlighted + 1) % choices.size; true } else false
                            Key.DirectionUp -> if (choices.isNotEmpty()) { highlighted = (highlighted - 1 + choices.size) % choices.size; true } else false
                            Key.Escape -> if (hash != null) { value = TextFieldValue(hash.title); true } else false
                            else -> false
                        }
                    },
                )
            }
            IconButton(onClick = { top = !top }) {
                Icon(if (top) Icons.ArrowUp else Icons.ArrowDown, stringResource(if (top) Res.string.task_insert_top else Res.string.task_insert_bottom), tint = colors.ink2)
            }
        }
        if (error) Text(stringResource(if (quests.isEmpty()) Terms.itemRequiredNone.res else Terms.itemRequired.res), color = colors.negative, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        if (hash != null && choices.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(colors.overlay, shape).border(1.dp, colors.lineStrong, shape)) {
                choices.forEachIndexed { i, c ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(if (i == highlighted) colors.elevated else colors.overlay)
                            .clickable { pick(c) }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when (c) {
                            is QuestChoice.Existing -> {
                                Box(Modifier.size(8.dp).background(QuestColors.color(c.quest.color, colors.dark, colors.ink3), CircleShape))
                                Text(c.quest.name, Modifier.padding(start = 8.dp))
                            }
                            is QuestChoice.New -> Text(stringResource(Terms.newItemNamed.res, c.name), color = colors.ink2)
                        }
                    }
                }
            }
        }
    }
}
