package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers behind the ticket-9 narrative grammar: the breathing bucket headline,
 * the disturbances-timeline tick positions, and the sleep-health sub-chip rule.
 */
class BreathNarrativeTest {

    @Test
    fun `bucket maps to the serif headline`() {
        assertEquals("Steady", breathHeadline("none"))
        assertEquals("Mostly steady", breathHeadline("few"))
        assertEquals("Mostly steady", breathHeadline("occasional"))
        assertEquals("Varied", breathHeadline("frequent"))
        // Unknown or missing buckets fall back to the conservative middle.
        assertEquals("Mostly steady", breathHeadline(null))
        assertEquals("Mostly steady", breathHeadline("something-new"))
    }

    @Test
    fun `dot fractions spread disturbed windows evenly across the axis`() {
        val dots = breathDotFractions(3, 96)
        assertEquals(3, dots.size)
        assertTrue(dots.all { it in 0f..1f })
        assertTrue("ascending: $dots", dots.zipWithNext().all { (a, b) -> b > a })
        assertEquals(0.005f, dots[0], 0.01f)
        assertEquals(0.34f, dots[1], 0.01f)
        assertEquals(0.67f, dots[2], 0.01f)
    }

    @Test
    fun `dot fractions cover the degenerate cases`() {
        assertEquals(emptyList<Float>(), breathDotFractions(0, 96))
        assertEquals(emptyList<Float>(), breathDotFractions(5, 0))
        assertEquals(emptyList<Float>(), breathDotFractions(-1, 10))
        // One disturbed window sits mid-window.
        assertEquals(listOf(0.05f), breathDotFractions(1, 10))
        // Every window disturbed: ticks at every window centre.
        val all = breathDotFractions(96, 96)
        assertEquals(96, all.size)
        assertEquals(0.005f, all.first(), 0.001f)
        assertEquals(0.995f, all.last(), 0.001f)
        // More disturbed than windows (contract violation) clamps to the window count.
        assertEquals(3, breathDotFractions(10, 3).size)
    }

    @Test
    fun `typical-score chip needs enough scored nights`() {
        assertTrue(SleepHealth.typicalChipVisible(SleepHealth.MIN_SCORED_NIGHTS))
        assertTrue(SleepHealth.typicalChipVisible(10))
        assertFalse(SleepHealth.typicalChipVisible(SleepHealth.MIN_SCORED_NIGHTS - 1))
        assertFalse(SleepHealth.typicalChipVisible(0))
    }
}