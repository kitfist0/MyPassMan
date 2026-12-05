package my.passman.util

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AutofillUtilsTest {

    @Test
    fun `parseStructure extracts domains and credentials correctly`() {
        val structure = mockk<AssistStructure>()
        val windowNode = mockk<AssistStructure.WindowNode>()
        val rootNode = mockk<AssistStructure.ViewNode>()

        // Setup root node
        every { structure.windowNodeCount } returns 1
        every { structure.getWindowNodeAt(0) } returns windowNode
        every { windowNode.rootViewNode } returns rootNode
        every { rootNode.webDomain } returns "example.com"
        every { rootNode.idPackage } returns "com.example.app"
        every { rootNode.autofillHints } returns null
        every { rootNode.className } returns "LinearLayout"
        every { rootNode.childCount } returns 2
        every { rootNode.autofillId } returns mockk()
        every { rootNode.hint } returns null
        every { rootNode.idEntry } returns null

        // Setup username node
        val usernameNode = mockk<AssistStructure.ViewNode>()
        val usernameAutofillId = mockk<AutofillId>()
        every { usernameNode.webDomain } returns null
        every { usernameNode.idPackage } returns null
        every { usernameNode.autofillHints } returns arrayOf(View.AUTOFILL_HINT_USERNAME)
        every { usernameNode.childCount } returns 0
        every { usernameNode.autofillId } returns usernameAutofillId
        every { usernameNode.className } returns "EditText"
        every { usernameNode.hint } returns null
        every { usernameNode.idEntry } returns null

        // Setup password node
        val passwordNode = mockk<AssistStructure.ViewNode>()
        val passwordAutofillId = mockk<AutofillId>()
        every { passwordNode.webDomain } returns null
        every { passwordNode.idPackage } returns null
        every { passwordNode.autofillHints } returns arrayOf(View.AUTOFILL_HINT_PASSWORD)
        every { passwordNode.childCount } returns 0
        every { passwordNode.autofillId } returns passwordAutofillId
        every { passwordNode.className } returns "EditText"
        every { passwordNode.hint } returns null
        every { passwordNode.idEntry } returns null

        every { rootNode.getChildAt(0) } returns usernameNode
        every { rootNode.getChildAt(1) } returns passwordNode

        val parsed = AutofillUtils.parseStructure(structure)

        assertEquals("example.com", parsed.webDomain)
        assertEquals("com.example.app", parsed.packageName)
        assertEquals(usernameAutofillId, parsed.usernameId)
        assertEquals(passwordAutofillId, parsed.passwordId)
    }

    @Test
    fun `parseStructureValues extracts text based on id`() {
        val structure = mockk<AssistStructure>()
        val windowNode = mockk<AssistStructure.WindowNode>()
        val rootNode = mockk<AssistStructure.ViewNode>()

        every { structure.windowNodeCount } returns 1
        every { structure.getWindowNodeAt(0) } returns windowNode
        every { windowNode.rootViewNode } returns rootNode

        val usernameNode = mockk<AssistStructure.ViewNode>()
        val usernameAutofillId = mockk<AutofillId>()
        every { usernameNode.autofillId } returns usernameAutofillId
        every { usernameNode.text } returns "test_user"
        every { usernameNode.childCount } returns 0

        val passwordNode = mockk<AssistStructure.ViewNode>()
        val passwordAutofillId = mockk<AutofillId>()
        every { passwordNode.autofillId } returns passwordAutofillId
        every { passwordNode.text } returns "super_secret"
        every { passwordNode.childCount } returns 0

        every { rootNode.autofillId } returns mockk()
        every { rootNode.text } returns null
        every { rootNode.childCount } returns 2
        every { rootNode.getChildAt(0) } returns usernameNode
        every { rootNode.getChildAt(1) } returns passwordNode

        val parsed = AutofillUtils.ParsedStructure().apply {
            this.usernameId = usernameAutofillId
            this.passwordId = passwordAutofillId
        }

        AutofillUtils.parseStructureValues(structure, parsed)

        assertEquals("test_user", parsed.usernameValue)
        assertEquals("super_secret", parsed.passwordValue)
    }
}
