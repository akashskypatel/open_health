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
            // start_unix = 0 anchors the hypnogram on the lanes' 0-based unix-minute axis.
            startUnix = 0L,
            seriesT = NightTimedSeries(
                hr = listOf(listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(360.0, 62.0)), // one gap
            ),
        )
        val win = NightWindow(0, 480, 480) // 8h night → 120s buckets
        // 1 hypnogram gap [0.5,1.0] + 1 timed gap [2.0,6.0] = 2 (disjoint on one axis).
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

    // ── mergeGapWindows (ticket 34 follow-up 2) ─────────────────────────────

    @Test
    fun `overlapping windows from two lanes coalesce into one gap`() {
        // hr gap [2,6] min, hrv gap [4,8] min — hrv starts inside hr's window → one merged gap.
        val night = NightRow(
            fullStages = listOf(1, 2, 3), // no hypnogram gaps
            seriesT = NightTimedSeries(
                hr = listOf(listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(360.0, 62.0)),
                hrv = listOf(listOf(0.0, 500.0), listOf(120.0, 501.0), listOf(240.0, 502.0), listOf(480.0, 503.0)),
            ),
        )
        val win = NightWindow(0, 480, 480) // 120s buckets
        val gaps = overnightGaps(night, win)
        assertEquals(1, gaps.size)
        assertEquals(2.0, gaps[0].startMinute, 1e-6)
        assertEquals(8.0, gaps[0].endMinute, 1e-6)
    }

    @Test
    fun `adjacent windows coalesce`() {
        val merged = mergeGapWindows(listOf(SignalGap(0.0, 2.0), SignalGap(2.0, 4.0)))
        assertEquals(1, merged.size)
        assertEquals(0.0, merged[0].startMinute, 1e-6)
        assertEquals(4.0, merged[0].endMinute, 1e-6)
    }

    @Test
    fun `separate windows stay separate`() {
        val merged = mergeGapWindows(listOf(SignalGap(0.0, 2.0), SignalGap(5.0, 7.0)))
        assertEquals(2, merged.size)
    }

    // ── single-axis union (ticket 34 follow-up 3) ───────────────────────────

    @Test
    fun `hypnogram and lane windows on one axis coalesce into one gap`() {
        // start_unix/60 = 100000; hypnogram epoch 2 unclassified → [100001, 100001.5];
        // the hr lane's gap [100001, 100002] overlaps it → one merged window.
        val night = NightRow(
            startUnix = 6000000L,
            endUnix = 6006000L, // a 100-min night
            fullStages = listOf(1, 2, 0, 3),
            seriesT = NightTimedSeries(
                hr = listOf(
                    listOf(6000000.0, 60.0), listOf(6000030.0, 61.0),
                    listOf(6000060.0, 62.0), listOf(6000120.0, 63.0),
                ),
            ),
        )
        val win = NightWindow(0, 100, 100) // 25s buckets → 37.5s threshold
        val gaps = overnightGaps(night, win)
        assertEquals(1, gaps.size)
        assertEquals(100001.0, gaps[0].startMinute, 1e-6)
        assertEquals(100002.0, gaps[0].endMinute, 1e-6)
    }

    @Test
    fun `the union never exceeds the night span`() {
        val night = NightRow(
            startUnix = 6000000L,
            endUnix = 6006000L, // a 100-min night
            fullStages = listOf(1, 2, 0, 3, 0, 0, 4),
            seriesT = NightTimedSeries(
                hr = listOf(listOf(6000000.0, 60.0), listOf(6000090.0, 61.0), listOf(6000180.0, 62.0)),
                hrv = listOf(listOf(6000000.0, 500.0), listOf(6000120.0, 501.0), listOf(6000240.0, 502.0)),
            ),
        )
        val win = NightWindow(0, 100, 100)
        val gaps = overnightGaps(night, win)
        val totalMin = gaps.sumOf { it.endMinute - it.startMinute }
        assertTrue(totalMin <= 100.0 + 1e-6)
    }
}