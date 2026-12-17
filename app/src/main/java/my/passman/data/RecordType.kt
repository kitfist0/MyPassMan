package my.passman.data

/**
 * What a record holds. Each type has its own [fields]; what they are called on screen is up to
 * the UI. A record keeps only the fields it has values for, in [Record.fields].
 */
enum class RecordType(
    val fields: List<FieldSpec>,
    /** What a long press on the record copies, if anything. */
    val copyField: String?,
) {
    LOGIN(
        fields =
            listOf(
                FieldSpec(RecordField.USERNAME, FieldKind.TEXT, searchable = true),
                FieldSpec(RecordField.PASSWORD, FieldKind.PASSWORD, required = true),
                FieldSpec(RecordField.WEBSITE, FieldKind.URL, searchable = true),
            ),
        copyField = RecordField.PASSWORD,
    ),
}

/** One field of a [RecordType]: its [key] in [Record.fields] and how it is entered and shown. */
data class FieldSpec(
    val key: String,
    val kind: FieldKind,
    /** A record of the type can't be saved with this field blank. */
    val required: Boolean = false,
    /** Search looks into it. Hidden fields never are, so a search can't probe a password. */
    val searchable: Boolean = false,
)

enum class FieldKind(
    /** Hidden until revealed, and copied as sensitive. */
    val concealed: Boolean = false,
) {
    TEXT,
    PASSWORD(concealed = true),
    URL,
}

/** Keys of [Record.fields]. They are stored in the vault and in backups: don't rename them. */
object RecordField {
    const val USERNAME = "username"
    const val PASSWORD = "password"
    const val WEBSITE = "website"
}

/** [input] as the field keeps it: on one line. */
fun FieldKind.normalize(input: String): String = input.replace("\n", "")
