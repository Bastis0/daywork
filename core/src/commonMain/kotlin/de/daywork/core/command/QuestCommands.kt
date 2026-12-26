package de.daywork.core.command

import de.daywork.core.event.Payload
import de.daywork.core.event.QuestChanged
import de.daywork.core.event.QuestCreated
import de.daywork.core.event.QuestDeleted
import de.daywork.core.event.QuestRestored
import de.daywork.core.model.EntityId
import de.daywork.core.model.QuestColor
import de.daywork.core.projection.Quest
import de.daywork.core.projection.QuestState

/** Pure: proposes payloads for quests; the caller appends them. */
object QuestCommands {
    const val MAX_TEXT = 500

    /** [color] null picks the first palette tone no active quest uses (Quest preselects the next free one). */
    fun create(s: QuestState, name: String, icon: String, color: QuestColor?, description: String): List<Payload> {
        val n = cleanName(name)
        val used = s.activeQuests.map { it.color }.toSet()
        val c = color ?: (0 until QuestColor.PALETTE_SIZE).map { QuestColor.Palette(it) }.firstOrNull { it !in used }
            ?: QuestColor.Palette(s.quests.size % QuestColor.PALETTE_SIZE)
        val order = (s.quests.values.maxOfOrNull { it.order } ?: 0.0) + 1
        return listOf(QuestCreated(EntityId.random(), n, icon, c, order, description))
    }

    fun change(
        s: QuestState, quest: EntityId, name: String? = null, icon: String? = null, color: QuestColor? = null,
        description: String? = null,
    ): List<Payload> {
        val q = known(s, quest)
        return listOf(QuestChanged(quest, name?.let { cleanName(it) }, icon, color, description, base = q.history.last().id))
    }

    fun complete(s: QuestState, quest: EntityId): List<Payload> =
        listOf(QuestChanged(quest, done = true, base = known(s, quest).history.last().id))

    fun reopen(s: QuestState, quest: EntityId): List<Payload> =
        listOf(QuestChanged(quest, done = false, base = known(s, quest).history.last().id))

    fun delete(s: QuestState, quest: EntityId): List<Payload> {
        known(s, quest)
        return listOf(QuestDeleted(quest))
    }

    fun restore(s: QuestState, quest: EntityId): List<Payload> {
        require(quest in s.quests) { "Unknown quest $quest" }
        return listOf(QuestRestored(quest))
    }

    /** Moves an active quest to [index] among the active quests. */
    fun moveTo(s: QuestState, quest: EntityId, index: Int): List<Payload> {
        val q = known(s, quest)
        val others = s.activeQuests.filter { it.id != quest }
        val i = index.coerceIn(0, others.size)
        val before = others.getOrNull(i - 1)?.order
        val after = others.getOrNull(i)?.order
        val order = when {
            before == null && after == null -> q.order
            before == null -> after!! - 1
            after == null -> before + 1
            else -> (before + after) / 2
        }
        return listOf(QuestChanged(quest, order = order, base = q.history.last().id))
    }

    private fun known(s: QuestState, quest: EntityId): Quest =
        requireNotNull(s.quests[quest]?.takeIf { !it.deleted }) { "Unknown quest $quest" }

    fun cleanName(name: String): String {
        val n = name.trim()
        require(n.isNotEmpty()) { "Name must not be blank" }
        return n.take(MAX_TEXT)
    }
}
