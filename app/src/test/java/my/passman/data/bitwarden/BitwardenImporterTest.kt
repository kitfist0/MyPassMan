package my.passman.data.bitwarden

import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import my.passman.data.backup.BackupManager
import my.passman.data.backup.BackupManager.BackupPayload
import my.passman.data.backup.tagName
import my.passman.data.crypto.Argon2id
import my.passman.data.record.RecordField
import my.passman.data.record.RecordType
import org.bouncycastle.util.encoders.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.MessageDigest
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The exports under test/resources/bitwarden were made apart from this code (Python and openssl,
 * see generate.py there), so these tests check the format, not this code against itself.
 */
class BitwardenImporterTest {
    private val merged = slot<BackupPayload>()
    private val backupManager = mockk<BackupManager> { coEvery { mergeVault(capture(merged)) } returns Unit }
    private val importer = BitwardenImporter(backupManager)

    private fun file(name: String): ByteArray = requireNotNull(javaClass.getResourceAsStream("/bitwarden/$name")).use { it.readBytes() }

    private fun record(name: String) = merged.captured.records.single { it.name == name }

    @Test
    fun plainExport_needsNoPassword_andImportsEveryKnownType() =
        runTest {
            assertFalse(importer.needsPassword(file("plain.json")))

            val result = importer.import(file("plain.json"), password = null, now = NOW)

            assertEquals(BitwardenImportResult(imported = 5, skipped = 1), result)
            assertEquals(
                listOf(RecordType.LOGIN, RecordType.NOTE, RecordType.CARD, RecordType.DOCUMENT, RecordType.NOTE),
                merged.captured.records.map { it.type },
            )
        }

