package my.passman.data.settings

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** How long the app may stay in the background before it asks for the PIN again. */
enum class AutoLockTimeout(
    val duration: Duration,
) {
    IMMEDIATELY(Duration.ZERO),
    SECONDS_30(30.seconds),
    MINUTE_1(1.minutes),
    MINUTES_5(5.minutes),
    ;

    companion object {
        val DEFAULT = SECONDS_30
    }
}
