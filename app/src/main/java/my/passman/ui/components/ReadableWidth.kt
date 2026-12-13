package my.passman.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Widest a single column of settings gets before its lines become hard to follow. */
private val READABLE_CONTENT_WIDTH = 600.dp

/**
 * Full width up to [READABLE_CONTENT_WIDTH], then that wide and centered: on a tablet, an unfolded
 * foldable or a desktop window the page stays a column instead of stretching across the screen.
 */
fun Modifier.readableContentWidth(): Modifier =
    fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = READABLE_CONTENT_WIDTH)
        .fillMaxWidth()
