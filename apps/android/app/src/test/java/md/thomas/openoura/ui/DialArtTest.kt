package md.thomas.openoura.ui

import md.thomas.openoura.R
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 22 (dial-art-swap), re-scoped by ticket 27: the bed glyph and knob shine are vector
 * drawables converted from the user's bed.svg / sparkle.svg, and the time bar's center marker
 * still carries both. These pin that both resources exist; the old pill-box geometry went
 * away with the arc dial.
 */
class DialArtTest {

    @Test
    fun bedAndSparkleVectorsExist() {
        assertTrue(R.drawable.ic_bed != 0)
        assertTrue(R.drawable.ic_sparkle != 0)
    }
}