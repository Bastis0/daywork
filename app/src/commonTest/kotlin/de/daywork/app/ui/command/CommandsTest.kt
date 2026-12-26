package de.daywork.app.ui.command

import kotlin.test.Test
import kotlin.test.assertEquals

class CommandsTest {
    private fun c(label: String, group: CommandGroup) = Command(label, label, group, null) {}
    private val all = listOf(
        c("Arbeit starten · Büro", CommandGroup.ACTIONS), c("Arbeit starten · Homeoffice", CommandGroup.ACTIONS),
        c("Arbeit nachtragen", CommandGroup.ACTIONS), c("Zum Plan", CommandGroup.GO_TO),
        c("Arbeitsvertrag lesen", CommandGroup.TASKS), c("Neue Aufgabe", CommandGroup.ACTIONS),
    )

    @Test
    fun filterAllWords() = assertEquals(
        listOf("Arbeit starten · Büro", "Arbeit starten · Homeoffice"),
        filterCommands(all, "arb sta").map { it.label },
    )

    @Test
    fun tasksAfterActions() = assertEquals(
        listOf("Arbeit starten · Büro", "Arbeit starten · Homeoffice", "Arbeit nachtragen", "Arbeitsvertrag lesen"),
        filterCommands(all, "arbeit").map { it.label },
    )

    @Test
    fun emptyQueryKeepsOrderWithoutTasks() =
        assertEquals(5, filterCommands(all, "").size)

    @Test
    fun exactMatchFirst() = assertEquals(
        "Zum Plan",
        filterCommands(all + c("Planlayout ändern", CommandGroup.ACTIONS), "zum plan").first().label,
    )
}
