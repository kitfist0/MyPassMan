package my.passman.ui.records

import my.passman.data.Record
import my.passman.data.RecordField
import my.passman.data.RecordType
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
    fun summary_leavesOutBlankFields() {
        assertEquals(emptyList<SummaryLine>(), RecordTypeUi.summary(record(RecordType.LOGIN)))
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
