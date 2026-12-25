package my.passman.data.bitwarden

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import my.passman.data.backup.BackupManager
import javax.inject.Inject
import javax.inject.Singleton

/** The file is not a Bitwarden JSON export (a CSV, say, or something else entirely). */
class NotABitwardenExportException(
    cause: Throwable? = null,
) : IllegalArgumentException("Not a Bitwarden JSON export", cause)

/**
 * An export encrypted with the Bitwarden account's own key ("account restricted"): only Bitwarden,
 * signed in to that account, can open it.
 */
class AccountRestrictedBitwardenExportException : IllegalArgumentException("Account-restricted Bitwarden export")

/** What an import brought in, and how many items it left out for having no record type here. */
data class BitwardenImportResult(
    val imported: Int,
    val skipped: Int,
)

/** Brings a Bitwarden JSON export into the vault, merged as a backup is (see [BackupManager.mergeVault]). */
@Singleton
class BitwardenImporter @Inject constructor(
    private val backupManager: BackupManager,
) {
    /**
     * Whether [file] is protected by a file password, which [import] then needs.
     * @throws NotABitwardenExportException, AccountRestrictedBitwardenExportException
     */
    suspend fun needsPassword(file: ByteArray): Boolean = withContext(Dispatchers.Default) { header(file).passwordProtected }

    /**
     * Merges the export into the vault: [password] opens a password-protected one, and is ignored
     * for another.
     * @throws javax.crypto.BadPaddingException if [password] is not the file's.
     */
    suspend fun import(
        file: ByteArray,
        password: CharArray?,
        now: Long = System.currentTimeMillis(),
    ): BitwardenImportResult {
        val conversion =
            withContext(Dispatchers.Default) {
                val header = header(file)
                val json =
                    if (header.passwordProtected) {
                        BitwardenCrypto.decrypt(header, requireNotNull(password) { "The export needs its file password" })
                    } else {
                        file.toString(Charsets.UTF_8)
                    }
                parse(json).toPayload(now)
            }
        backupManager.mergeVault(conversion.payload)
        return BitwardenImportResult(imported = conversion.payload.records.size, skipped = conversion.skipped)
    }

    private fun header(file: ByteArray): BitwardenHeader {
        val header =
            try {
                BitwardenJson.decodeFromString(BitwardenHeader.serializer(), file.toString(Charsets.UTF_8))
            } catch (e: SerializationException) {
                throw NotABitwardenExportException(e)
            } catch (e: IllegalArgumentException) {
                throw NotABitwardenExportException(e)
            }
        return when {
            header.passwordProtected -> header
            header.encrypted -> throw AccountRestrictedBitwardenExportException()
            header.items == null -> throw NotABitwardenExportException()
            else -> header
        }
    }

    private fun parse(json: String): BitwardenVault =
        try {
            BitwardenJson.decodeFromString(BitwardenVault.serializer(), json)
        } catch (e: SerializationException) {
            throw NotABitwardenExportException(e)
        } catch (e: IllegalArgumentException) {
            throw NotABitwardenExportException(e)
        }
}
