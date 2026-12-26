package de.daywork.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import de.daywork.app.generated.resources.*
import de.daywork.app.settings.Term
import org.jetbrains.compose.resources.StringResource

/** The wording chosen on this device (topic, project or mission). Display only: data and events never contain it. */
val LocalTerm: ProvidableCompositionLocal<Term> = staticCompositionLocalOf { Term.TOPIC }

/** One text in the three wordings. Whole sentences, because gender and case differ (das Thema, die Mission). */
class TermText(val topic: StringResource, val project: StringResource, val mission: StringResource) {
    fun of(t: Term): StringResource = when (t) {
        Term.TOPIC -> topic
        Term.PROJECT -> project
        Term.MISSION -> mission
    }
}

/** The text in the chosen wording, for `stringResource`. */
val TermText.res: StringResource @Composable get() = of(LocalTerm.current)

object Terms {
    val areaItems = TermText(Res.string.area_quests_topic, Res.string.area_quests_project, Res.string.area_quests_mission)
    val groupItems = TermText(Res.string.group_quests_topic, Res.string.group_quests_project, Res.string.group_quests_mission)
    val sectionItemTasks = TermText(Res.string.section_quest_tasks_topic, Res.string.section_quest_tasks_project, Res.string.section_quest_tasks_mission)
    val taskAddItem = TermText(Res.string.task_add_quest_topic, Res.string.task_add_quest_project, Res.string.task_add_quest_mission)
    val taskAddItemChip = TermText(Res.string.task_add_quest_chip_topic, Res.string.task_add_quest_chip_project, Res.string.task_add_quest_chip_mission)
    val menuChangeItem = TermText(Res.string.menu_change_quest_topic, Res.string.menu_change_quest_project, Res.string.menu_change_quest_mission)
    val noItem = TermText(Res.string.no_quest_topic, Res.string.no_quest_project, Res.string.no_quest_mission)
    val newItemNamed = TermText(Res.string.new_quest_named_topic, Res.string.new_quest_named_project, Res.string.new_quest_named_mission)
    val itemPickTitle = TermText(Res.string.quest_pick_title_topic, Res.string.quest_pick_title_project, Res.string.quest_pick_title_mission)
    val itemRequired = TermText(Res.string.quest_required_topic, Res.string.quest_required_project, Res.string.quest_required_mission)
    val itemRequiredNone = TermText(Res.string.quest_required_none_topic, Res.string.quest_required_none_project, Res.string.quest_required_none_mission)
    val taskItem = TermText(Res.string.task_quest_topic, Res.string.task_quest_project, Res.string.task_quest_mission)
    val undoItemDeleted = TermText(Res.string.undo_quest_deleted_topic, Res.string.undo_quest_deleted_project, Res.string.undo_quest_deleted_mission)
    val filterItems = TermText(Res.string.filter_quests_topic, Res.string.filter_quests_project, Res.string.filter_quests_mission)
    val filterAll = TermText(Res.string.filter_all_topic, Res.string.filter_all_project, Res.string.filter_all_mission)
    val tasksEmptyHint = TermText(Res.string.tasks_empty_hint_topic, Res.string.tasks_empty_hint_project, Res.string.tasks_empty_hint_mission)
    val itemNew = TermText(Res.string.quest_new_topic, Res.string.quest_new_project, Res.string.quest_new_mission)
    val itemsEmpty = TermText(Res.string.quests_empty_topic, Res.string.quests_empty_project, Res.string.quests_empty_mission)
    val itemsEmptyHint = TermText(Res.string.quests_empty_hint_topic, Res.string.quests_empty_hint_project, Res.string.quests_empty_hint_mission)
    val itemDialogEdit = TermText(Res.string.quest_dialog_edit_topic, Res.string.quest_dialog_edit_project, Res.string.quest_dialog_edit_mission)
    val itemCreate = TermText(Res.string.quest_create_topic, Res.string.quest_create_project, Res.string.quest_create_mission)
    val itemComplete = TermText(Res.string.quest_complete_topic, Res.string.quest_complete_project, Res.string.quest_complete_mission)
    val itemReopen = TermText(Res.string.quest_reopen_topic, Res.string.quest_reopen_project, Res.string.quest_reopen_mission)
    val itemDelete = TermText(Res.string.quest_delete_topic, Res.string.quest_delete_project, Res.string.quest_delete_mission)
    val qrByItem = TermText(Res.string.qr_by_quest_topic, Res.string.qr_by_quest_project, Res.string.qr_by_quest_mission)
    val qrPlannedHint = TermText(Res.string.qr_planned_hint_topic, Res.string.qr_planned_hint_project, Res.string.qr_planned_hint_mission)
    val scGo = TermText(Res.string.sc_go_topic, Res.string.sc_go_project, Res.string.sc_go_mission)
}
