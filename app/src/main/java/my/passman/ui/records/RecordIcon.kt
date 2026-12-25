package my.passman.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.passman.data.record.Record
import my.passman.data.record.RecordType
import my.passman.data.record.website
import my.passman.ui.components.ServiceIcon

/**
 * A record's icon: a login's service icon; a card's or an account's bank logo, guessed from its
 * name, marked with the type so that it can't pass for the bank's login; for anything else, and
 * when the bank isn't known, the icon of its type.
 */
@Composable
fun RecordIcon(
    record: Record,
    modifier: Modifier = Modifier,
) {
    when (record.type) {
        RecordType.LOGIN -> ServiceIcon(name = record.name, website = record.website, modifier = modifier)
        RecordType.CARD, RecordType.BANK_ACCOUNT ->
            ServiceIcon(
                name = record.name,
                website = "",
                modifier = modifier,
                placeholder = { TypeTile(record.type) },
                badge = { TypeBadge(record.type) },
            )
        // A note or a document named after a service ("PayPal: recovery codes") is not that service.
        else -> TypeTile(record.type, modifier)
    }
}

@Composable
private fun TypeTile(
    type: RecordType,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = RecordTypeUi.icon(type),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** The type's icon, small, on a disc ringed with the card's own color to set it off the logo. */
@Composable
private fun TypeBadge(type: RecordType) {
    Box(
        modifier =
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .border(2.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = RecordTypeUi.icon(type),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(11.dp),
        )
    }
}
