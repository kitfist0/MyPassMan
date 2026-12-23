package my.passman.ui.screens.settings

import my.passman.util.PasswordValidator.PasswordRequirement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PasswordCheckTest {
    @Test
    fun newPassword_listsWhatItLacks_andIsRefusedUntilItHasAll() {
        val weak = PasswordCheck.ofNew("pw")
        assertEquals(PasswordRequirement.entries.toList(), weak.missingRequirements)
        assertFalse(weak.isAcceptable)

        val strong = PasswordCheck.ofNew("backup-2026")
        assertEquals(emptyList<PasswordRequirement>(), strong.missingRequirements)
        assertTrue(strong.isAcceptable)
    }

    @Test
    fun existingPassword_isNotHeldToTheRules_onlyNeedsTyping() {
        assertNull(PasswordCheck.ofExisting("pw").missingRequirements)
        assertTrue(PasswordCheck.ofExisting("pw").isAcceptable)
        assertFalse(PasswordCheck.ofExisting("").isAcceptable)
    }
}
