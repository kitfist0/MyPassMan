package my.passman.data.bitwarden

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import my.passman.data.backup.BackupManager.BackupPayload
import my.passman.data.record.Record
import my.passman.data.record.RecordField
import my.passman.data.record.RecordType
import my.passman.data.record.normalize
import my.passman.data.tag.Tag
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

// What a Bitwarden JSON export holds, as far as this app reads it. Unknown keys are ignored: the
// format grows (passkeys, collections...) and what is not read here is simply not brought over.

internal val BitwardenJson =
    Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

/** The top of the file: whether it is encrypted, and how. */
@Serializable
internal data class BitwardenHeader(
    val encrypted: Boolean = false,
    val passwordProtected: Boolean = false,
    val salt: String? = null,
    val kdfType: Int = 0,
    val kdfIterations: Int = 0,
    val kdfMemory: Int? = null,
    val kdfParallelism: Int? = null,
    @SerialName("encKeyValidation_DO_NOT_EDIT") val encKeyValidation: String? = null,
    val data: String? = null,
    val items: List<BitwardenItem>? = null,
)

@Serializable
internal data class BitwardenVault(
    val folders: List<BitwardenFolder> = emptyList(),
    val items: List<BitwardenItem> = emptyList(),
)

@Serializable
internal data class BitwardenFolder(
    val id: String,
    val name: String,
)

@Serializable
internal data class BitwardenItem(
    val id: String? = null,
    val folderId: String? = null,
    val type: Int,
    val name: String? = null,
    val notes: String? = null,
    val fields: List<BitwardenField>? = null,
    val login: BitwardenLogin? = null,
    val card: BitwardenCard? = null,
    val identity: BitwardenIdentity? = null,
    val sshKey: BitwardenSshKey? = null,
    val creationDate: String? = null,
    val revisionDate: String? = null,
)

@Serializable
internal data class BitwardenField(
    val name: String? = null,
    val value: String? = null,
    val type: Int = 0,
)

@Serializable
internal data class BitwardenLogin(
    val username: String? = null,
    val password: String? = null,
    val totp: String? = null,
    val uris: List<BitwardenUri>? = null,
)

@Serializable
internal data class BitwardenUri(
    val uri: String? = null,
)

@Serializable
internal data class BitwardenCard(
    val cardholderName: String? = null,
    val number: String? = null,
    val expMonth: String? = null,
    val expYear: String? = null,
    val code: String? = null,
)

@Serializable
internal data class BitwardenIdentity(
    val title: String? = null,
    val firstName: String? = null,
    val middleName: String? = null,
    val lastName: String? = null,
    val address1: String? = null,
    val address2: String? = null,
    val address3: String? = null,
    val city: String? = null,
    val state: String? = null,
    val postalCode: String? = null,
    val country: String? = null,
    val company: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val ssn: String? = null,
    val username: String? = null,
    val passportNumber: String? = null,
    val licenseNumber: String? = null,
)

@Serializable
internal data class BitwardenSshKey(
    val privateKey: String? = null,
    val publicKey: String? = null,
    val keyFingerprint: String? = null,
)

/** What came of a Bitwarden vault: the records and tags it makes, and how many items had no type here. */
internal data class BitwardenConversion(
    val payload: BackupPayload,
    val skipped: Int,
)

/**
 * The vault as this app's records. Bitwarden's own ids (UUIDs) are kept as the records' and tags'
 * uuids, so importing the same export again updates what the first import made instead of adding
 * it twice. Folders become tags; what a type has no field for goes into the comment, so nothing
 * the user typed is lost.
 */
internal fun BitwardenVault.toPayload(now: Long): BitwardenConversion {
    val tags = folders.mapNotNull { folder -> tagName(folder.name)?.let { Tag(uuid = folder.id, name = it) } }
    val tagUuids = tags.map { it.uuid }.toSet()
    var skipped = 0
    val records =
        items.mapNotNull { item ->
            item.toRecord(now, tagUuid = item.folderId?.takeIf { it in tagUuids }).also { if (it == null) skipped++ }
        }
    return BitwardenConversion(BackupPayload(records = records, tags = tags), skipped)
}

private fun BitwardenItem.toRecord(
    now: Long,
    tagUuid: String?,
): Record? {
    val extras = mutableListOf<Pair<String, String?>>()
    val (recordType, values) =
        when (type) {
            LOGIN -> {
                val uris = login?.uris.orEmpty().mapNotNull { it.uri?.takeIf(String::isNotBlank) }
                uris.drop(1).forEach { extras += "Website" to it }
                extras += "TOTP" to login?.totp
                RecordType.LOGIN to
                    mapOf(
                        RecordField.USERNAME to login?.username,
                        RecordField.PASSWORD to login?.password,
                        RecordField.WEBSITE to uris.firstOrNull(),
                    )
            }
            SECURE_NOTE -> RecordType.NOTE to mapOf(RecordField.TEXT to notes)
            CARD -> RecordType.CARD to card.fields()
            IDENTITY -> RecordType.DOCUMENT to identity.fields(extras)
            SSH_KEY -> {
                extras += "Public key" to sshKey?.publicKey
                extras += "Fingerprint" to sshKey?.keyFingerprint
                RecordType.NOTE to mapOf(RecordField.TEXT to sshKey?.privateKey)
            }
            else -> return null
        }
    fields.orEmpty().filter { it.type != LINKED_FIELD }.forEach { extras += it.name.orEmpty() to it.value }
    return Record(
        uuid = id?.takeIf(::isUuid) ?: Record.newUuid(),
        created = date(creationDate) ?: now,
        modified = date(revisionDate) ?: now,
        type = recordType,
        name = name?.trim().orEmpty().ifEmpty { "Bitwarden" },
        fields = fieldsOf(recordType, values),
        // A secure note's notes are its text; any other item's notes are its comment.
        comment = comment(notes.takeIf { type != SECURE_NOTE }, extras),
        tagUuid = tagUuid,
    )
}

