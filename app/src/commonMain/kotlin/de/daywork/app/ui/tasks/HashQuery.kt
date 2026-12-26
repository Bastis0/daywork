package de.daywork.app.ui.tasks

/** A `#query` at the end of a task title being typed: [title] without it, [query] after the `#`. */
data class HashQuery(val title: String, val query: String)

/** The last `#` that starts a word (at the start or after a space); everything after it is the quest query. */
fun parseHash(text: String): HashQuery? {
    var i = text.length - 1
    while (i >= 0) {
        if (text[i] == '#' && (i == 0 || text[i - 1] == ' ')) return HashQuery(text.substring(0, i).trimEnd(), text.substring(i + 1))
        i--
    }
    return null
}
