package my.passman.data.record

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class IsoDateTest {
    @Test
    fun aDay_isItsMidnightInUtc() {
        assertEquals(0L, IsoDate.toUtcMillis("1970-01-01"))
        assertEquals(DAY_MILLIS * 59, IsoDate.toUtcMillis("1970-03-01"))
    }

    @Test
    fun roundTrips() {
        val millis = IsoDate.toUtcMillis("2026-12-19")!!
        assertEquals("2026-12-19", IsoDate.fromUtcMillis(millis))
    }

    @Test
    fun anyTimeOfTheDay_isThatDay() {
        val midnight = IsoDate.toUtcMillis("2026-12-19")!!
        assertEquals("2026-12-19", IsoDate.fromUtcMillis(midnight + DAY_MILLIS - 1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "2025-02-29", "2026-13-01", "2026-12-32", "19.12.2026", "2026-1-9", "2026-12-19T10:00", " 2026-12-19"])
    fun notADay_isNull(text: String) {
        assertNull(IsoDate.toUtcMillis(text))
    }

    private companion object {
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