private fun BitwardenCard?.fields(): Map<String, String?> {
    val month =
        this
            ?.expMonth
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it in 1..12 }
    val year =
        this
            ?.expYear
            ?.filter(Char::isDigit)
            ?.takeIf { it.length == 2 || it.length == 4 }
            ?.takeLast(2)
    return mapOf(
        RecordField.CARDHOLDER to this?.cardholderName,
        RecordField.NUMBER to this?.number,
        RecordField.EXPIRY to if (month != null && year != null) "%02d%s".format(Locale.US, month, year) else null,
        RecordField.CVV to this?.code,
    )
}

/** A person's details; of their numbers, the first one is the document's, the rest go to [extras]. */
private fun BitwardenIdentity?.fields(extras: MutableList<Pair<String, String?>>): Map<String, String?> {
    val numbers =
        listOf("Passport number" to this?.passportNumber, "License number" to this?.licenseNumber, "SSN" to this?.ssn)
            .filter { !it.second.isNullOrBlank() }
    numbers.drop(1).forEach { extras += it }
    extras += "Company" to this?.company
    extras += "Username" to this?.username
    val cityLine = listOf(this?.postalCode, this?.city, this?.state).filterNot { it.isNullOrBlank() }.joinToString(" ")
    return mapOf(
        RecordField.FULL_NAME to
            listOf(this?.firstName, this?.middleName, this?.lastName)
                .filterNot { it.isNullOrBlank() }
                .joinToString(" "),
        RecordField.NUMBER to numbers.firstOrNull()?.second,
        RecordField.EMAIL to this?.email,
        RecordField.PHONE to this?.phone,
        RecordField.ADDRESS to
            listOf(this?.address1, this?.address2, this?.address3, cityLine, this?.country)
                .filterNot { it.isNullOrBlank() }
                .joinToString("\n"),
    )
}

/** The type's own fields, kept as the editor would keep them: normalized, blank ones left out. */
private fun fieldsOf(
    type: RecordType,
    values: Map<String, String?>,
): Map<String, String> =
    type.fields
        .mapNotNull { spec ->
            val raw = values[spec.key] ?: return@mapNotNull null
            val value = if (spec.kind.concealed) raw else raw.trim()
            spec.key to spec.kind.normalize(value)
        }.filter { it.second.isNotBlank() }
        .toMap()

/** The item's notes, then what it had no field for here, one "name: value" a line. */
private fun comment(
    notes: String?,
    extras: List<Pair<String, String?>>,
): String {
    val lines = extras.filter { !it.second.isNullOrBlank() }.map { (name, value) -> if (name.isBlank()) value!! else "$name: $value" }
    return listOfNotNull(notes?.trim()?.takeIf(String::isNotEmpty), lines.takeIf { it.isNotEmpty() }?.joinToString("\n"))
        .joinToString("\n\n")
}

/** A folder's name as a tag's: letters, digits, dots and hyphens ("Work/Banks" → "Work-Banks"), or none. */
internal fun tagName(folder: String): String? =
    folder
        .map { if (it.isLetterOrDigit() || it == '.' || it == '-') it else '-' }
        .joinToString("")
        .replace(Regex("-{2,}"), "-")
        .trim('-')
        .take(Tag.MAX_NAME_LENGTH)
        .trimEnd('-')
        .takeIf(Tag::isValidName)

private fun isUuid(text: String): Boolean = runCatching { UUID.fromString(text) }.isSuccess && text.length == UUID_LENGTH

/** Bitwarden's "2024-01-31T12:34:56.789Z", to the second. */
private fun date(text: String?): Long? {
    if (text == null || text.length < DATE_CHARS) return null
    val format = SimpleDateFormat(ISO_SECONDS, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return try {
        format.parse(text.take(DATE_CHARS))?.time
    } catch (_: ParseException) {
        null
    }
}

// Bitwarden's item types; the rest (passkeys only, say) have no record type here.
private const val LOGIN = 1
private const val SECURE_NOTE = 2
private const val CARD = 3
private const val IDENTITY = 4
private const val SSH_KEY = 5

/** A custom field that only points at another field of the item: nothing of its own to keep. */
private const val LINKED_FIELD = 3

private const val UUID_LENGTH = 36
private const val ISO_SECONDS = "yyyy-MM-dd'T'HH:mm:ss"

/** "2024-01-31T12:34:56": what [ISO_SECONDS] reads. */
private const val DATE_CHARS = 19
