package my.passman.util

import android.app.assist.AssistStructure
import android.os.Build
import android.view.autofill.AutofillId
import androidx.annotation.RequiresApi

/**
 * Utility functions for extracting nodes from [AssistStructure].
 */
@RequiresApi(Build.VERSION_CODES.O)
object AutofillUtils {

    /**
     * Traverses the AssistStructure and extracts relevant inputs (username, password, domain).
     */
    fun parseStructure(structure: AssistStructure): ParsedStructure {
        val parsed = ParsedStructure()
        val nodes = structure.windowNodeCount
        for (i in 0 until nodes) {
            val windowNode = structure.getWindowNodeAt(i)
            val viewNode = windowNode.rootViewNode
            traverseNode(viewNode, parsed)
        }
        return parsed
    }

    fun parseStructureValues(structure: AssistStructure, parsed: ParsedStructure) {
        val nodes = structure.windowNodeCount
        for (i in 0 until nodes) {
            val windowNode = structure.getWindowNodeAt(i)
            val viewNode = windowNode.rootViewNode
            traverseNodeForValues(viewNode, parsed)
        }
    }

    private fun traverseNode(viewNode: AssistStructure.ViewNode, parsed: ParsedStructure) {
        if ((parsed.webDomain == null) && (viewNode.webDomain != null)) {
            parsed.webDomain = viewNode.webDomain
        }

        if (parsed.packageName == null && viewNode.idPackage != null) {
            parsed.packageName = viewNode.idPackage
        }

        // Try to identify username/password fields via Autofill Hints
        viewNode.autofillHints?.let { autofillHints ->
            if (autofillHints.contains(android.view.View.AUTOFILL_HINT_USERNAME) ||
                autofillHints.contains(android.view.View.AUTOFILL_HINT_EMAIL_ADDRESS)) {
                parsed.usernameId = viewNode.autofillId
            } else if (autofillHints.contains(android.view.View.AUTOFILL_HINT_PASSWORD)) {
                parsed.passwordId = viewNode.autofillId
            }
        }

        // Fallback: guess based on view properties if hints are missing
        if (parsed.passwordId == null && isPasswordField(viewNode)) {
            parsed.passwordId = viewNode.autofillId
        }
        if (parsed.usernameId == null && isUsernameField(viewNode)) {
            parsed.usernameId = viewNode.autofillId
        }

        for (i in 0 until viewNode.childCount) {
            traverseNode(viewNode.getChildAt(i), parsed)
        }
    }

    private fun traverseNodeForValues(viewNode: AssistStructure.ViewNode, parsed: ParsedStructure) {
        if (viewNode.autofillId == parsed.usernameId && viewNode.text != null) {
            parsed.usernameValue = viewNode.text.toString()
        } else if (viewNode.autofillId == parsed.passwordId && viewNode.text != null) {
            parsed.passwordValue = viewNode.text.toString()
        }

        for (i in 0 until viewNode.childCount) {
            traverseNodeForValues(viewNode.getChildAt(i), parsed)
        }
    }

    private fun isPasswordField(node: AssistStructure.ViewNode): Boolean {
        // Checking for common password input types (e.g., TYPE_TEXT_VARIATION_PASSWORD)
        // AssistStructure.ViewNode.inputType is not directly available, but we can look at the view's class or properties if available
        // In a real scenario, we often check node.className or hints.
        return node.className?.contains("EditText") == true &&
                (node.hint?.contains("password", ignoreCase = true) == true ||
                 node.idEntry?.contains("password", ignoreCase = true) == true)
    }

    private fun isUsernameField(node: AssistStructure.ViewNode): Boolean {
        return node.className?.contains("EditText") == true &&
                (node.hint?.contains("username", ignoreCase = true) == true ||
                 node.hint?.contains("email", ignoreCase = true) == true ||
                 node.idEntry?.contains("login", ignoreCase = true) == true ||
                 node.idEntry?.contains("username", ignoreCase = true) == true)
    }

    class ParsedStructure {
        var webDomain: String? = null
        var packageName: String? = null
        var usernameId: AutofillId? = null
        var passwordId: AutofillId? = null
        var usernameValue: String? = null
        var passwordValue: String? = null
    }
}
