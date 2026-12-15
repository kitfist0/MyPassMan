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
import coil3.Image
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import my.passman.favicon.IconBackdrop
import my.passman.favicon.ServiceDomains
import my.passman.ui.theme.LocalDarkTheme

/**
 * The service's icon, or the first letter of [name] until there is one (no known domain,
 * offline, no icon for the site). An icon with a background of its own fills the tile; a mark on
 * transparency gets a light backdrop and room around it (see [IconBackdrop]).
 */
@Composable
fun ServiceIcon(
    name: String,
    website: String,
    modifier: Modifier = Modifier,
) {
    val domain = ServiceDomains.of(name, website)
    val context = LocalPlatformContext.current
    val lightBackdrop = if (LocalDarkTheme.current) DARK_THEME_ICON_BACKGROUND else Color.White
    // Null until the icon has loaded: the letter shows until then.
    var backdrop by remember(domain) { mutableStateOf<IconBackdrop?>(null) }
    Box(modifier = modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) {
        if (backdrop == null) LetterIcon(name)
        if (domain != null) {
            val request =
                remember(domain) {
                    ImageRequest
                        .Builder(context)
                        .data(ServiceDomains.iconUrl(domain))
                        // Software bitmaps, so that their pixels can be read to pick the backdrop.
                        .allowHardware(false)
                        .build()
                }
            AsyncImage(
                model = request,
                contentDescription = null,
                onSuccess = { state -> backdrop = state.result.image.backdrop() },
                onError = { backdrop = null },
                modifier =
                    Modifier
                        .matchParentSize()
                        .then(
                            when (val current = backdrop) {
                                null -> Modifier
                                is IconBackdrop.Own -> Modifier.background(Color(current.argb))
                                IconBackdrop.Light -> Modifier.background(lightBackdrop).padding(6.dp)
                            },
                        ),
            )
        }
    }
}

private fun Image.backdrop(): IconBackdrop {
    val bitmap = toBitmap()
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return IconBackdrop.of(bitmap.width, bitmap.height, pixels)
}

/**
 * Behind a mark in the dark theme: light enough for a dark mark to stand out on, as it would on white, without white's glare among
 * the dark theme's colors.
 */
private val DARK_THEME_ICON_BACKGROUND = Color(0xFFE6E6E6)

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
