package my.passman.data.csv

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CsvReaderTest {
    @Test
    fun quotedFields_holdSeparatorsLineBreaksAndQuotes() {
        val text = "name,note\r\n\"Bank, PKO\",\"line one\nline \"\"two\"\"\"\r\n"

        assertEquals(
            listOf(listOf("name", "note"), listOf("Bank, PKO", "line one\nline \"two\"")),
            CsvReader.read(text),
        )
    }

    @Test
    fun byteOrderMark_blankLines_andLastLineWithoutBreak() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("1", ""), listOf("2", "3")),
            CsvReader.read("\uFEFFa,b\n\n1,\n2,3"),
        )
    }

    @Test
    fun semicolonsOrTabs_areFoundFromTheHeader() {
        assertEquals(listOf(listOf("url", "password"), listOf("a,b", "c")), CsvReader.read("url;password\na,b;c\n"))
        assertEquals(listOf(listOf("url", "password"), listOf("a", "b")), CsvReader.read("url\tpassword\na\tb\n"))
    }

    @Test
    fun quoteInsideAField_isJustACharacter() {
        assertEquals(listOf(listOf("pa\"ss", "x")), CsvReader.read("pa\"ss,x"))
    }
}
