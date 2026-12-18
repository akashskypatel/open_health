package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.NightTimedSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Ticket 34 follow-up: the gap derivation behind the overnight-signals affordance. Pure
// helpers in Polysomnograph.kt — the union of the time-true series_t lanes' sample gaps
// and the hypnogram's unclassified epochs.

class GapDerivationTest {

    // ── timedLaneGaps ───────────────────────────────────────────────────────

    @Test
    fun `dense timed lane has no gaps`() {
        // Bucket width 120s; points exactly one bucket apart.
        val points = listOf(
            listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(240.0, 62.0), listOf(360.0, 63.0),
        )
        assertTrue(timedLaneGaps(points, 120.0).isEmpty())
    }

    @Test
    fun `a missing bucket is one gap spanning the two samples`() {
        // Points at 0, 120, then a missing bucket, then 360 (240s apart > 1.5×120).
        val points = listOf(
            listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(360.0, 62.0),
        )
        val gaps = timedLaneGaps(points, 120.0)
        assertEquals(1, gaps.size)
        // Epoch-minute coordinates: (360-120)/60 = 4 min.
        assertEquals(4.0, gaps[0].endMinute - gaps[0].startMinute, 1e-6)
    }

    @Test
    fun `fewer than two points yield no gaps`() {
        assertTrue(timedLaneGaps(listOf(listOf(0.0, 60.0)), 120.0).isEmpty())
    }

    // ── hypnogramGaps ───────────────────────────────────────────────────────

    @Test
    fun `fully classified hypnogram has no gaps`() {
        assertTrue(hypnogramGaps(listOf(1, 2, 3, 4, 2), 0.0).isEmpty())
    }

    @Test
    fun `an unclassified run is one gap of its epoch length`() {
        // Epochs are 30s = 0.5 min; epochs 2..3 unclassified → [1.0, 2.0] min.
        val gaps = hypnogramGaps(listOf(1, 2, 0, 0, 3), 0.0)
        assertEquals(1, gaps.size)
        assertEquals(1.0, gaps[0].startMinute, 1e-6)
        assertEquals(2.0, gaps[0].endMinute, 1e-6)
    }

    @Test
    fun `multiple unclassified runs yield multiple gaps`() {
        assertEquals(3, hypnogramGaps(listOf(0, 1, 0, 2, 0, 0), 0.0).size)
    }

    @Test
    fun `a trailing unclassified run is closed at the end`() {
        val gaps = hypnogramGaps(listOf(1, 0), 10.0)
        assertEquals(1, gaps.size)
        assertEquals(10.5, gaps[0].startMinute, 1e-6)
        assertEquals(11.0, gaps[0].endMinute, 1e-6)
    }

    // ── overnightGaps ───────────────────────────────────────────────────────

    @Test
    fun `overnight gaps union timed lanes and hypnogram epochs`() {
        val night = NightRow(
            // fullStages (not stages) so reportStages() skips the smoothing pass.
            fullStages = listOf(1, 0, 2), // one unclassified epoch → a hypnogram gap
            seriesT = NightTimedSeries(
                hr = listOf(listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(360.0, 62.0)), // one gap
            ),
        )
        val win = NightWindow(0, 480, 480) // 8h night → 120s buckets
        // 1 hypnogram gap + 1 timed gap = 2.
        assertEquals(2, overnightGaps(night, win).size)
    }

    @Test
    fun `a clean night has no gaps`() {
        val night = NightRow(
            fullStages = listOf(1, 2, 3, 4),
            seriesT = NightTimedSeries(
                hr = listOf(listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(240.0, 62.0)),
            ),
        )
        val win = NightWindow(0, 480, 480)
        assertTrue(overnightGaps(night, win).isEmpty())
    }
}