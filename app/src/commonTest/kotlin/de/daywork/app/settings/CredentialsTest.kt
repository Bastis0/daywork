package de.daywork.app.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

class CredentialsTest {
    private val all = listOf(
        SyncCredentials.WebDav("https://cloud.example.org/dav/", "anna", "pw-secret-1"),
        SyncCredentials.Smb("nas", "daten", "FIRMA", "anna", "pw-secret-2"),
        SyncCredentials.GoogleDrive("anna@example.org", "token-secret-3"),
        SyncCredentials.GoogleDrive("anna@example.org", null),
    )

    /** Exactly what 1.0.x wrote. */
    @Test
    fun oldCredentialsWithoutTypeAreWebDav() = assertEquals(
        CredentialsResult.Found(SyncCredentials.WebDav("https://c.example/dav/", "anna", "pw")),
        SyncCredentials.decode("""{"baseUrl":"https://c.example/dav/","user":"anna","appPassword":"pw"}""".encodeToByteArray() + 10),
    )

    @Test
    fun eachKindRoundTrips() { for (c in all) assertEquals(CredentialsResult.Found(c), SyncCredentials.decode(c.encode())) }

    @Test
    fun unknownTypeIsReportedAndKept() {
        val r = SyncCredentials.decode("""{"type":"ftp","host":"x"}""".encodeToByteArray())
        assertEquals(CredentialsResult.Unknown, r)
        assertIs<SecretResult.Unavailable>(r.secretResult())
    }

    @Test
    fun damagedIsDamaged() {
        for (t in listOf("", "not json", "[]", "{}", """{"type":"smb"}""", """{"type":{}}""")) {
            val r = SyncCredentials.decode(t.encodeToByteArray())
            assertEquals(CredentialsResult.Damaged, r, t)
            assertNull(r.secretResult())
        }
    }

    @Test
    fun toStringHidesSecrets() { for (c in all) assertFalse("secret" in c.toString(), c.toString()) }

    /** 1.0.x ignores unknown keys: going back to it keeps the Nextcloud login. */
    @Test
    fun webDavStaysReadableForOldVersions() {
        val t = all[0].encode().decodeToString()
        for (k in listOf("\"baseUrl\":", "\"user\":", "\"appPassword\":")) kotlin.test.assertTrue(k in t)
    }
}
