package my.passman.data.csv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.passman.data.backup.BackupManager
import my.passman.data.backup.BackupManager.BackupPayload
import my.passman.data.backup.importedComment
import my.passman.data.backup.importedFields
import my.passman.data.backup.tagName
import my.passman.data.record.Record
import my.passman.data.record.RecordField
import my.passman.data.record.RecordType
import my.passman.data.tag.Tag
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The file is no password export: it has no password column, or no header at all. */
class NotAPasswordCsvException : IllegalArgumentException("No password column in the CSV file")

/** What an import added, what the vault already had, and the rows of types this app has no record for. */
data class CsvImportResult(
    val added: Int,
    val existing: Int,
    val skipped: Int,
)

/**
 * Brings a CSV export of passwords into the vault: Google Password Manager's and the browsers'
 * (Chrome, Edge, Firefox, Safari), Apple Passwords', and those of LastPass, NordPass, Bitwarden,
 * KeePassXC, Proton Pass and Dashlane. Columns are found by their header, whatever their order.
 *
 * A CSV row has no id, so each record's uuid is made from its content: importing the same file
 * again finds its records already there and adds nothing ([BackupManager.addMissing]), and a record
 * edited since is left as it is.
 */
@Singleton
class CsvImporter @Inject constructor(
    private val backupManager: BackupManager,
) {
    /** @throws NotAPasswordCsvException */
    suspend fun import(
        file: ByteArray,
        now: Long = System.currentTimeMillis(),
    ): CsvImportResult {
        val conversion = withContext(Dispatchers.Default) { convert(file.toString(Charsets.UTF_8), now) }
        val added = backupManager.addMissing(conversion.payload)
        return CsvImportResult(
            added = added,
            existing = conversion.payload.records.size - added,
            skipped = conversion.skipped,
        )
    }
}

internal data class CsvConversion(
    val payload: BackupPayload,
    val skipped: Int,
)

internal fun convert(
    text: String,
    now: Long,
): CsvConversion {
    val rows = CsvReader.read(text)
    val header = rows.firstOrNull() ?: throw NotAPasswordCsvException()
    val columns = Columns(header)
    if (columns.index(Column.PASSWORD) == null) throw NotAPasswordCsvException()
    val tags = mutableMapOf<String, Tag>()
    var skipped = 0
    val records =
        rows
            .drop(1)
            .mapNotNull { cells ->
                val row = Row(columns, cells)
                val tag =
                    row.tagName()?.let { name ->
                        val key = name.lowercase()
                        tags.getOrPut(key) { Tag(uuid = uuidOf("tag", key), name = name) }
                    }
                when (row.type()) {
                    null -> {
                        skipped++
                        null
                    }
                    RecordType.NOTE -> row.toNote(now, tag)
                    else -> row.toLogin(now, tag)
                }
            }.distinctBy { it.uuid }
    return CsvConversion(BackupPayload(records = records, tags = tags.values.toList()), skipped)
}

/** What a column holds, and the headers it goes by, lowercased and without spaces or punctuation. */
private enum class Column(
    vararg val headers: String,
) {
    NAME("name", "title", "itemname"),
    URL("url", "loginuri", "website", "uri", "loginurl"),
    USERNAME("username", "loginusername", "login", "user"),
    EMAIL("email"),
    PASSWORD("password", "loginpassword"),
    NOTES("note", "notes", "extra", "comment", "comments"),
    TOTP("totp", "logintotp", "otpauth", "otpsecret", "otp"),
    FOLDER("folder", "grouping", "group"),
    TYPE("type"),
    CREATED("timecreated", "created", "createtime", "creationdate"),
    MODIFIED("timepasswordchanged", "lastmodified", "modified", "modifytime", "revisiondate"),
}

/** Columns that only say something about the app the file came from, not about the record. */
private val IGNORED = setOf("httprealm", "formactionorigin", "guid", "timelastused", "fav", "favorite", "reprompt", "icon", "vault")

private fun headerKey(header: String): String = header.lowercase().filter(Char::isLetterOrDigit)

private class Columns(
    header: List<String>,
) {
    val names: List<String> = header.map(String::trim)
    private val keys = names.map(::headerKey)
    private val known = Column.entries.associateWith { column -> keys.indexOfFirst { it in column.headers }.takeIf { it >= 0 } }

    fun index(column: Column): Int? = known[column]

    /** The columns no [Column] reads and none is [IGNORED]: kept in the comment. */
    val others: List<Int> = keys.indices.filter { i -> keys[i].isNotEmpty() && keys[i] !in IGNORED && i !in known.values }
}

