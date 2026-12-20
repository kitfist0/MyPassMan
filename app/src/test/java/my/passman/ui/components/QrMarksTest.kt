package my.passman.ui.components

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QrMarksTest {
    private val matrix = encode("WIFI:T:WPA;S:Domowe Wi-Fi;P:tajne2026;;")
    private val n = matrix.width

    private fun marks(seed: Int = 1) = qrMarks(matrix, seed = seed, quietZone = 4, blobShapes = 4)

    private fun inFinder(
        x: Int,
        y: Int,
    ) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)

    /** How many marks cover each module. */
    private fun coverage(marks: QrMarks): Array<IntArray> {
        val count = Array(n) { IntArray(n) }
        marks.runs.forEach { run ->
            repeat(run.length) { i -> if (run.horizontal) count[run.y][run.x + i]++ else count[run.y + i][run.x]++ }
        }
        marks.blobs.forEach { blob -> for (dy in 0..1) for (dx in 0..1) count[blob.y + dy][blob.x + dx]++ }
        return count
    }

    @Test
    fun everyDarkModuleOutsideTheFindersIsCoveredOnce() {
        for (seed in 1..20) {
            val count = coverage(marks(seed))
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val expected = if (matrix[x, y] && !inFinder(x, y)) 1 else 0
                    assertEquals(expected, count[y][x], "seed $seed, module ($x, $y)")
                }
            }
        }
    }

    @Test
    fun runsAreAtMostFiveModulesLong() {
        assertTrue(marks().runs.all { it.length in 1..5 })
    }

    @Test
    fun findersSitInThreeCorners() {
        assertEquals(listOf(Cell(0, 0), Cell(n - 7, 0), Cell(0, n - 7)), marks().finders)
    }

    @Test
    fun faintMarksAreOnLightModulesOrInTheQuietZone() {
        val marks = marks()
        assertTrue(marks.light.all { !matrix[it.x, it.y] })
        assertTrue(marks.decoration.all { it.x !in 0 until n || it.y !in 0 until n })
        assertTrue(marks.decoration.all { it.x in -4 until n + 4 && it.y in -4 until n + 4 })
    }

    @Test
    fun sameSeedGivesSameLayout() {
        val first = marks(seed = 7)
        val second = marks(seed = 7)
        assertEquals(first.runs, second.runs)
        assertEquals(first.blobs, second.blobs)
        assertEquals(first.decoration, second.decoration)
    }

    @Test
    fun usesBothPillDirectionsAndSomeShapes() {
        val layouts = (1..20).map { marks(it) }
        assertTrue(layouts.all { marks -> marks.runs.any { it.horizontal && it.length > 1 } }, "horizontal")
        assertTrue(layouts.all { marks -> marks.runs.any { !it.horizontal && it.length > 1 } }, "vertical")
        assertTrue(layouts.count { it.blobs.isNotEmpty() } > 10, "blobs")
    }

    private fun encode(content: String): BitMatrix =
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
}
