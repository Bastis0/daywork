package de.daywork.app.settings

import de.daywork.app.TempDir
import de.daywork.core.store.AtomicFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class DeviceSettingsTest {
    private val dir = TempDir()
    private val store = SettingsStore(dir.path)
    private val file = Path(dir.path, "settings.json")

    @AfterTest fun cleanup() = dir.delete()

    @Test
    fun defaultsMatchBastiansChoices() {
        assertEquals(SyncInterval.Preset(30), DeviceSettings().syncInterval)
        assertTrue(DeviceSettings().syncOnAction)
        assertEquals(listOf(15, 30, 60, 120, 240), SyncInterval.PRESETS)
    }

    @Test
    fun customAcceptsFiveMinutesToTwentyFourHours() {
        assertEquals(SyncInterval.Custom(5), SyncInterval.custom(0, 5))
        assertEquals(SyncInterval.Custom(1440), SyncInterval.custom(24, 0))
        assertEquals(SyncInterval.Custom(270), SyncInterval.custom(4, 30))
        assertNull(SyncInterval.custom(0, 4))
        assertNull(SyncInterval.custom(24, 1))
        assertNull(SyncInterval.custom(-1, 30))
        assertNull(SyncInterval.custom(0, 60))
    }

    @Test
    fun minutesOrNull() {
        assertEquals(30, SyncInterval.Preset(30).minutesOrNull)
        assertEquals(270, SyncInterval.Custom(270).minutesOrNull)
        assertNull(SyncInterval.Off.minutesOrNull)
    }

    @Test
    fun sanitizedClampsInvalidValues() {
        val s = DeviceSettings(
            syncInterval = SyncInterval.Preset(17), lateHour = "25:99", zoneId = "Mars/Base", maxContinuousMinutes = 5,
        ).sanitized()
        assertEquals(SyncInterval.Preset(30), s.syncInterval)
        assertEquals("22:00", s.lateHour)
        assertNull(s.zoneId)
        assertEquals(60, s.maxContinuousMinutes)
        assertEquals(SyncInterval.Custom(5), DeviceSettings(syncInterval = SyncInterval.Custom(0)).sanitized().syncInterval)
        assertEquals(SyncInterval.Custom(1440), DeviceSettings(syncInterval = SyncInterval.Custom(99999)).sanitized().syncInterval)
        assertEquals("DayWork", DeviceSettings(syncFolder = "  ").sanitized().syncFolder)
        assertEquals("Europe/Berlin", DeviceSettings(zoneId = "Europe/Berlin").sanitized().zoneId)
    }

    @Test
    fun reminderSettingsFromValues() {
        val r = DeviceSettings(lateHour = "20:30", maxContinuousMinutes = 480).reminderSettings()
        assertEquals("20:30", r.lateHour.toString())
        assertEquals(480, r.maxContinuousMinutes)
    }

    @Test
    fun roundTrip() {
        for (s in listOf(DeviceSettings(syncInterval = SyncInterval.Custom(270)), DeviceSettings(syncInterval = SyncInterval.Off, syncOnAction = false))) {
            store.save(s)
            assertEquals(s, store.load())
        }
    }

    @Test
    fun missingFileGivesDefaults() = assertEquals(DeviceSettings(), store.load())

    @Test
    fun brokenFileIsKeptAsBadAndDefaultsUsed() {
        AtomicFile.write(file, """{"syncInterval":""".encodeToByteArray())
        assertEquals(DeviceSettings(), store.load())
        assertEquals("""{"syncInterval":""", AtomicFile.readOrNull(Path(dir.path, "settings.json.bad"))!!.decodeToString())
    }

    @Test
    fun loadSanitizes() {
        AtomicFile.write(file, """{"syncInterval":{"type":"custom","minutes":0}}""".encodeToByteArray())
        assertEquals(SyncInterval.Custom(5), store.load().syncInterval)
    }

    @Test
    fun unknownFieldsAreIgnored() {
        AtomicFile.write(file, """{"futureOption":true,"syncOnAction":false}""".encodeToByteArray())
        assertFalse(store.load().syncOnAction)
        assertFalse(SystemFileSystem.exists(Path(dir.path, "settings.json.bad")))
    }

    @Test
    fun fileNeverContainsSecrets() {
        store.save(DeviceSettings())
        val text = assertNotNull(AtomicFile.readOrNull(file)).decodeToString().lowercase()
        for (word in listOf("password", "apppassword", "\"user\"")) assertFalse(word in text, word)
    }

    @Test
    fun unknownLanguageKeepsOtherSettings() {
        AtomicFile.write(file, """{"language":"XX","weekGoalHours":33}""".encodeToByteArray())
        val s = store.load()
        assertNull(s.language)
        assertEquals(33, s.weekGoalHours)
        store.save(s.copy(language = de.daywork.app.format.Language.CS))
        assertEquals(de.daywork.app.format.Language.CS, store.load().language)
        assertNull(store.load().copy(language = null).also { store.save(it) }.let { store.load().language })
    }
}
