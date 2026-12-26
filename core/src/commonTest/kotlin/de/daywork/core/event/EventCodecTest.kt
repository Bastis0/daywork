package de.daywork.core.event

import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.SerializationException

class EventCodecTest {
    private val device = DeviceId("Pixel-8_a3f2")
    private val t = Instant.parse("2026-11-24T07:02:00Z")
    private fun id(n: Int) = EntityId("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private fun event(payload: Payload, seq: Long = 1) = Event(id(99), device, seq, t, 60, payload)

    @Test
    fun roundTripsEveryPayloadType() {
        val payloads = listOf(
            WorkStarted(id(1), t, Place.OFFICE),
            WorkStarted(id(1), t, null),
            WorkStopped(id(1), t),
            WorkCorrected(id(1), start = t, end = t, place = Place.HOME, clearPlace = true),
            WorkCorrected(id(1)),
            WorkVoided(id(1), "duplicate"),
            AbsenceSet(id(2), AbsenceKind.VACATION, LocalDate(2026, 12, 21), LocalDate(2026, 12, 23), FullDay, true, "Weihnachten"),
            AbsenceSet(id(2), AbsenceKind.CHILD_SICK, LocalDate(2026, 12, 1), LocalDate(2026, 12, 1), TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false),
            AbsenceVoided(id(2)),
            ScheduleSet(LocalDate(2027, 1, 1), listOf(360, 360, 360, 360, 360, 0, 0), State.NW),
            QuestCountsAsWork(id(3), true),
            TaskTimerStarted(id(4), id(5), id(3), t),
            TaskTimerStarted(id(4), id(5), null, t),
            TaskTimerStopped(id(4), t),
            ConflictResolved(listOf(id(1), id(6)), Resolution.MERGE),
        )
        payloads.forEachIndexed { i, p ->
            val e = event(p, i + 1L)
            assertEquals(e, EventCodec.decodeLine(EventCodec.encodeLine(e)), p.toString())
        }
    }

    @Test
    fun lineHasTypeDiscriminator() {
        val line = EventCodec.encodeLine(event(WorkStarted(id(1), t, Place.OFFICE)))
        assertTrue(line.contains("\"type\":\"work.started\""), line)
        assertFalse(line.contains('\n'))
    }

    @Test
    fun ignoresUnknownFields() {
        val line = EventCodec.encodeLine(event(WorkStopped(id(1), t)))
        val extended = line.replace("\"type\":\"work.stopped\"", "\"type\":\"work.stopped\",\"future\":1")
        assertTrue(extended.contains("\"future\":1"))
        assertEquals(event(WorkStopped(id(1), t)), EventCodec.decodeLine(extended))
    }

    @Test
    fun unknownTypeFails() {
        val line = EventCodec.encodeLine(event(WorkStopped(id(1), t))).replace("work.stopped", "quest.renamed.v9")
        assertFailsWith<SerializationException> { EventCodec.decodeLine(line) }
    }
    @Test
    fun invalidPayloadsAreRejected() {
        fun line(p: Payload) = EventCodec.encodeLine(event(p))
        val schedule = line(ScheduleSet(LocalDate(2027, 1, 1), listOf(360, 360, 360, 360, 360, 0, 0), State.NW))
            .replace("[360,360,360,360,360,0,0]", "[360,360,360,360,360,0]")
        assertFailsWith<IllegalArgumentException> { EventCodec.decodeLine(schedule) }
        assertFailsWith<IllegalArgumentException> { ScheduleSet(LocalDate(2027, 1, 1), listOf(2000, 0, 0, 0, 0, 0, 0), State.NW) }
        assertFailsWith<IllegalArgumentException> {
            AbsenceSet(id(2), AbsenceKind.VACATION, LocalDate(2026, 12, 23), LocalDate(2026, 12, 21), FullDay, true)
        }
        assertFailsWith<IllegalArgumentException> { TimeRange(LocalTime(15, 0), LocalTime(13, 0)) }
    }

    @Test
    fun schemaVersionWritten() {
        val line = EventCodec.encodeLine(event(WorkStopped(id(1), t)))
        assertTrue(line.contains("\"v\":1"), line)
        assertTrue(line.contains("\"offsetMinutes\":60"), line)
    }

    @Test
    fun newerSchemaVersionFails() {
        val line = EventCodec.encodeLine(event(WorkStopped(id(1), t))).replace("\"v\":1", "\"v\":${Event.SCHEMA + 1}")
        val e = assertFailsWith<UnsupportedSchemaException> { EventCodec.decodeLine(line) }
        assertEquals(Event.SCHEMA + 1, e.version)
    }
}
