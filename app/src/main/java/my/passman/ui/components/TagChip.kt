package my.passman.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import my.passman.data.tag.Tag
import my.passman.data.tag.TagColor
import my.passman.ui.theme.scheme

/**
 * A record's tag, in the tag's colors. Only a label: a tap goes to what it sits on, so on a record
 * card it opens the record and a long press copies, as anywhere else on the card.
 */
@Composable
fun TagChip(
    tag: Tag,
    modifier: Modifier = Modifier,
) {
    val colors = tag.color.scheme()
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.container,
        contentColor = colors.content,
        // A colored fill is its own outline; only the uncolored chip keeps a border.
        border = if (tag.color == TagColor.DEFAULT) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        // Capped, so that a long tag name leaves the record's own name most of the room.
        modifier = modifier.widthIn(max = 120.dp),
    ) {
        Box(modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = tag.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
