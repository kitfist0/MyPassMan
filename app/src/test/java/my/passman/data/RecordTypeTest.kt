package my.passman.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecordTypeTest {
    @Test
    fun normalize_keepsDigitsOnlyForNumbersAndCodes() {
        assertEquals("4111111111111111", FieldKind.CARD_NUMBER.normalize("4111 1111-1111 1111"))
        assertEquals("1234567890123456789", FieldKind.CARD_NUMBER.normalize("12345678901234567890"))
        assertEquals("123", FieldKind.PIN.normalize("1a2 3"))
    }

    @Test
    fun normalize_keepsAnAccountNumberCompactAndUppercase() {
        assertEquals("PL61109010140000071219812874", FieldKind.IBAN.normalize("pl61 1090-1014 0000 0712 1981 2874"))
        assertEquals(34, FieldKind.IBAN.normalize("A".repeat(40)).length)
    }

    @Test
    fun normalize_formatsExpiryAsTyped() {
        assertEquals("1", FieldKind.EXPIRY.normalize("1"))
        assertEquals("12", FieldKind.EXPIRY.normalize("12"))
        assertEquals("12/2", FieldKind.EXPIRY.normalize("122"))
        assertEquals("12/27", FieldKind.EXPIRY.normalize("12/27"))
        assertEquals("12/27", FieldKind.EXPIRY.normalize("12/275"))
        // Deleting the separator's digit takes the separator with it.
        assertEquals("12", FieldKind.EXPIRY.normalize("12/"))
    }

    @Test
    fun normalize_takesOnlyDigitsThatMakeAMonth() {
        assertEquals("1", FieldKind.EXPIRY.normalize("13"))
        assertEquals("0", FieldKind.EXPIRY.normalize("00"))
        assertEquals("1", FieldKind.EXPIRY.normalize("1328"))
        assertEquals("01", FieldKind.EXPIRY.normalize("01"))
        assertEquals("10/30", FieldKind.EXPIRY.normalize("1030"))
    }

    @Test
    fun normalize_readsASingleDigitMonthAsOneAlready() {
        assertEquals("05", FieldKind.EXPIRY.normalize("5"))
        assertEquals("05/27", FieldKind.EXPIRY.normalize("527"))
        assertEquals("01", FieldKind.EXPIRY.normalize("1/"))
        // A lone 1 may still become 10, 11 or 12; a lone 0 is half of a month.
        assertEquals("1", FieldKind.EXPIRY.normalize("1"))
        assertEquals("0", FieldKind.EXPIRY.normalize("0"))
    }

    @Test
    fun normalize_keepsOnlyAKnownWifiSecurity_andLeavesWpaUnsaid() {
        assertEquals("wpa3", FieldKind.WIFI_SECURITY.normalize("wpa3"))
        assertEquals("wep", FieldKind.WIFI_SECURITY.normalize("wep"))
        assertEquals("", FieldKind.WIFI_SECURITY.normalize(""))
        assertEquals("", FieldKind.WIFI_SECURITY.normalize("wpa4"))
        assertEquals(WifiSecurity.WPA, WifiSecurity.of("wpa4"))
    }

    @Test
    fun normalize_keepsAFlagOnlyWhenOn() {
        assertEquals(FLAG_ON, FieldKind.FLAG.normalize(FLAG_ON))
        assertEquals("", FieldKind.FLAG.normalize("false"))
        assertEquals("", FieldKind.FLAG.normalize(""))
    }

    @Test
    fun isComplete_wantsBothMonthAndYearOfAnExpiry() {
        assertTrue(FieldKind.EXPIRY.isComplete(""))
        assertTrue(FieldKind.EXPIRY.isComplete("12/27"))
        assertFalse(FieldKind.EXPIRY.isComplete("12/2"))
        assertFalse(FieldKind.EXPIRY.isComplete("1"))
        assertFalse(FieldKind.EXPIRY.isComplete("13/27"))
        assertTrue(FieldKind.TEXT.isComplete("1"))
    }

    @Test
    fun normalize_keepsOnlyRealIsoDays() {
        assertEquals("2024-02-29", FieldKind.DATE.normalize("2024-02-29"))
        assertEquals("", FieldKind.DATE.normalize("2025-02-29"))
        assertEquals("", FieldKind.DATE.normalize("01.02.2024"))
        assertEquals("", FieldKind.DATE.normalize("2024-2-1"))
    }

    @Test
    fun normalize_keepsLineBreaksOnlyInMultilineFields() {
        assertEquals("ab", FieldKind.TEXT.normalize("a\nb"))
        assertEquals("ab", FieldKind.PASSWORD.normalize("a\nb"))
        assertEquals("a\nb", FieldKind.MULTILINE.normalize("a\nb"))
        assertEquals("a\nb", FieldKind.SECRET_TEXT.normalize("a\nb"))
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
    fun loginAccessors_areEmptyForOtherTypes() {
        val card = card(fields = mapOf(RecordField.PASSWORD to "x", RecordField.WEBSITE to "y"))

        assertEquals("", card.secret)
        assertEquals("", card.website)
        assertEquals("", card.login)
    }

    @Test
    fun matches_lookIntoNameCommentAndSearchableFields() {
        val card = card(fields = mapOf(RecordField.CARDHOLDER to "Anna Petrova", RecordField.NUMBER to "4111111111111111"))

        assertTrue(card.matches("visa"))
        assertTrue(card.matches("PETROVA"))
        assertTrue(card.matches("salary"))
        assertTrue(card.matches("  "))
        assertFalse(card.matches("4111"), "hidden fields are never searched")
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
        val fields = mapOf(RecordField.TEXT to "line 1\nline \"2\"", RecordField.NUMBER to "№ 12")

        assertEquals(fields, converters.jsonToFields(converters.fieldsToJson(fields)))
        assertEquals(emptyMap<String, String>(), converters.jsonToFields(converters.fieldsToJson(emptyMap())))
    }

    private fun card(fields: Map<String, String>) =
        Record(uuid = "c", created = 1, modified = 1, type = RecordType.CARD, name = "Visa", fields = fields, comment = "salary")
}
