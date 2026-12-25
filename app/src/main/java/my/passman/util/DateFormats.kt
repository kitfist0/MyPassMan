package my.passman.util

import my.passman.data.record.IsoDate
import java.text.DateFormat
import java.util.Locale
import java.util.TimeZone

/** How the app shows dates and times: one format everywhere, the user's language's own. */
object DateFormats {
    /** A record's day ("2026-12-19") as "19 Dec 2026", or as it is if it isn't one. */
    fun day(
        iso: String,
        locale: Locale = Locale.getDefault(),
    ): String {
        val millis = IsoDate.toUtcMillis(iso) ?: return iso
        // A day is midnight UTC: shown in UTC, it is the same day wherever the phone is.
        return DateFormat
            .getDateInstance(DateFormat.MEDIUM, locale)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(millis)
    }

    /** A moment ([millis] since the epoch) in local time: "19 Dec 2026, 14:33". */
    fun dateTime(
        millis: Long,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String =
        DateFormat
            .getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .apply { this.timeZone = timeZone }
            .format(millis)
}
