package my.passman.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QrContrastTest {
    private val ground = Color(0xFFE6E0E9)

    @Test
    fun contrast_spansOneToTwentyOne() {
        assertEquals(21f, contrast(Color.Black, Color.White), 0.01f)
        assertEquals(1f, contrast(ground, ground), 0.01f)
    }

    @Test
    fun darkEnoughOn_leavesDarkColorsAlone() {
        val slate = Color(0xFF322F35)
        assertEquals(slate, slate.darkEnoughOn(ground))
    }

    @Test
    fun darkEnoughOn_darkensLightAccents() {
        // Accents a wallpaper might give a dark theme's inverse primary: purple, yellow, light green.
        listOf(Color(0xFF6750A4), Color(0xFFB0A000), Color(0xFF8BD48B)).forEach { accent ->
            val mark = accent.darkEnoughOn(ground)
            assertTrue(contrast(mark, ground) >= QR_MIN_CONTRAST, "$accent became $mark")
        }
    }

    @Test
    fun darkEnoughOn_keepsTheHue() {
        val mark = Color(0xFF6750A4).darkEnoughOn(ground)
        assertTrue(mark.blue > mark.green && mark.red > mark.green, "$mark")
    }

    @Test
    fun lightEnoughForGround_lightensDarkGrounds() {
        assertTrue(Color(0xFF8A8590).lightEnoughForGround().luminance() >= QR_MIN_GROUND_LUMINANCE)
        assertEquals(ground, ground.lightEnoughForGround())
    }
}
