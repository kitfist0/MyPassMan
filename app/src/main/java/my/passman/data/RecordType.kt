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
                FieldSpec(RecordField.SECURITY, FieldKind.WIFI_SECURITY),
                FieldSpec(RecordField.HIDDEN, FieldKind.FLAG),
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
    /** Hidden until revealed. */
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

    /** A day, kept as [IsoDate]; picked from a calendar rather than typed. */
    DATE,

    /** An account number, IBAN or domestic: letters and digits, kept without spaces so it copies clean. */
    IBAN,

    /** A [WifiSecurity], picked from a list, kept by its [WifiSecurity.value]. */
    WIFI_SECURITY,

    /** On or off, switched rather than typed: kept as [FLAG_ON], or left out when off. */
    FLAG,
}

/** What a [FieldKind.FLAG] that is on holds. */
const val FLAG_ON = "true"

/**
 * How a Wi-Fi network checks its password. [WPA] covers WPA2 as well and is what almost every
 * network uses, so it is the one left unsaid: its [value] is empty, and so is a record's field.
 */
enum class WifiSecurity(
    val value: String,
) {
    WPA(""),
    WPA3("wpa3"),
    WEP("wep"),
    ;

    companion object {
        fun of(value: String): WifiSecurity = entries.firstOrNull { it.value == value } ?: WPA
    }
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
    const val SECURITY = "security"
    const val HIDDEN = "hidden"
}

/**
 * [input] as the field keeps it: one line unless [FieldKind.multiline], digits only for card
 * numbers and codes, expiry formatted as it is typed, and a date only if it is a real ISO day.
 */
fun FieldKind.normalize(input: String): String =
    when (this) {
        FieldKind.CARD_NUMBER -> input.digits(CARD_NUMBER_DIGITS)
        FieldKind.PIN -> input.digits(PIN_DIGITS)
        FieldKind.EXPIRY -> input.expiryDigits().asExpiry()
        FieldKind.DATE -> input.takeIf { IsoDate.toUtcMillis(it) != null }.orEmpty()
        FieldKind.IBAN -> input.filter(Char::isLetterOrDigit).uppercase().take(IBAN_CHARS)
        FieldKind.WIFI_SECURITY -> WifiSecurity.of(input).value
        FieldKind.FLAG -> if (input == FLAG_ON) input else ""
        else -> if (multiline) input else input.replace("\n", "")
    }

private fun String.digits(max: Int) = filter(Char::isDigit).take(max)

/**
 * Whether [value] is whole: an expiry needs both its month and its year. Fields of other kinds
 * hold whatever they hold.
 */
fun FieldKind.isComplete(value: String): Boolean = this != FieldKind.EXPIRY || value.isEmpty() || FULL_EXPIRY.matches(value)

private val FULL_EXPIRY = Regex("""(0[1-9]|1[0-2])/\d{2}""")

/**
 * The digits of an expiry, as far as they make a month: "5" can only be May, so it becomes "05", as
 * does "1/"; a second digit that would make no month ("13", "00") is not taken, nor anything after it.
 */
private fun String.expiryDigits(): String {
    val digits = filter(Char::isDigit).take(EXPIRY_DIGITS)
    if (digits.isEmpty()) return digits
    val singleDigitMonth = digits[0] > '1' || (digits.length == 1 && getOrNull(indexOf(digits[0]) + 1) == '/')
    val padded = if (singleDigitMonth) ("0" + digits).take(EXPIRY_DIGITS) else digits
    if (padded.length < 2) return padded
    val month = padded.take(2).toInt()
    return if (month in 1..MONTHS) padded else padded.take(1)
}

/** "MM/YY" from "MMYY", as far as typed: the slash once the year begins. */
private fun String.asExpiry(): String = if (length > 2) substring(0, 2) + "/" + substring(2) else this

private const val MONTHS = 12

private const val CARD_NUMBER_DIGITS = 19
private const val PIN_DIGITS = 8
private const val EXPIRY_DIGITS = 4
private const val IBAN_CHARS = 34
