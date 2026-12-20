package my.passman.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** The border around the code, in modules: scanners need four, the rest is room to breathe. */
private const val QUIET_ZONE = 6

/** How far a mark stays inside its modules, as a share of one: the gap between neighbours. */
private const val INSET = 0.1f

private const val FAINT_SIZE = 0.6f
private const val FAINT_ALPHA = 0.08f
private const val FINDER_CENTER = 3.5f
private const val FINDER_RING_RADIUS = 3f
private const val FINDER_RING_WIDTH = 0.9f
private const val FINDER_EYE = 3f

/** Shapes a 2×2 block of dark modules may take; each fills its box well enough to read as dark. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val BlobShapes =
    listOf(MaterialShapes.Circle, MaterialShapes.Cookie6Sided, MaterialShapes.Cookie9Sided, MaterialShapes.Cookie12Sided)

private class QrColors(
    val background: Color,
    val main: Color,
    val accent: Color,
    val secondAccent: Color,
) {
    val faint = main.copy(alpha = FAINT_ALPHA)

    fun of(tone: Tone) =
        when (tone) {
            Tone.MAIN -> main
            Tone.ACCENT -> accent
            Tone.SECOND_ACCENT -> secondAccent
        }
}

/**
 * Dark marks on a light ground in both themes, since cameras read that way round best:
 * a dark theme takes its inverse colors. The theme's colors are only a starting point: whatever
 * the wallpaper made of them, they are adjusted until a camera can tell the marks from the ground.
 */
private fun ColorScheme.qrColors(): QrColors {
    val isDark = surface.luminance() < 0.5f
    // Tinted in a light theme, so the ground stands out from a dialog's surface.
    val ground = (if (isDark) inverseSurface else secondaryContainer).lightEnoughForGround()

    fun mark(color: Color) = color.darkEnoughOn(ground)

    return if (isDark) {
        QrColors(ground, mark(inverseOnSurface), mark(inversePrimary), mark(tertiaryContainer))
    } else {
        QrColors(ground, mark(onSurfaceVariant), mark(primary), mark(tertiary))
    }
}

/**
 * [content] as a QR code in the expressive style Android's own Wi-Fi sharing uses: a soft cookie
 * shaped ground, round finders, dark modules joined into pills and the odd shape, light ones faint.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QrCode(
    content: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val marks =
        remember(content) {
            qrMarks(encode(content), seed = content.hashCode(), quietZone = QUIET_ZONE, blobShapes = BlobShapes.size)
        }
    val ground = remember { MaterialShapes.Cookie4Sided.unitPath() }
    val eye = remember { MaterialShapes.Cookie9Sided.unitPath() }
    val blobs = remember { BlobShapes.map { it.unitPath() } }
    val colors = MaterialTheme.colorScheme.qrColors()
    Canvas(
        modifier =
            modifier
                .aspectRatio(1f)
                .semantics {
                    this.contentDescription = contentDescription
                    role = Role.Image
                },
    ) {
        val side = size.minDimension
        drawUnitPath(ground, Offset.Zero, side, colors.background)
        val cell = side / (marks.modules + 2 * QUIET_ZONE)

        fun at(
            x: Float,
            y: Float,
        ) = Offset((QUIET_ZONE + x) * cell, (QUIET_ZONE + y) * cell)

        val faintSide = FAINT_SIZE * cell
        val faintOffset = (1 - FAINT_SIZE) / 2
        // The quiet zone's marks reach into the ground's corners and must not spill past its curves.
        val groundOutline = Path().apply { addPath(ground) }.apply { transform(Matrix().apply { scale(side, side) }) }
        clipPath(groundOutline) {
            (marks.light + marks.decoration).forEach { c ->
                drawRoundRect(
                    color = colors.faint,
                    topLeft = at(c.x + faintOffset, c.y + faintOffset),
                    size = Size(faintSide, faintSide),
                    cornerRadius = CornerRadius(faintSide / 3),
                )
            }
        }
        marks.runs.forEach { run ->
            val across = if (run.horizontal) run.length else 1
            val down = if (run.horizontal) 1 else run.length
            drawRoundRect(
                color = colors.of(run.tone),
                topLeft = at(run.x + INSET, run.y + INSET),
                size = Size((across - 2 * INSET) * cell, (down - 2 * INSET) * cell),
                cornerRadius = CornerRadius((0.5f - INSET) * cell),
            )
        }
        marks.blobs.forEach { blob ->
            drawUnitPath(blobs[blob.shape], at(blob.x + INSET, blob.y + INSET), (2 - 2 * INSET) * cell, colors.of(blob.tone))
        }
        marks.finders.forEach { finder ->
            val center = at(finder.x + FINDER_CENTER, finder.y + FINDER_CENTER)
            drawCircle(
                color = colors.accent,
                radius = FINDER_RING_RADIUS * cell,
                center = center,
                style = Stroke(width = FINDER_RING_WIDTH * cell),
            )
            val eyeSide = FINDER_EYE * cell
            drawUnitPath(eye, center - Offset(eyeSide / 2, eyeSide / 2), eyeSide, colors.accent)
        }
    }
}

/** The shape fitted into a 1×1 square, to be scaled to wherever it is drawn. */
private fun RoundedPolygon.unitPath(): Path = normalized().toPath().asComposePath()

private fun DrawScope.drawUnitPath(
    path: Path,
    topLeft: Offset,
    side: Float,
    color: Color,
) {
    translate(topLeft.x, topLeft.y) {
        scale(side, side, pivot = Offset.Zero) { drawPath(path, color) }
    }
}

private fun encode(content: String): BitMatrix =
    QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        // Zero asks for one cell per module; the canvas scales it.
        0,
        0,
        mapOf(
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        ),
    )
