package de.daywork.core.command

import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.projection.Projection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class WorkCommandsTest {
    private fun t(hhmm: String, date: String = "2026-11-24") = Instant.parse("${date}T$hhmm:00Z")
    private val workQuest = EntityId.random()
    private val privateQuest = EntityId.random()
    private val task = EntityId.random()

    private fun withQuests() = TestLog().add(QuestCountsAsWork(workQuest, true), t("07:00"))

    @Test
    fun startIsIdempotent() {
        val log = TestLog()
        val first = WorkCommands.start(log.projection, t("08:00"), Place.HOME)
        val started = assertIs<WorkStarted>(first.single())
        assertEquals(t("08:00"), started.start)
        assertEquals(Place.HOME, started.place)
        log.add(first, t("08:00"))
        assertTrue(WorkCommands.start(log.projection, t("08:05"), Place.HOME).isEmpty())
    }

    @Test
    fun stopIsIdempotent() {
        assertTrue(WorkCommands.stop(Projection.EMPTY, t("12:00")).isEmpty())
        val log = TestLog()
        log.add(WorkCommands.start(log.projection, t("08:00"), null), t("08:00"))
        val stop = WorkCommands.stop(log.projection, t("12:00"))
        assertEquals(t("12:00"), assertIs<WorkStopped>(stop.single()).end)
        log.add(stop, t("12:00"))
        assertTrue(WorkCommands.stop(log.projection, t("12:01")).isEmpty())
    }

    @Test
    fun stopEndsEveryRunningSection() {
        val log = TestLog()
            .add(WorkStarted(EntityId.random(), t("08:00"), null), t("08:00"))
            .add(WorkStarted(EntityId.random(), t("08:10"), null), t("08:10"))
        val stop = WorkCommands.stop(log.projection, t("12:00"))
        assertEquals(2, stop.size)
        log.add(stop, t("12:00"))
        assertNull(log.projection.runningSection)
    }

    @Test
    fun stopAlsoStopsWorkQuestTimer() {
        val log = withQuests()
        log.add(WorkCommands.startTimer(log.projection, task, workQuest, t("08:00"), Place.OFFICE), t("08:00"))
        val stop = WorkCommands.stop(log.projection, t("12:00"))
        assertTrue(stop.any { it is TaskTimerStopped })
        log.add(stop, t("12:00"))
        assertNull(log.projection.runningTimer)
        assertNull(log.projection.runningSection)
    }

    @Test
    fun stopKeepsPrivateTimerRunning() {
        val log = withQuests()
        log.add(WorkCommands.start(log.projection, t("08:00"), null), t("08:00"))
        log.add(WorkCommands.startTimer(log.projection, task, privateQuest, t("09:00"), null), t("09:00"))
        val stop = WorkCommands.stop(log.projection, t("12:00"))
        assertTrue(stop.none { it is TaskTimerStopped })
        log.add(stop, t("12:00"))
        assertTrue(log.projection.runningTimer != null)
    }

    @Test
    fun workQuestTimerStartsWork() {
        val payloads = WorkCommands.startTimer(withQuests().projection, task, workQuest, t("08:00"), Place.OFFICE)
        assertEquals(2, payloads.size)
        val work = assertIs<WorkStarted>(payloads[0])
        assertEquals(Place.OFFICE, work.place)
        val timer = assertIs<TaskTimerStarted>(payloads[1])
        assertEquals(task, timer.task)
        assertEquals(workQuest, timer.quest)
    }

    @Test
    fun workQuestTimerDoesNotStartWorkTwice() {
        val log = withQuests()
        log.add(WorkCommands.start(log.projection, t("08:00"), null), t("08:00"))
        val payloads = WorkCommands.startTimer(log.projection, task, workQuest, t("09:00"), null)
        assertIs<TaskTimerStarted>(payloads.single())
    }

    @Test
    fun privateTimerDoesNotStartWork() {
        val payloads = WorkCommands.startTimer(withQuests().projection, task, privateQuest, t("08:00"), null)
        assertIs<TaskTimerStarted>(payloads.single())
        assertIs<TaskTimerStarted>(WorkCommands.startTimer(withQuests().projection, task, null, t("08:00"), null).single())
    }

    @Test
    fun newTimerStopsPreviousTimer() {
        val log = withQuests()
        log.add(WorkCommands.startTimer(log.projection, task, privateQuest, t("08:00"), null), t("08:00"))
        val previous = log.projection.runningTimer!!
        val payloads = WorkCommands.startTimer(log.projection, EntityId.random(), privateQuest, t("09:00"), null)
        assertEquals(TaskTimerStopped(previous.id, t("09:00")), payloads.first())
        log.add(payloads, t("09:00"))
        assertEquals(2, log.projection.timers.size)
        assertTrue(log.projection.runningTimer!!.id != previous.id)
    }

    @Test
    fun stopTimer() {
        val log = withQuests()
        assertTrue(WorkCommands.stopTimer(log.projection, t("08:00")).isEmpty())
        log.add(WorkCommands.startTimer(log.projection, task, workQuest, t("08:00"), null), t("08:00"))
        val payloads = WorkCommands.stopTimer(log.projection, t("09:00"))
        assertIs<TaskTimerStopped>(payloads.single())
        log.add(payloads, t("09:00"))
        assertNull(log.projection.runningTimer)
        assertTrue(log.projection.runningSection != null)   // work keeps running
    }

    @Test
    fun finishForgottenSetsEnd() {
        val log = withQuests()
        log.add(WorkCommands.startTimer(log.projection, task, workQuest, t("15:30", "2026-11-23"), null), t("15:30", "2026-11-23"))
        val payloads = WorkCommands.finishForgotten(log.projection, t("15:45", "2026-11-23"), t("06:45"))
        assertIs<WorkCorrected>(payloads.first())
        log.add(payloads, t("06:45"))
        val s = log.projection.sections.single()
        assertEquals(t("15:45", "2026-11-23"), s.end)
        assertTrue(s.edited)
        assertEquals(t("15:45", "2026-11-23"), log.projection.timers.single().end)
    }

    @Test
    fun finishForgottenRejectsEndBeforeStart() {
        val log = TestLog()
        log.add(WorkCommands.start(log.projection, t("08:00"), null), t("08:00"))
        assertFailsWith<IllegalArgumentException> { WorkCommands.finishForgotten(log.projection, t("07:59"), t("09:00")) }
        assertTrue(WorkCommands.finishForgotten(Projection.EMPTY, t("07:59"), t("09:00")).isEmpty())
    }

    @Test
    fun finishForgottenRejectsFutureEnd() {
        val log = TestLog()
        log.add(WorkCommands.start(log.projection, t("08:00", "2026-11-23"), null), t("08:00", "2026-11-23"))
        assertFailsWith<IllegalArgumentException> { WorkCommands.finishForgotten(log.projection, t("18:00"), t("09:00")) }
    }

    @Test
    fun correctCommandSetsBase() {
        val log = TestLog()
        log.add(WorkCommands.start(log.projection, t("08:00"), null), t("08:00"))
        val section = log.projection.sections.single()
        val payload = assertIs<WorkCorrected>(WorkCommands.correct(log.projection, section.id, end = t("12:00")).single())
        assertEquals(section.history.last().id, payload.base)
        assertEquals(emptyList(), payload.known)
        assertFailsWith<IllegalArgumentException> { WorkCommands.correct(log.projection, section.id, end = t("07:00")) }
        assertFailsWith<IllegalArgumentException> { WorkCommands.correct(log.projection, EntityId.random(), end = t("12:00")) }
        val forgotten = assertIs<WorkCorrected>(WorkCommands.finishForgotten(log.projection, t("12:00"), t("13:00")).first())
        assertEquals(section.history.last().id, forgotten.base)
    }
}
