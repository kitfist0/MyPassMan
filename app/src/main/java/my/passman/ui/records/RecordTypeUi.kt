package my.passman.ui.records

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import my.passman.R
import my.passman.data.FieldKind
import my.passman.data.Record
import my.passman.data.RecordField
import my.passman.data.RecordType
import my.passman.data.WifiSecurity

/** How record types and their fields are named and shown. */
object RecordTypeUi {
    @StringRes
    fun label(type: RecordType): Int =
        when (type) {
            RecordType.LOGIN -> R.string.record_type_login
            RecordType.NOTE -> R.string.record_type_note
            RecordType.CARD -> R.string.record_type_card
            RecordType.BANK_ACCOUNT -> R.string.record_type_bank_account
            RecordType.DOCUMENT -> R.string.record_type_document
            RecordType.WIFI -> R.string.record_type_wifi
        }

    /** A heading over the records of [type] in the list. */
    @StringRes
    fun groupLabel(type: RecordType): Int =
        when (type) {
            RecordType.LOGIN -> R.string.record_group_logins
            RecordType.NOTE -> R.string.record_group_notes
            RecordType.CARD -> R.string.record_group_cards
            RecordType.BANK_ACCOUNT -> R.string.record_group_bank_accounts
            RecordType.DOCUMENT -> R.string.record_group_documents
            RecordType.WIFI -> R.string.record_group_wifi
        }

    @StringRes
    fun newTitle(type: RecordType): Int =
        when (type) {
            RecordType.LOGIN -> R.string.new_record_login
            RecordType.NOTE -> R.string.new_record_note
            RecordType.CARD -> R.string.new_record_card
            RecordType.BANK_ACCOUNT -> R.string.new_record_bank_account
            RecordType.DOCUMENT -> R.string.new_record_document
            RecordType.WIFI -> R.string.new_record_wifi
        }

    fun icon(type: RecordType): ImageVector =
        when (type) {
            RecordType.LOGIN -> Icons.Outlined.Key
            RecordType.NOTE -> Icons.AutoMirrored.Outlined.TextSnippet
            RecordType.CARD -> Icons.Outlined.CreditCard
            RecordType.BANK_ACCOUNT -> Icons.Outlined.AccountBalance
            RecordType.DOCUMENT -> Icons.Outlined.Badge
            RecordType.WIFI -> Icons.Outlined.Wifi
        }

    /** A field's label; the same key can read differently by type (a card's number is not a document's). */
    @StringRes
    fun fieldLabel(
        type: RecordType,
        key: String,
    ): Int =
        when (key) {
            RecordField.USERNAME -> R.string.label_login
            RecordField.PASSWORD -> R.string.label_secret
            RecordField.WEBSITE -> R.string.label_website
            RecordField.TEXT -> R.string.label_note_text
            RecordField.CARDHOLDER -> R.string.label_cardholder
            RecordField.NUMBER -> if (type == RecordType.CARD) R.string.label_card_number else R.string.label_document_number
            RecordField.EXPIRY -> R.string.label_card_expiry
            RecordField.CVV -> R.string.label_cvv
            RecordField.PIN -> R.string.label_pin
            RecordField.FULL_NAME -> R.string.label_full_name
            RecordField.BIRTH_DATE -> R.string.label_birth_date
            RecordField.EMAIL -> R.string.label_email
            RecordField.PHONE -> R.string.label_phone
            RecordField.ADDRESS -> R.string.label_address
            RecordField.ISSUED_BY -> R.string.label_issued_by
            RecordField.ISSUE_DATE -> R.string.label_issue_date
            RecordField.EXPIRY_DATE -> R.string.label_valid_until
            RecordField.ACCOUNT_HOLDER -> R.string.label_account_holder
            RecordField.IBAN -> R.string.label_iban
            RecordField.SWIFT -> R.string.label_swift
            RecordField.SSID -> R.string.label_ssid
            RecordField.SECURITY -> R.string.label_wifi_security
            RecordField.HIDDEN -> R.string.label_wifi_hidden
            else -> error("No label for field $key")
        }

    /** A Wi-Fi security as the list of them names it. */
    @StringRes
    fun securityLabel(security: WifiSecurity): Int =
        when (security) {
            WifiSecurity.WPA -> R.string.wifi_security_wpa
            WifiSecurity.WPA3 -> R.string.wifi_security_wpa3
            WifiSecurity.WEP -> R.string.wifi_security_wep
        }

    /** What the empty field shows how to type, if anything. */
    @StringRes
    fun placeholder(kind: FieldKind): Int? =
        when (kind) {
            FieldKind.EXPIRY -> R.string.placeholder_expiry
            else -> null
        }

    /** One line of a record's card in the list: the field it shows, and its text there. */
    data class SummaryLine(
        val key: String,
        val text: String,
        /** Shown hidden: as stars, or a number by its last digits. */
        val masked: Boolean = false,
    )

    /**
     * What a record's card shows under its name: up to two lines, the first in plain text, the
     * second hidden (a password as stars, a number by its last digits) unless it is harmless.
     */
    fun summary(record: Record): List<SummaryLine> {
        fun plain(key: String) = record.field(key).takeIf { it.isNotBlank() }?.let { SummaryLine(key, it.lineSequence().first()) }

        fun stars(key: String) =
            record
                .field(key)
                .takeIf {
                    it.isNotEmpty()
                }?.let { SummaryLine(key, "*".repeat(minOf(it.length, MAX_STARS)), masked = true) }

        fun lastDigits(key: String) =
            record.field(key).takeIf { it.isNotEmpty() }?.let { SummaryLine(key, "**** " + it.takeLast(VISIBLE_DIGITS), masked = true) }

        return when (record.type) {
            RecordType.LOGIN -> listOfNotNull(plain(RecordField.USERNAME), stars(RecordField.PASSWORD))
            RecordType.NOTE -> listOfNotNull(stars(RecordField.TEXT))
            RecordType.CARD -> listOfNotNull(plain(RecordField.CARDHOLDER), lastDigits(RecordField.NUMBER))
            RecordType.BANK_ACCOUNT -> listOfNotNull(plain(RecordField.ACCOUNT_HOLDER), lastDigits(RecordField.IBAN))
            RecordType.DOCUMENT ->
                listOfNotNull(
                    plain(RecordField.FULL_NAME),
                    lastDigits(RecordField.NUMBER) ?: plain(RecordField.EMAIL) ?: plain(RecordField.PHONE),
                )
            RecordType.WIFI -> listOfNotNull(plain(RecordField.SSID), stars(RecordField.PASSWORD))
        }
    }

    private const val MAX_STARS = 24
    private const val VISIBLE_DIGITS = 4
}
