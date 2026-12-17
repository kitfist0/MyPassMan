package my.passman.ui.records

import androidx.annotation.StringRes
import my.passman.R
import my.passman.data.Record
import my.passman.data.RecordField
import my.passman.data.RecordType

/** How record types and their fields are named and shown. */
object RecordTypeUi {
    /** A field's label. */
    @StringRes
    fun fieldLabel(
        type: RecordType,
        key: String,
    ): Int =
        when (key) {
            RecordField.USERNAME -> R.string.label_login
            RecordField.PASSWORD -> R.string.label_secret
            RecordField.WEBSITE -> R.string.label_website
            else -> error("No label for field $key")
        }

    /** One line of a record's card in the list: the field it shows, and its text there. */
    data class SummaryLine(
        val key: String,
        val text: String,
        /** Shown hidden, as stars. */
        val masked: Boolean = false,
    )

    /** What a record's card shows under its name: the login in plain text, the password as stars. */
    fun summary(record: Record): List<SummaryLine> {
        fun plain(key: String) = record.field(key).takeIf { it.isNotBlank() }?.let { SummaryLine(key, it.lineSequence().first()) }

        fun stars(key: String) =
            record
                .field(key)
                .takeIf {
                    it.isNotEmpty()
                }?.let { SummaryLine(key, "*".repeat(minOf(it.length, MAX_STARS)), masked = true) }

        return when (record.type) {
            RecordType.LOGIN -> listOfNotNull(plain(RecordField.USERNAME), stars(RecordField.PASSWORD))
        }
    }

    private const val MAX_STARS = 24
}
