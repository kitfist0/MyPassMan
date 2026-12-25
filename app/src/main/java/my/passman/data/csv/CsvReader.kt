package my.passman.data.csv

/**
 * Reads CSV as password managers and browsers write it (RFC 4180, leniently): fields in double
 * quotes may hold the separator, line breaks and doubled quotes (""), lines end in CRLF, LF or CR,
 * and a byte order mark is ignored. The separator is the first line's most common of comma,
 * semicolon and tab, as some apps follow the locale and write semicolons.
 */
internal object CsvReader {
    fun read(text: String): List<List<String>> {
        val input = text.removePrefix("\uFEFF")
        val separator = separatorOf(input)
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0

        fun endField() {
            row += field.toString()
            field.clear()
        }

        fun endRow() {
            endField()
            // A blank line is no row: one empty field and nothing else.
            if (row.size > 1 || row.single().isNotEmpty()) rows += row
            row = mutableListOf()
        }
        while (i < input.length) {
            val c = input[i]
            when {
                quoted && c == '"' && input.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }
                quoted && c == '"' -> quoted = false
                quoted -> field.append(c)
                // A quote opens a quoted field only at its start; inside a field it is just a character.
                c == '"' && field.isEmpty() -> quoted = true
                c == separator -> endField()
                c == '\r' -> {
                    if (input.getOrNull(i + 1) == '\n') i++
                    endRow()
                }
                c == '\n' -> endRow()
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private fun separatorOf(text: String): Char {
        val counts = mutableMapOf(',' to 0, ';' to 0, '\t' to 0)
        var quoted = false
        for (c in text) {
            when {
                c == '"' -> quoted = !quoted
                !quoted && (c == '\n' || c == '\r') -> break
                !quoted && c in counts -> counts[c] = counts.getValue(c) + 1
            }
        }
        return counts.maxBy { it.value }.takeIf { it.value > 0 }?.key ?: ','
    }
}
