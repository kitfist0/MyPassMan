package my.passman.ui.screens.pin

data class PinScreenState(
    val pin: String = "",
    val expectedLength: Int = 4,
    val mode: PinMode = PinMode.UNLOCK,
    val error: String? = null,
    val isSuccess: Boolean = false,
    val isValidating: Boolean = false,
)

enum class PinMode {
    SET,
    CONFIRM,
    UNLOCK,

    /** Like [UNLOCK], but to confirm a sensitive action rather than open the app: it can be backed out of. */
    VERIFY,
}

/** Whether the mode checks the PIN already set, as opposed to setting a new one. */
val PinMode.checksExistingPin: Boolean get() = this == PinMode.UNLOCK || this == PinMode.VERIFY
