package my.passman.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.floor

/** The empty border scanners need around the code, in modules. */
private const val QUIET_ZONE = 4

/**
 * [content] as a QR code: black on white whatever the theme, since that is what cameras read best,
 * with whole-pixel modules so they line up with the screen's pixels.
 */
@Composable
fun QrCode(
    content: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(content) { encode(content) }
    Canvas(
        modifier =
            modifier
                .aspectRatio(1f)
                .semantics {
                    this.contentDescription = contentDescription
                    role = Role.Image
                },
    ) {
        drawRect(Color.White)
        val cells = matrix.width + 2 * QUIET_ZONE
        val cell = floor(size.minDimension / cells).coerceAtLeast(1f)
        // What the whole-pixel modules leave over is shared out as margin on both sides.
        val origin = floor((size.minDimension - cell * matrix.width) / 2)
        // One path, not a square per module: squares drawn one by one blend at their shared
        // edges and leave light seams that scanners stumble on.
        val modules =
            Path().apply {
                for (y in 0 until matrix.height) {
                    for (x in 0 until matrix.width) {
                        if (matrix[x, y]) addRect(Rect(Offset(origin + x * cell, origin + y * cell), Size(cell, cell)))
                    }
                }
            }
        drawPath(modules, Color.Black)
    }
}

private fun encode(content: String): BitMatrix =
    QRCodeWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        // Zero asks for one pixel per module; the canvas scales it.
        0,
        0,
        mapOf(
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        ),
    )
