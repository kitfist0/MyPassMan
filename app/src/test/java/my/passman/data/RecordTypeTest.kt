package my.passman.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecordTypeTest {
    @Test
    fun normalize_keepsFieldsOnOneLine() {
        assertEquals("ab", FieldKind.TEXT.normalize("a\nb"))
        assertEquals("ab", FieldKind.PASSWORD.normalize("a\nb"))
        assertEquals(" a b ", FieldKind.TEXT.normalize(" a b "))
    }

    @Test
    fun ofLogin_leavesBlankFieldsOut() {
        val record = Record.ofLogin(uuid = "u", created = 1, modified = 1, name = "Mail", secret = "pw")

        assertEquals(mapOf(RecordField.PASSWORD to "pw"), record.fields)
        assertEquals("", record.login)
        assertEquals("pw", record.secret)
    }

    @Test
    fun matches_lookIntoNameAndComment() {
        val login = Record.ofLogin(uuid = "u", created = 1, modified = 1, name = "Mail", comment = "work account")

        assertTrue(login.matches("MAIL"))
        assertTrue(login.matches("work"))
        assertTrue(login.matches("  "))
        assertFalse(login.matches("bank"))
    }

    @Test
    fun matches_neverLooksIntoPasswords() {
        val login =
            Record.ofLogin(
                uuid = "u",
                created = 1,
                modified = 1,
                name = "Mail",
                login = "anna",
                secret = "hunter2",
                website = "mail.ru",
            )

        assertTrue(login.matches("anna"))
        assertTrue(login.matches("mail.ru"))
        assertFalse(login.matches("hunter"))
    }

    @Test
    fun everyType_hasOneRequiredFieldAndCopiesItsOwn() {
        RecordType.entries.forEach { type ->
            assertEquals(1, type.fields.count { it.required }, "$type")
            assertEquals(
                type.fields.size,
                type.fields
                    .map { it.key }
                    .toSet()
                    .size,
                "$type has a key twice",
            )
            type.copyField?.let { key -> assertTrue(type.fields.any { it.key == key }, "$type copies a field it lacks") }
        }
    }

    @Test
    fun converters_roundTripFields() {
        val converters = RecordConverters()
        val fields = mapOf(RecordField.USERNAME to "line 1\nline \"2\"", RecordField.PASSWORD to "№ 12")

        assertEquals(fields, converters.jsonToFields(converters.fieldsToJson(fields)))
        assertEquals(emptyMap<String, String>(), converters.jsonToFields(converters.fieldsToJson(emptyMap())))
    }
}
