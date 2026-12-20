package my.passman.ui.components

import com.google.zxing.common.BitMatrix
import kotlin.random.Random

/** The 7×7 finder squares in three corners, which scanners locate the code by. */
private const val FINDER = 7

/** A finder with the light separator around it, kept clear of faint marks. */
private const val FINDER_AREA = FINDER + 1

private const val MAX_RUN = 5
private const val BLOB_CHANCE = 0.3f
private const val ACCENT_CHANCE = 0.22f
private const val SECOND_ACCENT_CHANCE = 0.08f
private const val DECORATION_CHANCE = 0.3f

internal data class Cell(
    val x: Int,
    val y: Int,
)

/** Which of the code's colors a mark takes. */
internal enum class Tone { MAIN, ACCENT, SECOND_ACCENT }

/** Dark modules side by side, drawn as one pill; a [length] of one is a dot. */
internal data class Run(
    val x: Int,
    val y: Int,
    val length: Int,
    val horizontal: Boolean,
    val tone: Tone,
)

/** A 2×2 block of dark modules drawn as one shape, the [shape]th of those [QrCode] has. */
internal data class Blob(
    val x: Int,
    val y: Int,
    val shape: Int,
    val tone: Tone,
)

/**
 * Where each part of a styled QR code goes, in modules from the code's top left corner.
 * Every dark module outside the finders is covered by exactly one run or blob, and no light one is.
 */
internal class QrMarks(
    val modules: Int,
    val finders: List<Cell>,
    val runs: List<Run>,
    val blobs: List<Blob>,
    /** Light modules, drawn faintly so the code reads as a grid. */
    val light: List<Cell>,
    /** Faint marks scattered in the quiet zone around the code, thinning out away from it. */
    val decoration: List<Cell>,
)

/**
 * Lays out [matrix] as marks. The same [seed] always gives the same layout, so the code does not
 * change its look each time it is drawn.
 */
internal fun qrMarks(
    matrix: BitMatrix,
    seed: Int,
    quietZone: Int,
    blobShapes: Int,
): QrMarks {
    val n = matrix.width
    val random = Random(seed)

    fun inFinder(
        x: Int,
        y: Int,
        size: Int,
    ) = (x < size && y < size) || (x >= n - size && y < size) || (x < size && y >= n - size)

    fun tone(): Tone {
        val roll = random.nextFloat()
        return when {
            roll < SECOND_ACCENT_CHANCE -> Tone.SECOND_ACCENT
            roll < SECOND_ACCENT_CHANCE + ACCENT_CHANCE -> Tone.ACCENT
            else -> Tone.MAIN
        }
    }

    val used = Array(n) { BooleanArray(n) }

    fun free(
        x: Int,
        y: Int,
    ) = x < n && y < n && matrix[x, y] && !used[y][x] && !inFinder(x, y, FINDER)

    // Shapes first, picked from all the 2×2 dark blocks: pills laid first would break most of them up.
    val blobs = mutableListOf<Blob>()
    if (blobShapes > 0) {
        val blocks = (0 until n - 1).flatMap { y -> (0 until n - 1).map { x -> Cell(x, y) } }
        blocks.shuffled(random).forEach { (x, y) ->
            if (free(x, y) && free(x + 1, y) && free(x, y + 1) && free(x + 1, y + 1) && random.nextFloat() < BLOB_CHANCE) {
                for (dy in 0..1) for (dx in 0..1) used[y + dy][x + dx] = true
                blobs += Blob(x, y, random.nextInt(blobShapes), tone())
            }
        }
    }
    val runs = mutableListOf<Run>()
    for (y in 0 until n) {
        for (x in 0 until n) {
            if (!free(x, y)) continue
            val across = generateSequence(1) { it + 1 }.takeWhile { it < MAX_RUN && free(x + it, y) }.count() + 1
            val down = generateSequence(1) { it + 1 }.takeWhile { it < MAX_RUN && free(x, y + it) }.count() + 1
            // Either way may win where both are open, so the pills do not all lie one way.
            val horizontal = if (across > 1 && down > 1) random.nextBoolean() else across > 1
            val length = if (horizontal) across else down
            for (i in 0 until length) {
                if (horizontal) used[y][x + i] = true else used[y + i][x] = true
            }
            runs += Run(x, y, length, horizontal, tone())
        }
    }

    val light =
        (0 until n).flatMap { y ->
            (0 until n).mapNotNull { x -> Cell(x, y).takeIf { !matrix[x, y] && !inFinder(x, y, FINDER_AREA) } }
        }
    val decoration =
        (-quietZone until n + quietZone).flatMap { y ->
            (-quietZone until n + quietZone).mapNotNull { x ->
                val distance = maxOf(-x, -y, x - n + 1, y - n + 1)
                val chance = DECORATION_CHANCE * (quietZone - distance) / quietZone
                Cell(x, y).takeIf { distance > 0 && random.nextFloat() < chance }
            }
        }
    val finders = listOf(Cell(0, 0), Cell(n - FINDER, 0), Cell(0, n - FINDER))
    return QrMarks(n, finders, runs, blobs, light, decoration)
}
