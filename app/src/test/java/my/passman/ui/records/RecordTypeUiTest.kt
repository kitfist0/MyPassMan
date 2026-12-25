package my.passman.ui.records

import my.passman.data.record.Record
import my.passman.data.record.RecordField
import my.passman.data.record.RecordType
import my.passman.ui.records.RecordTypeUi.SummaryLine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RecordTypeUiTest {
    @Test
    fun summary_login_showsUsernameAndHidesPassword() {
        val record = Record.ofLogin(uuid = "u", created = 1, modified = 1, name = "Mail", login = "anna", secret = "pw12")

        assertEquals(
            listOf(SummaryLine(RecordField.USERNAME, "anna"), SummaryLine(RecordField.PASSWORD, "****", masked = true)),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_card_showsOnlyLastDigits() {
        val record = record(RecordType.CARD, RecordField.CARDHOLDER to "ANNA P", RecordField.NUMBER to "4111111111114242")

        assertEquals(
            listOf(SummaryLine(RecordField.CARDHOLDER, "ANNA P"), SummaryLine(RecordField.NUMBER, "**** 4242", masked = true)),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_note_hidesTextAndCapsStars() {
        val record = record(RecordType.NOTE, RecordField.TEXT to "x".repeat(100))

        assertEquals(listOf(SummaryLine(RecordField.TEXT, "*".repeat(24), masked = true)), RecordTypeUi.summary(record))
    }

    @Test
    fun summary_document_fallsBackToPhoneAndShowsFirstLineOnly() {
        val record = record(RecordType.DOCUMENT, RecordField.FULL_NAME to "Anna\nPetrova", RecordField.PHONE to "+48 600 100 200")

        assertEquals(
            listOf(SummaryLine(RecordField.FULL_NAME, "Anna"), SummaryLine(RecordField.PHONE, "+48 600 100 200")),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_document_prefersTheDocumentNumberByItsLastDigits() {
        val record =
            record(
                RecordType.DOCUMENT,
                RecordField.FULL_NAME to "Anna Nowak",
                RecordField.NUMBER to "ABA 123456",
                RecordField.EMAIL to "a@b.pl",
            )

        assertEquals(
            listOf(SummaryLine(RecordField.FULL_NAME, "Anna Nowak"), SummaryLine(RecordField.NUMBER, "**** 3456", masked = true)),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_bankAccount_showsHolderAndLastDigits() {
        val record =
            record(
                RecordType.BANK_ACCOUNT,
                RecordField.ACCOUNT_HOLDER to "Anna Nowak",
                RecordField.IBAN to "PL61109010140000071219812874",
            )

        assertEquals(
            listOf(SummaryLine(RecordField.ACCOUNT_HOLDER, "Anna Nowak"), SummaryLine(RecordField.IBAN, "**** 2874", masked = true)),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_wifi_showsNetworkAndHidesPassword() {
        val record = record(RecordType.WIFI, RecordField.SSID to "Home", RecordField.PASSWORD to "secret")

        assertEquals(
            listOf(SummaryLine(RecordField.SSID, "Home"), SummaryLine(RecordField.PASSWORD, "******", masked = true)),
            RecordTypeUi.summary(record),
        )
    }

    @Test
    fun summary_leavesOutBlankFields() {
        assertEquals(emptyList<SummaryLine>(), RecordTypeUi.summary(record(RecordType.DOCUMENT)))
    }

    @Test
    fun everyField_hasALabel() {
        RecordType.entries.forEach { type -> type.fields.forEach { RecordTypeUi.fieldLabel(type, it.key) } }
    }

    private fun record(
        type: RecordType,
        vararg fields: Pair<String, String>,
    ) = Record(uuid = "u", created = 1, modified = 1, type = type, name = "x", fields = fields.toMap())
}
