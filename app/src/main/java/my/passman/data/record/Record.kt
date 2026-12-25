package my.passman.data.record

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import my.passman.data.tag.Tag
import java.util.UUID

@Serializable
@Entity(
    tableName = "records",
    foreignKeys = [
        ForeignKey(
            entity = Tag::class,
            parentColumns = ["uuid"],
            childColumns = ["tag_uuid"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index(value = ["tag_uuid"]), Index(value = ["uuid"], unique = true)],
)
data class Record(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** Identifies the record across devices and backups; [id] only means something on this device. */
    val uuid: String,
    val created: Long,
    val modified: Long,
    val type: RecordType = RecordType.LOGIN,
    val name: String,
    /** The values of the [type]'s fields by [RecordField] key; a blank field is left out. */
    val fields: Map<String, String> = emptyMap(),
    /** One line, shown under the record in the list. */
    val comment: String = "",
    /** The record's tag, by [Tag.uuid]. */
    @ColumnInfo(name = "tag_uuid")
    val tagUuid: String? = null,
) {
    fun field(key: String): String = fields[key].orEmpty()

    /** Whether [query] is in the name, the comment or a searchable field of the record. */
    fun matches(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return true
        return name.contains(needle, ignoreCase = true) ||
            comment.contains(needle, ignoreCase = true) ||
            type.fields.any { it.searchable && field(it.key).contains(needle, ignoreCase = true) }
    }

    companion object {
        fun newUuid(): String = UUID.randomUUID().toString()

        /** A [RecordType.LOGIN] record. */
        fun ofLogin(
            uuid: String,
            created: Long,
            modified: Long,
            name: String,
            login: String = "",
            secret: String = "",
            website: String = "",
            comment: String = "",
            tagUuid: String? = null,
            id: Long = 0,
        ) = Record(
            id = id,
            uuid = uuid,
            created = created,
            modified = modified,
            type = RecordType.LOGIN,
            name = name,
            fields =
                fieldsOf(
                    RecordField.USERNAME to login,
                    RecordField.PASSWORD to secret,
                    RecordField.WEBSITE to website,
                ),
            comment = comment,
            tagUuid = tagUuid,
        )

        /** Fields without the blank ones, which a record doesn't keep. */
        fun fieldsOf(vararg values: Pair<String, String>): Map<String, String> = values.filter { it.second.isNotEmpty() }.toMap()
    }
}

/** A login's username; empty for other types. */
val Record.login: String get() = if (type == RecordType.LOGIN) field(RecordField.USERNAME) else ""

/** A login's password; empty for other types. */
val Record.secret: String get() = if (type == RecordType.LOGIN) field(RecordField.PASSWORD) else ""

/** A login's site, as the user typed it, whose domain picks the record's icon; empty for other types. */
val Record.website: String get() = if (type == RecordType.LOGIN) field(RecordField.WEBSITE) else ""
