package my.passman.ui

import my.passman.data.record.RecordType
import my.passman.ui.screens.pin.PinMode
import java.util.UUID

sealed class Screen {
    data object List : Screen()

    data class Edit(
        val recordId: Long? = null,
        /** What a new record ([recordId] null) will be. */
        val newRecordType: RecordType = RecordType.LOGIN,
        val sessionKey: String = UUID.randomUUID().toString(),
    ) : Screen()

    data object Settings : Screen()

    data object SyncSettings : Screen()

    data object ImportExport : Screen()

    data object About : Screen()

    data object Tags : Screen()

    data class Pin(
        val mode: PinMode,
        val sessionKey: String = UUID.randomUUID().toString(),
    ) : Screen()
}
