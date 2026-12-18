package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Ticket 27 (bedtime-bar): the tick-placement helper is pure; these pin the marker-at-center
 * property, linear hour spacing, and the window contents for 21:45 / 23:15 / 01:30 — the
 * midnight-crossing cases must have no gaps or duplicates.
 */
class BedtimeBarTest {

    // Density-1 numbers: 360px wide, 90px per hour → ±2 hours in view.
    private val width = 360f
    private val perHour = 90f
    private val center = width / 2f

    @Test
    fun `an hour landing on the bedtime sits exactly at center`() {
        // 22:00 → hour 22 is the bedtime itself: x == center, dayOffset 0.
        val ticks = hourTicks(22 * 60, width, perHour)
        val atCenter = ticks.first { it.label == "10" }
        assertEquals(center, atCenter.x, 1e-3f)
        assertEquals(0, atCenter.dayOffset)
    }

    @Test
    fun `hour spacing is linear`() {
        val ticks = hourTicks(21 * 60 + 45, width, perHour)
        for (i in 1 until ticks.size) {
            assertEquals(perHour, ticks[i].x - ticks[i - 1].x, 1e-3f)
        }
    }

    @Test
    fun `2145 window is 8-11 with 9 and 10 flanking the marker`() {
        val ticks = hourTicks(21 * 60 + 45, width, perHour)
        assertEquals(listOf("8", "9", "10", "11"), ticks.map { it.label })
        assertEquals(listOf(0, 0, 0, 0), ticks.map { it.dayOffset })
        // 9 left of center, 10 right of center — they flank the bed marker.
        assertTrue(ticks[1].x < center)
        assertTrue(ticks[2].x > center)
    }

    @Test
    fun `2315 window crosses midnight with 11 and 12 flanking`() {
        val ticks = hourTicks(23 * 60 + 15, width, perHour)
        assertEquals(listOf("10", "11", "12", "1"), ticks.map { it.label })
        // 23:00 same day; 00:00 and 01:00 are the next day.
        assertEquals(listOf(0, 0, 1, 1), ticks.map { it.dayOffset })
        assertTrue(ticks[1].x < center)
        assertTrue(ticks[2].x > center)
    }

    @Test
    fun `0130 window crosses midnight backwards with 12 and 1 flanking`() {
        val ticks = hourTicks(1 * 60 + 30, width, perHour)
        assertEquals(listOf("12", "1", "2", "3"), ticks.map { it.label })
        // 00:00..03:00 are all the bedtime's own day (23:00 falls off the left edge).
        assertEquals(listOf(0, 0, 0, 0), ticks.map { it.dayOffset })
        // The marker sits between 1 and 2 (bedtime 01:30 is half an hour past 1).
        assertTrue(ticks[1].x < center)
        assertTrue(ticks[2].x > center)
    }

    @Test
    fun `no duplicate hours in any window`() {
        for (min in listOf(21 * 60 + 45, 23 * 60 + 15, 1 * 60 + 30, 0, 12 * 60)) {
            val labels = hourTicks(min, width, perHour).map { it.label }
            assertEquals(labels.size, labels.distinct().size)
        }
    }

    // ── ticket 28: quarter-hour ticks ────────────────────────────────────────

    @Test
    fun `minor ticks sit on the quarter grid`() {
        val minors = minorTicks(21 * 60 + 45, width, perHour).sortedBy { it.x }
        assertTrue(minors.isNotEmpty())
        assertEquals(minors.size, minors.map { it.x }.distinct().size)
        for (i in 1 until minors.size) {
            val gap = minors[i].x - minors[i - 1].x
            // One quarter-step, or two when :45 is followed by the next hour's :15
            // (the :00 slot belongs to the hour ticks).
            assertTrue(abs(gap - perHour / 4f) < 1e-2 || abs(gap - perHour / 2f) < 1e-2)
        }
    }

    @Test
    fun `three minors sit between every pair of hour ticks`() {
        val hours = hourTicks(21 * 60 + 45, width, perHour)
        val minors = minorTicks(21 * 60 + 45, width, perHour).map { it.x }
        for (i in 0 until hours.size - 1) {
            for (k in 1..3) {
                val want = hours[i].x + k * perHour / 4f
                assertTrue(minors.any { abs(it - want) < 1e-2 })
            }
        }
    }

    @Test
    fun `midnight window minors stay clean`() {
        val minors = minorTicks(23 * 60 + 15, width, perHour).sortedBy { it.x }
        assertTrue(minors.isNotEmpty())
        assertEquals(minors.size, minors.map { it.x }.distinct().size)
        for (i in 1 until minors.size) {
            val gap = minors[i].x - minors[i - 1].x
            assertTrue(abs(gap - perHour / 4f) < 1e-2 || abs(gap - perHour / 2f) < 1e-2)
        }
    }
}