package my.passman.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * Leaves the dialog's width to [dialogWidth] rather than to the platform, which on a phone keeps a
 * dialog narrow even when its text needs the room.
 */
val DialogWidthProperties = DialogProperties(usePlatformDefaultWidth = false)

/**
 * Every dialog the same width, whatever is in it: the screen less a margin on a phone, and no wider
 * than Material's 560dp on a tablet, an unfolded foldable or a desktop window.
 *
 * [compact] is for a dialog of a few short choices, which at 560dp would be mostly empty: it stops
 * at 400dp instead, which on a phone is wider than the screen allows anyway, so there it changes
 * nothing.
 */
fun Modifier.dialogWidth(compact: Boolean = false): Modifier =
    padding(horizontal = 24.dp)
        .widthIn(max = if (compact) 400.dp else 560.dp)
        .fillMaxWidth()
