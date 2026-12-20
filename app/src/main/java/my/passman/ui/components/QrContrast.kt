package my.passman.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** What a scanner needs between a QR code's dark marks and its ground: WCAG's AAA level for text. */
internal const val QR_MIN_CONTRAST = 7f

/** The lightest a QR code's ground may be darker than, so dark marks can still reach the contrast. */
internal const val QR_MIN_GROUND_LUMINANCE = 0.6f

private const val STEPS = 20

/** WCAG contrast ratio between two colors, from 1 (the same) to 21 (black on white). */
internal fun contrast(
    a: Color,
    b: Color,
): Float {
    val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
    return (light + 0.05f) / (dark + 0.05f)
}

/**
 * This color, taken toward black only as far as it must be to stand out from [ground] by
 * [QR_MIN_CONTRAST]: a theme built from the wallpaper may make it too light for a camera.
 */
internal fun Color.darkEnoughOn(ground: Color): Color =
    (0..STEPS)
        .map { lerp(this, Color.Black, it.toFloat() / STEPS) }
        .first { contrast(it, ground) >= QR_MIN_CONTRAST || it == Color.Black }

/** This color, taken toward white only as far as it must be to serve as a QR code's light ground. */
internal fun Color.lightEnoughForGround(): Color =
    (0..STEPS)
        .map { lerp(this, Color.White, it.toFloat() / STEPS) }
        .first { it.luminance() >= QR_MIN_GROUND_LUMINANCE }
