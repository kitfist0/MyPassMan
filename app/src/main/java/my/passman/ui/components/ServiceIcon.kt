package my.passman.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import my.passman.favicon.ServiceDomains

/**
 * The service's icon, or the first letter of [name] until there is one (no known domain, icons
 * turned off, offline, no icon for the site).
 */
@Composable
fun ServiceIcon(
    name: String,
    website: String,
    showIcon: Boolean,
    modifier: Modifier = Modifier,
) {
    val domain = if (showIcon) ServiceDomains.of(name, website) else null
    var isLoaded by remember(domain) { mutableStateOf(false) }
    Box(modifier = modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) {
        if (!isLoaded) LetterIcon(name)
        if (domain != null) {
            AsyncImage(
                model = ServiceDomains.iconUrl(domain),
                contentDescription = null,
                onSuccess = { isLoaded = true },
                onError = { isLoaded = false },
                modifier =
                    Modifier
                        .matchParentSize()
                        // Light behind the icon in either theme: many are dark marks on transparency.
                        .then(if (isLoaded) Modifier.background(Color.White) else Modifier)
                        .padding(6.dp),
            )
        }
    }
}

@Composable
private fun LetterIcon(name: String) {
    val colors = MaterialTheme.colorScheme
    val (container, content) =
        when (Math.floorMod(name.trim().lowercase().hashCode(), 3)) {
            0 -> colors.primaryContainer to colors.onPrimaryContainer
            1 -> colors.secondaryContainer to colors.onSecondaryContainer
            else -> colors.tertiaryContainer to colors.onTertiaryContainer
        }
    Box(modifier = Modifier.size(40.dp).background(container), contentAlignment = Alignment.Center) {
        Text(
            text = name.trim().firstOrNull()?.uppercase() ?: "?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = content,
        )
    }
}
