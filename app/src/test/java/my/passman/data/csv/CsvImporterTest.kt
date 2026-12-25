package my.passman.data.csv

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import my.passman.data.backup.BackupManager
import my.passman.data.record.RecordField
import my.passman.data.record.RecordType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Each app's CSV as it writes it: the header as is, rows made up. */
class CsvImporterTest {
    private fun records(csv: String) = convert(csv.trimIndent(), NOW).payload.records

    private fun record(csv: String) = records(csv).single()

    @Test
    fun googlePasswordManager() {
        val record =
            record(
                """
                name,url,username,password,note
                mbank.pl,https://online.mbank.pl/,anna.nowak,"Tajne,2026 ",PIN at the branch
                """,
            )

        assertEquals(RecordType.LOGIN, record.type)
        assertEquals("mbank.pl", record.name)
        assertEquals(
            mapOf(
                RecordField.USERNAME to "anna.nowak",
                // A password keeps its spaces.
                RecordField.PASSWORD to "Tajne,2026 ",
                RecordField.WEBSITE to "https://online.mbank.pl/",
            ),
            record.fields,
        )
        assertEquals("PIN at the branch", record.comment)
        assertEquals(NOW, record.created)
        assertNull(record.tagUuid)
    }

    @Test
    fun firefox_namesTheRecordByItsSite_andKeepsItsTimes() {
        val record =
            record(
                """
                "url","username","password","httpRealm","formActionOrigin","guid","timeCreated","timeLastUsed","timePasswordChanged"
                "https://www.revolut.com","anna","pass1",,"https://www.revolut.com","{5f2a}","1709287200000","1749976245000","1749976245000"
                """,
            )

        assertEquals("revolut.com", record.name)
        // Nothing from the browser's own columns lands in the comment.
        assertEquals("", record.comment)
        assertEquals(1_709_287_200_000, record.created)
        assertEquals(1_749_976_245_000, record.modified)
    }

    @Test
    fun applePasswords_putTheOneTimeCodeInTheComment() {
        val record =
            record(
                """
                Title,URL,Username,Password,Notes,OTPAuth
                ING,https://login.ing.pl,anna,pass2,,otpauth://totp/ING?secret=JBSWY3DP
                """,
            )

        assertEquals("ING", record.name)
        assertEquals("TOTP: otpauth://totp/ING?secret=JBSWY3DP", record.comment)
    }

    @Test
    fun lastPass_secureNotesAndGroups() {
        val conversion =
            convert(
                """
                url,username,password,totp,extra,name,grouping,fav
                https://allegro.pl,anna,pass3,,,Allegro,Shopping,0
                http://sn,,,,"Wi-Fi at home: tajne",Home notes,Personal\Home,0
                """.trimIndent(),
                NOW,
            )
        val (allegro, note) = conversion.payload.records

        assertEquals(listOf(RecordType.LOGIN, RecordType.NOTE), listOf(allegro.type, note.type))
        assertEquals(mapOf(RecordField.TEXT to "Wi-Fi at home: tajne"), note.fields)
        assertEquals(listOf("Shopping", "Personal-Home"), conversion.payload.tags.map { it.name })
        assertEquals(conversion.payload.tags[0].uuid, allegro.tagUuid)
    }

    @Test
    fun keePassXC_dropsTheRootGroup() {
        val conversion =
            convert(
                """
                "Group","Title","Username","Password","URL","Notes","TOTP","Icon","Last Modified","Created"
                "Root/Internet","Wise","anna","pass4","https://wise.com","","","0","2025-06-15T08:30:45Z","2024-03-01T10:00:00Z"
                "Root","Router","admin","pass5","","","","0","",""
                """.trimIndent(),
                NOW,
            )

        assertEquals(listOf("Internet"), conversion.payload.tags.map { it.name })
        val (wise, router) = conversion.payload.records
        assertEquals(1_709_287_200_000, wise.created)
        assertEquals(1_749_976_245_000, wise.modified)
        assertNull(router.tagUuid)
    }

    @Test
    fun nordPass_skipsCards_andKeepsUnknownColumnsInTheComment() {
        val conversion =
            convert(
                """
                name,url,additional_urls,username,password,note,cardholdername,cardnumber,cvc,expirydate,zipcode,folder,type
                PKO BP,https://www.ipko.pl,https://m.ipko.pl,anna,pass6,,,,,,,Banks,password
                Visa,,,,,,ANNA NOWAK,4111111111111111,123,05/28,,Banks,credit_card
                """.trimIndent(),
                NOW,
            )

        assertEquals(1, conversion.skipped)
        val record = conversion.payload.records.single()
        assertEquals("additional_urls: https://m.ipko.pl", record.comment)
    }

    @Test
    fun bitwardenAndProton_emailAndTypeColumns() {
        val records =
            records(
                """
                type,name,url,email,username,password,note,totp,createTime,modifyTime,vault
                login,Orange,https://orange.pl,anna@example.com,,pass7,,,1709287200,1749976245,Personal
                note,Recovery codes,,,,,"1111 2222",,1709287200,1709287200,Personal
                alias,anna.alias@example.com,,,,,,,1709287200,1709287200,Personal
                """,
            )

        assertEquals(listOf(RecordType.LOGIN, RecordType.NOTE), records.map { it.type })
        // With no username, the email is the login.
        assertEquals("anna@example.com", records[0].fields[RecordField.USERNAME])
        assertEquals(1_749_976_245_000, records[0].modified)
    }

    @Test
    fun sameContent_getsTheSameUuid_inEveryImport() {
        val csv = "name,url,username,password\nAllegro,https://allegro.pl,anna,pass3\nAllegro,https://allegro.pl,anna,other"

        val first = convert(csv, NOW).payload.records
        val second = convert(csv, NOW + 1).payload.records

        assertEquals(first.map { it.uuid }, second.map { it.uuid })
        assertNotEquals(first[0].uuid, first[1].uuid)
    }

    @Test
    fun noPasswordColumn_isNoPasswordExport() {
        assertThrows<NotAPasswordCsvException> { convert("date,amount\n2026-01-01,10", NOW) }
        assertThrows<NotAPasswordCsvException> { convert("", NOW) }
    }

    @Test
    fun import_countsWhatWasAddedAndWhatWasThere() =
        runTest {
            val backupManager = mockk<BackupManager> { coEvery { addMissing(any()) } returns 1 }
            val csv = "name,url,username,password,type\nA,,a,1,login\nB,,b,2,login\nC,,c,3,card"

            val result = CsvImporter(backupManager).import(csv.toByteArray(), NOW)

            assertEquals(CsvImportResult(added = 1, existing = 1, skipped = 1), result)
        }

    @Test
    fun hostOf_takesTheSiteOrTheApp() {
        assertEquals("example.com", hostOf("https://www.example.com:8443/login?x=1"))
        assertEquals("medium.com", hostOf("https://medium.com/@anna"))
        assertEquals("com.revolut.revolut", hostOf("android://abc123==@com.revolut.revolut/"))
        assertNull(hostOf(""))
    }

    @Test
    fun time_readsSecondsMillisAndIso() {
        assertEquals(1_709_287_200_000, time("1709287200"))
        assertEquals(1_709_287_200_000, time("1709287200000"))
        assertEquals(1_709_287_200_000, time("2024-03-01 10:00:00"))
        assertNull(time("yesterday"))
    }

    private companion object {
        const val NOW = 1_800_000_000_000
    }
}
