package md.thomas.openoura.ui

import androidx.compose.ui.unit.dp
import md.thomas.openoura.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 22 (dial-art-swap): the dial's bed glyph and knob shine are vector drawables
 * converted from the user's bed.svg / sparkle.svg, so the old drawn-glyph geometry tests
 * are gone; these pin that both resources exist and that the pill box the bed glyph sits
 * in is unchanged by the swap (a future dial resize must be deliberate).
 */
class DialArtTest {

    @Test
    fun bedAndSparkleVectorsExist() {
        assertTrue(R.drawable.ic_bed != 0)
        assertTrue(R.drawable.ic_sparkle != 0)
    }

    @Test
    fun pillBoxUnchangedByTheSwap() {
        assertEquals(40.dp, DIAL_PILL_WIDTH)
        assertEquals(30.dp, DIAL_PILL_HEIGHT)
        assertEquals(16.dp, DIAL_BED_GLYPH_SIZE)
    }
}