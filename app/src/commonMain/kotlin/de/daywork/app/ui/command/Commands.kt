package de.daywork.app.ui.command

enum class CommandGroup { ACTIONS, GO_TO, QUESTS, TASKS }

/** One entry of the command palette; [id] is stable for keys and tests. */
data class Command(val id: String, val label: String, val group: CommandGroup, val shortcut: String?, val run: () -> Unit)

/**
 * Case-insensitive; every word of [query] must occur in the label. An exact label match comes first, then groups in
 * the order actions, go to, quests, tasks; tasks only when there is a query (the palette would be endless otherwise).
 */
fun filterCommands(commands: List<Command>, query: String): List<Command> {
    val q = query.trim().lowercase()
    val words = q.split(' ').filter { it.isNotEmpty() }
    return commands
        .filter { c -> (words.isNotEmpty() || c.group != CommandGroup.TASKS) && words.all { c.label.lowercase().contains(it) } }
        .sortedWith(compareBy({ if (q.isNotEmpty() && it.label.lowercase() == q) 0 else 1 }, { it.group.ordinal }))
}
