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
    NOTE(
        fields = listOf(FieldSpec(RecordField.TEXT, FieldKind.SECRET_TEXT, required = true)),
        copyField = RecordField.TEXT,
    ),
    CARD(
        fields =
            listOf(
                FieldSpec(RecordField.CARDHOLDER, FieldKind.TEXT, searchable = true),
                FieldSpec(RecordField.NUMBER, FieldKind.CARD_NUMBER, required = true),
                FieldSpec(RecordField.EXPIRY, FieldKind.EXPIRY),
                FieldSpec(RecordField.CVV, FieldKind.PIN),
                FieldSpec(RecordField.PIN, FieldKind.PIN),
            ),
        copyField = RecordField.NUMBER,
    ),
    BANK_ACCOUNT(
        fields =
            listOf(
                FieldSpec(RecordField.ACCOUNT_HOLDER, FieldKind.TEXT, searchable = true),
                FieldSpec(RecordField.IBAN, FieldKind.IBAN, required = true, searchable = true),
                FieldSpec(RecordField.SWIFT, FieldKind.TEXT, searchable = true),
            ),
        copyField = RecordField.IBAN,
    ),

    /**
     * A person's document (passport, ID card, driving licence...), one record each, with its holder's
     * details. Only the holder's name is required, so it can also keep someone's contact details.
     */
    DOCUMENT(
        fields =
            listOf(
                FieldSpec(RecordField.FULL_NAME, FieldKind.TEXT, required = true, searchable = true),
                FieldSpec(RecordField.NUMBER, FieldKind.TEXT),
                FieldSpec(RecordField.ISSUED_BY, FieldKind.MULTILINE, searchable = true),
                FieldSpec(RecordField.ISSUE_DATE, FieldKind.DATE),
                FieldSpec(RecordField.EXPIRY_DATE, FieldKind.DATE),
                FieldSpec(RecordField.BIRTH_DATE, FieldKind.DATE),
                FieldSpec(RecordField.EMAIL, FieldKind.EMAIL, searchable = true),
                FieldSpec(RecordField.PHONE, FieldKind.PHONE, searchable = true),
                FieldSpec(RecordField.ADDRESS, FieldKind.MULTILINE, searchable = true),
            ),
        copyField = RecordField.NUMBER,
    ),

    /** A network without a password is open, so only its name is required. */
    WIFI(
        fields =
            listOf(
                FieldSpec(RecordField.SSID, FieldKind.TEXT, required = true, searchable = true),
                FieldSpec(RecordField.PASSWORD, FieldKind.PASSWORD),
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
    val multiline: Boolean = false,
) {
    TEXT,
    MULTILINE(multiline = true),
    PASSWORD(concealed = true),

    /** A secure note's text: several lines, hidden until revealed. */
    SECRET_TEXT(concealed = true, multiline = true),
    URL,
    EMAIL,
    PHONE,

    /** Digits only, hidden until revealed. */
    CARD_NUMBER(concealed = true),

    /** MM/YY. */
    EXPIRY,

    /** A short code (CVV, PIN): digits only, hidden until revealed. */
    PIN(concealed = true),

    /** DD.MM.YYYY. */
    DATE,

    /** An account number, IBAN or domestic: letters and digits, kept without spaces so it copies clean. */
    IBAN,
}

/** Keys of [Record.fields]. They are stored in the vault and in backups: don't rename them. */
object RecordField {
    const val USERNAME = "username"
    const val PASSWORD = "password"
    const val WEBSITE = "website"
    const val TEXT = "text"
    const val CARDHOLDER = "cardholder"
    const val NUMBER = "number"
    const val EXPIRY = "expiry"
    const val CVV = "cvv"
    const val PIN = "pin"
    const val FULL_NAME = "fullName"
    const val BIRTH_DATE = "birthDate"
    const val EMAIL = "email"
    const val PHONE = "phone"
    const val ADDRESS = "address"
    const val ISSUED_BY = "issuedBy"
    const val ISSUE_DATE = "issueDate"
    const val EXPIRY_DATE = "expiryDate"
    const val ACCOUNT_HOLDER = "accountHolder"
    const val IBAN = "iban"
    const val SWIFT = "swift"
    const val SSID = "ssid"
}

/**
 * [input] as the field keeps it: one line unless [FieldKind.multiline], digits only for card
 * numbers and codes, and dates and expiry formatted as they are typed.
 */
fun FieldKind.normalize(input: String): String =
    when (this) {
        FieldKind.CARD_NUMBER -> input.digits(CARD_NUMBER_DIGITS)
        FieldKind.PIN -> input.digits(PIN_DIGITS)
        FieldKind.EXPIRY -> input.digits(EXPIRY_DIGITS).grouped(2)
        FieldKind.DATE -> input.digits(DATE_DIGITS).grouped(2, 2)
        FieldKind.IBAN -> input.filter(Char::isLetterOrDigit).uppercase().take(IBAN_CHARS)
        else -> if (multiline) input else input.replace("\n", "")
    }

private fun String.digits(max: Int) = filter(Char::isDigit).take(max)

/** "MM/YY" from "MMYY", "DD.MM.YYYY" from "DDMMYYYY": a separator after each of [groups], as far as typed. */
private fun String.grouped(vararg groups: Int): String {
    val separator = if (groups.size == 1) '/' else '.'
    val builder = StringBuilder()
    var start = 0
    for (size in groups) {
        if (length <= start + size) break
        builder.append(substring(start, start + size)).append(separator)
        start += size
    }
    return builder.append(substring(start)).toString()
}

private const val CARD_NUMBER_DIGITS = 19
private const val PIN_DIGITS = 8
private const val EXPIRY_DIGITS = 4
private const val DATE_DIGITS = 8
private const val IBAN_CHARS = 34