    @Test
    fun login_keepsItsFields_andWhatItHasNoFieldForGoesToTheComment() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            val github = record("GitHub")
            assertEquals("11111111-2222-4333-8444-555555555555", github.uuid)
            assertEquals(
                mapOf(
                    RecordField.USERNAME to "anna-dev",
                    // A password keeps its spaces, as the editor keeps them.
                    RecordField.PASSWORD to "s3cret pass ",
                    RecordField.WEBSITE to "https://github.com/login",
                ),
                github.fields,
            )
            assertEquals(
                "personal account\n\nWebsite: https://gist.github.com\nTOTP: JBSWY3DPEHPK3PXP\nRecovery: abcd-efgh",
                github.comment,
            )
            assertEquals(1_709_287_200_000, github.created)
            assertEquals(1_749_976_245_000, github.modified)
        }

    @Test
    fun secureNote_isTheNotesText() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            assertEquals(mapOf(RecordField.TEXT to "admin / admin\nsecond line"), record("Router").fields)
            assertEquals("", record("Router").comment)
        }

    @Test
    fun card_takesItsNumberDigitsAndExpiry() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            assertEquals(
                mapOf(
                    RecordField.CARDHOLDER to "ANNA NOWAK",
                    RecordField.NUMBER to "4111111111111111",
                    RecordField.EXPIRY to "05/28",
                    RecordField.CVV to "123",
                ),
                record("PKO BP Visa").fields,
            )
        }

    @Test
    fun identity_becomesADocument() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            val passport = record("Passport")
            assertEquals(
                mapOf(
                    RecordField.FULL_NAME to "Anna Nowak",
                    RecordField.NUMBER to "EA1234567",
                    RecordField.EMAIL to "anna@example.com",
                    RecordField.PHONE to "+48 600 000 000",
                    RecordField.ADDRESS to "ul. Marszałkowska 1\n00-001 Warszawa\nPoland",
                ),
                passport.fields,
            )
            assertEquals("renew in 2030\n\nLicense number: DL-998\nCompany: Acme", passport.comment)
        }

    @Test
    fun sshKey_isANoteOfItsPrivateKey() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            val key = record("Server key")
            assertTrue(key.fields.getValue(RecordField.TEXT).startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
            assertEquals("Public key: ssh-ed25519 AAAA anna@laptop\nFingerprint: SHA256:abc", key.comment)
        }

    @Test
    fun folders_becomeTags_named_asTagsMayBe() =
        runTest {
            importer.import(file("plain.json"), password = null, now = NOW)

            assertEquals(listOf("Banki-PL", "Work-Projects"), merged.captured.tags.map { it.name })
            assertEquals("7e1d2c3b-4a59-4f6e-8d7c-6b5a4f3e2d1c", record("GitHub").tagUuid)
            assertNull(record("Router").tagUuid)
        }

    @Test
    fun passwordProtectedExport_opensWithItsPassword() =
        runTest {
            val export = file("password-protected-pbkdf2.json")
            assertTrue(importer.needsPassword(export))

            val result = importer.import(export, PASSWORD.toCharArray(), now = NOW)

            assertEquals(BitwardenImportResult(imported = 5, skipped = 1), result)
            assertEquals("anna-dev", record("GitHub").fields[RecordField.USERNAME])
        }

    @Test
    fun passwordProtectedExport_wrongPassword_importsNothing() =
        runTest {
            assertThrows<BadPaddingException> {
                importer.import(file("password-protected-pbkdf2.json"), "wrong".toCharArray(), now = NOW)
            }
            assertFalse(merged.isCaptured)
        }

    @Test
    fun argon2idExport_opensWithItsPassword() =
        runTest {
            val export = argon2idExport(file("plain.json").toString(Charsets.UTF_8), PASSWORD)

            val result = importer.import(export, PASSWORD.toCharArray(), now = NOW)

            assertEquals(5, result.imported)
        }

    @Test
    fun accountRestrictedExport_isRefused() =
        runTest {
            assertThrows<AccountRestrictedBitwardenExportException> { importer.needsPassword(file("account-restricted.json")) }
        }

    @Test
    fun otherFiles_areNotBitwardenExports() =
        runTest {
            assertThrows<NotABitwardenExportException> { importer.needsPassword("name,login,password\n".toByteArray()) }
            assertThrows<NotABitwardenExportException> { importer.needsPassword("""{"records": []}""".toByteArray()) }
        }

    @Test
    fun tagName_keepsWhatATagMayHold() {
        assertEquals("Work-Banks", tagName("Work / Banks"))
        assertEquals("Bankowość", tagName("Bankowość"))
        assertNull(tagName("!!!"))
        assertEquals(25, tagName("a".repeat(40))!!.length)
    }

    /**
     * An Argon2id export, made the way Bitwarden makes one: no tool outside this code makes Argon2id
     * here, so this only checks the settings and the salt's hashing are read as written.
     */
    private fun argon2idExport(
        json: String,
        password: String,
    ): ByteArray {
        val salt = "c2FsdHNhbHRzYWx0c2FsdA=="
        val saltHash = MessageDigest.getInstance("SHA-256").digest(salt.toByteArray())
        val master = Argon2id.derive(password.toCharArray(), saltHash, memoryKib = 16 * 1024, iterations = 2, parallelism = 1, length = 32)
        val encKey = hmac(master, "enc".toByteArray() + 1)
        val macKey = hmac(master, "mac".toByteArray() + 1)

        fun encString(data: ByteArray): String {
            val iv = ByteArray(16) { it.toByte() }
            val ciphertext =
                Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                    init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
                    doFinal(data)
                }
            val mac = hmac(macKey, iv + ciphertext)
            return "2." + listOf(iv, ciphertext, mac).joinToString("|") { Base64.toBase64String(it) }
        }
        return """
            {"encrypted": true, "passwordProtected": true, "salt": "$salt", "kdfType": 1,
             "kdfIterations": 2, "kdfMemory": 16, "kdfParallelism": 1,
             "encKeyValidation_DO_NOT_EDIT": "${encString("check".toByteArray())}",
             "data": "${encString(json.toByteArray())}"}
            """.trimIndent().toByteArray()
    }

    private fun hmac(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    private companion object {
        const val NOW = 1_800_000_000_000
        const val PASSWORD = "Zażółć-gęślą-2026"
    }
}
