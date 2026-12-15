package my.passman.favicon

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class IconBackdropTest {
    @Test
    fun filledSquare_bringsItsOwnBackground() {
        val icon = image { _, _ -> ORANGE }

        assertEquals(IconBackdrop.Own(ORANGE), IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun roundedSquare_bringsItsOwnBackground_despiteClearCorners() {
        val radius = SIZE / 5
        val icon =
            image { x, y ->
                val dx = maxOf(radius - x, x - (SIZE - 1 - radius), 0)
                val dy = maxOf(radius - y, y - (SIZE - 1 - radius), 0)
                if (dx * dx + dy * dy > radius * radius) CLEAR else ORANGE
            }

        assertEquals(IconBackdrop.Own(ORANGE), IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun markOnTransparency_getsTheLightBackdrop() {
        val icon = image { x, y -> if (x in 8..23 && y in 8..23) BLACK else CLEAR }

        assertEquals(IconBackdrop.Light, IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun clearOutermostPixel_isOverlooked() {
        val icon = image { x, y -> if (x == 0 || y == 0 || x == SIZE - 1 || y == SIZE - 1) CLEAR else ORANGE }

        assertEquals(IconBackdrop.Own(ORANGE), IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun edgeOpaqueOnlyInPlaces_getsTheLightBackdrop() {
        // A wide mark touching the left and right edges only, as some wordmarks do.
        val icon = image { _, y -> if (y in 12..19) BLACK else CLEAR }

        assertEquals(IconBackdrop.Light, IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun ownBackground_isTheAverageOfItsEdge_andOpaque() {
        val icon = image { x, _ -> if (x < SIZE / 2) RED else BLUE }

        assertEquals(IconBackdrop.Own(0xFF7F007F.toInt()), IconBackdrop.of(SIZE, SIZE, icon))
    }

    @Test
    fun tinyImage_getsTheLightBackdrop() {
        assertEquals(IconBackdrop.Light, IconBackdrop.of(4, 4, IntArray(16) { ORANGE }))
    }

    @Test
    fun pixelCountMustMatchTheSize() {
        assertThrows<IllegalArgumentException> { IconBackdrop.of(SIZE, SIZE, IntArray(10)) }
    }

    private fun image(pixel: (x: Int, y: Int) -> Int) = IntArray(SIZE * SIZE) { pixel(it % SIZE, it / SIZE) }

    private companion object {
        const val SIZE = 32
        const val CLEAR = 0x00000000
        val ORANGE = 0xFFFF9900.toInt()
        val BLACK = 0xFF000000.toInt()
        val RED = 0xFFFF0000.toInt()
        val BLUE = 0xFF0000FF.toInt()
    }
}
