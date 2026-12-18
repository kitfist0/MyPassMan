package my.passman.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.passman.data.Record
import my.passman.data.RecordType
import my.passman.data.website
import my.passman.ui.components.ServiceIcon

/** A login's service icon, or for any other record the icon of its type, in the same tile. */
@Composable
fun RecordIcon(
    record: Record,
    modifier: Modifier = Modifier,
) {
    if (record.type == RecordType.LOGIN) {
        ServiceIcon(name = record.name, website = record.website, modifier = modifier)
    } else {
        Box(
            modifier =
                modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RecordTypeUi.icon(record.type),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
