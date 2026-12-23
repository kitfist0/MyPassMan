package my.passman.ui.screens.settings

import my.passman.util.PasswordValidator
import my.passman.util.PasswordValidator.PasswordRequirement

/**
 * What a password typed into a dialog still lacks, and whether it can be used. The ViewModel decides
 * both, while the password itself stays in the dialog: it is never kept in the screen's state.
 */
data class PasswordCheck(
    /** The rules it does not meet yet, or null when none apply (a password that already exists). */
    val missingRequirements: List<PasswordRequirement>?,
    val isAcceptable: Boolean,
) {
    companion object {
        /** A new password: it must meet every rule. */
        fun ofNew(password: String): PasswordCheck =
            PasswordValidator.validate(password).let { PasswordCheck(missingRequirements = it, isAcceptable = it.isEmpty()) }

        /** One set before, which only needs typing in: the rules may have changed since. */
        fun ofExisting(password: String): PasswordCheck = PasswordCheck(missingRequirements = null, isAcceptable = password.isNotEmpty())
    }
}
