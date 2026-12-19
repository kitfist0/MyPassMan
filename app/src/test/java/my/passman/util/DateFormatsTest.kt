package my.passman.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale
import java.util.TimeZone

class DateFormatsTest {
    @Test
    fun day_isShownInTheLanguagesOwnWay() {
        assertEquals("Dec 19, 2026", DateFormats.day("2026-12-19", Locale.US))
        assertEquals("19 Dec 2026", DateFormats.day("2026-12-19", Locale.UK))
    }

    @Test
    fun day_isTheSameWhateverTheTimeZone() {
        val saved = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            assertEquals("Dec 19, 2026", DateFormats.day("2026-12-19", Locale.US))
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    @Test
    fun day_leavesWhatIsNotADayAsItIs() {
        assertEquals("19.12.2026", DateFormats.day("19.12.2026", Locale.US))
    }

    @Test
    fun dateTime_isInTheGivenTimeZone() {
        val text = DateFormats.dateTime(0L, Locale.US, TimeZone.getTimeZone("Europe/Warsaw"))
        assertEquals(true, text.startsWith("Jan 1, 1970"), text)
        assertEquals(true, text.contains("1:00"), text)
    }
}