private class Row(
    private val columns: Columns,
    private val cells: List<String>,
) {
    operator fun get(column: Column): String =
        columns
            .index(column)
            ?.let(cells::getOrNull)
            ?.trim()
            .orEmpty()

    /** The password as it was typed: spaces at its ends are part of it. */
    private val password: String get() = columns.index(Column.PASSWORD)?.let(cells::getOrNull).orEmpty()

    /** [RecordType.LOGIN], [RecordType.NOTE], or null for a type this app has no record for (a card, say). */
    fun type(): RecordType? {
        // LastPass marks a secure note by its URL.
        if (this[Column.URL] == "http://sn") return RecordType.NOTE
        return when (headerKey(this[Column.TYPE])) {
            "", "login", "password", "website" -> RecordType.LOGIN
            "note", "notes", "securenote" -> RecordType.NOTE
            else -> null
        }
    }

    fun tagName(): String? {
        // KeePassXC puts every group under "Root".
        val folder = this[Column.FOLDER].removePrefix("Root/").takeUnless { it == "Root" }.orEmpty()
        return folder.takeIf(String::isNotBlank)?.let(::tagName)
    }

    fun toLogin(
        now: Long,
        tag: Tag?,
    ): Record? {
        val url = this[Column.URL]
        var username = this[Column.USERNAME]
        val email = this[Column.EMAIL]
        val extras = mutableListOf<Pair<String, String?>>()
        if (username.isEmpty()) {
            username = email
        } else if (email != username) {
            extras += "Email" to email
        }
        extras += "TOTP" to this[Column.TOTP]
        extras += others()
        val notes = this[Column.NOTES]
        if (listOf(this[Column.NAME], url, username, password, notes).all(String::isBlank)) return null
        val name = this[Column.NAME].ifEmpty { hostOf(url) ?: username.ifEmpty { DEFAULT_NAME } }
        return record(
            type = RecordType.LOGIN,
            name = name,
            values = mapOf(RecordField.USERNAME to username, RecordField.PASSWORD to password, RecordField.WEBSITE to url),
            comment = importedComment(notes, extras),
            now = now,
            tag = tag,
        )
    }

    fun toNote(
        now: Long,
        tag: Tag?,
    ): Record? {
        val text = this[Column.NOTES]
        if (text.isEmpty() && this[Column.NAME].isEmpty()) return null
        return record(
            type = RecordType.NOTE,
            name = this[Column.NAME].ifEmpty { DEFAULT_NAME },
            values = mapOf(RecordField.TEXT to text),
            comment = importedComment(null, others()),
            now = now,
            tag = tag,
        )
    }

    private fun others(): List<Pair<String, String?>> = columns.others.map { columns.names[it] to cells.getOrNull(it)?.trim() }

    private fun record(
        type: RecordType,
        name: String,
        values: Map<String, String?>,
        comment: String,
        now: Long,
        tag: Tag?,
    ): Record {
        val fields = importedFields(type, values)
        val created = time(this[Column.CREATED])
        val modified = time(this[Column.MODIFIED])
        return Record(
            uuid = uuidOf(type.name, name, fields.toSortedMap().toString(), comment),
            created = created ?: modified ?: now,
            modified = modified ?: created ?: now,
            type = type,
            name = name,
            fields = fields,
            comment = comment,
            tagUuid = tag?.uuid,
        )
    }
}

/** A uuid that stands for [parts]: the same content gives the same uuid in every import. */
private fun uuidOf(vararg parts: String): String {
    val content = (listOf("csv") + parts).joinToString(SEPARATOR)
    return UUID.nameUUIDFromBytes(content.toByteArray()).toString()
}

/** "https://www.example.com/login" → "example.com"; an Android app's "android://…@com.example/" → "com.example". */
internal fun hostOf(url: String): String? =
    url
        .substringAfter("://")
        .substringBefore('/')
        .substringAfter('@')
        .substringBefore(':')
        .removePrefix("www.")
        .takeIf(String::isNotBlank)

/** A time as exports write it: Unix seconds or milliseconds, or ISO 8601 ("2024-01-31T12:34:56Z"). */
internal fun time(text: String): Long? {
    if (text.isEmpty()) return null
    text.toLongOrNull()?.let { return if (it >= MILLIS_FROM) it else it * MILLIS_PER_SECOND }
    if (text.length < DATE_CHARS) return null
    val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return try {
        format.parse(text.take(DATE_CHARS).replace('T', ' '))?.time
    } catch (_: ParseException) {
        null
    }
}

private const val DEFAULT_NAME = "CSV"

/** Between the parts a uuid is made of: no text holds it, so no two contents run together alike. */
private const val SEPARATOR = "\u0000"

/** "2024-01-31T12:34:56". */
private const val DATE_CHARS = 19

/** Numbers this big are milliseconds: in seconds they would be past the year 33000. */
private const val MILLIS_FROM = 1_000_000_000_000L
private const val MILLIS_PER_SECOND = 1000L
