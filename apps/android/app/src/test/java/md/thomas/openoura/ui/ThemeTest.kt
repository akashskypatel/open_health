package md.thomas.openoura.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Smoke test over the Oura type scale (design spec section 2). The styles are pure
 * objects, so this pins the scale without touching a composable or a screen.
 */
class ThemeTest {

    @Test
    fun `score number is Inter Light 64sp`() {
        assertEquals(64.sp, ObsText.scoreNumber.fontSize)
        assertEquals(FontWeight.Light, ObsText.scoreNumber.fontWeight)
        assertEquals(64.sp, ObsText.scoreNumber.lineHeight)
    }

    @Test
    fun `band word is 15sp SemiBold 12em tracking`() {
        assertEquals(15.sp, ObsText.scoreBand.fontSize)
        assertEquals(FontWeight.SemiBold, ObsText.scoreBand.fontWeight)
        assertEquals(1.8.sp, ObsText.scoreBand.letterSpacing)
    }

    @Test
    fun `eyebrow is 11sp SemiBold 14em tracking`() {
        assertEquals(11.sp, ObsText.eyebrow.fontSize)
        assertEquals(FontWeight.SemiBold, ObsText.eyebrow.fontWeight)
        assertEquals(1.54.sp, ObsText.eyebrow.letterSpacing)
    }

    @Test
    fun `display serif is Source Serif 4 26sp Regular`() {
        assertEquals(26.sp, ObsText.displaySerif.fontSize)
        assertEquals(FontWeight.Normal, ObsText.displaySerif.fontWeight)
    }

    @Test
    fun `body is 155sp with 145 line height`() {
        assertEquals(15.5.sp, ObsText.body.fontSize)
        assertEquals(22.5.sp, ObsText.body.lineHeight)
    }

    @Test
    fun `tile value is 19sp and tile label is the eyebrow style`() {
        assertEquals(19.sp, ObsText.tileValue.fontSize)
        assertEquals(FontWeight.Normal, ObsText.tileValue.fontWeight)
        assertEquals(ObsText.eyebrow, ObsText.tileLabel)
    }
}
