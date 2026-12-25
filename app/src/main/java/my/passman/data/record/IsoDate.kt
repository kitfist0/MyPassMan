package my.passman.data.record

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * A day as a record keeps it: "2026-12-19" (ISO 8601), the same in every language, so a backup
 * reads alike everywhere and dates sort as text. As a time, a day is its midnight in UTC, which
 * is how the date picker gives and takes it.
 */
object IsoDate {
    private val pattern = Regex("""\d{4}-\d{2}-\d{2}""")

    private fun format() =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }

    /** Midnight UTC of [iso], or null unless it is a real day written as ISO ("2025-02-31" is not). */
    fun toUtcMillis(iso: String): Long? {
        if (!pattern.matches(iso)) return null
        return try {
            format().parse(iso)?.time
        } catch (_: ParseException) {
            null
        }
    }

    /** The day [utcMillis] falls on in UTC, as ISO. */
    fun fromUtcMillis(utcMillis: Long): String = format().format(utcMillis)
}
