package de.daywork.app.state

import de.daywork.core.event.Payload
import de.daywork.core.projection.Projection
import kotlin.time.Instant

enum class UndoKind { TASK_DELETED, QUEST_DELETED, ENTRY_DELETED, MOVED_TODAY, MOVED_TOMORROW, MOVED_NEXT_WEEK, MOVED, DONE, RULE_DELETED }

/**
 * The last action that "Rückgängig" can revert (toast + Ctrl+Z). [inverse] builds normal events (synced like any
 * change), never a local rollback. Valid until [until].
 */
data class UndoAction(val kind: UndoKind, val title: String, val until: Instant, val inverse: (Projection) -> List<Payload>)
