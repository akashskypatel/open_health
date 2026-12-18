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

    // ── hypnogramGaps (interior-only, ticket 42) ────────────────────────────

    @Test
    fun `fully classified hypnogram has no gaps`() {
        assertTrue(hypnogramGaps(listOf(1, 2, 3, 4, 2), 0.0).isEmpty())
    }

    @Test
    fun `an interior unclassified run is one gap of its epoch length`() {
        // Epochs are 30s = 0.5 min; epochs 2..3 unclassified, strictly between classified
        // epochs → [1.0, 2.0] min.
        val gaps = hypnogramGaps(listOf(1, 2, 0, 0, 3), 0.0)
        assertEquals(1, gaps.size)
        assertEquals(1.0, gaps[0].startMinute, 1e-6)
        assertEquals(2.0, gaps[0].endMinute, 1e-6)
    }

    @Test
    fun `a leading unclassified run is coverage, not a gap`() {
        // Epochs 0..1 unclassified BEFORE the first classified epoch → coverage, no gaps.
        assertTrue(hypnogramGaps(listOf(0, 0, 1, 2), 0.0).isEmpty())
    }

    @Test
    fun `a trailing unclassified run is coverage, not a gap`() {
        // Epoch 1 unclassified AFTER the last classified epoch → coverage, no gaps.
        assertTrue(hypnogramGaps(listOf(1, 0), 10.0).isEmpty())
    }

    @Test
    fun `multiple interior unclassified runs yield multiple gaps`() {
        // Two unclassified runs strictly between classified epochs → two gaps.
        val gaps = hypnogramGaps(listOf(1, 0, 2, 0, 3), 0.0)
        assertEquals(2, gaps.size)
        assertEquals(0.5, gaps[0].startMinute, 1e-6)
        assertEquals(1.0, gaps[0].endMinute, 1e-6)
        assertEquals(1.5, gaps[1].startMinute, 1e-6)
        assertEquals(2.0, gaps[1].endMinute, 1e-6)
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

    // ── ticket 41: time-true lane drawing (point→x mapping + segment splitting) ──

    @Test
    fun `timedLanePoints maps unix minutes onto the night window fractions`() {
        // Anchor at unix-minute 1000, a 600-min window: unix-min 1000 → 0.0, 1600 → 1.0.
        val points = listOf(listOf(60000.0, 60.0), listOf(96000.0, 61.0))
        val pts = timedLanePoints(points, 1000.0, 600.0)
        assertEquals(2, pts.size)
        assertEquals(0.0, pts[0].minute, 1e-6)
        assertEquals(1.0, pts[1].minute, 1e-6)
        assertEquals(60.0, pts[0].value, 1e-6)
    }

    @Test
    fun `timedGapFractions maps gap windows onto the same plot axis`() {
        // Anchor 1000, 600-min window; a gap at unix-min [1100, 1200] → fractions [1/6, 1/3].
        val gaps = timedGapFractions(listOf(SignalGap(1100.0, 1200.0)), 1000.0, 600.0)
        assertEquals(1, gaps.size)
        assertEquals(100.0 / 600.0, gaps[0].startMinute, 1e-6)
        assertEquals(200.0 / 600.0, gaps[0].endMinute, 1e-6)
    }

    @Test
    fun `a clean timed lane is one continuous run`() {
        // Anchor 0, 480-min window, 120s buckets; points one bucket apart → no gaps.
        val points = listOf(
            listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(240.0, 62.0), listOf(360.0, 63.0),
        )
        val gaps = timedLaneGaps(points, 120.0)
        assertTrue(gaps.isEmpty())
        val runs = timedLaneRuns(points, gaps, 0.0, 480.0)
        assertEquals(1, runs.size)
        assertEquals(4, runs[0].size)
    }

    @Test
    fun `a gappy timed lane breaks into one run per gap`() {
        // Anchor 0, 480-min window, 120s buckets. Points at unix-s 0,120,240 then a jump to 1200.
        val points = listOf(
            listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(240.0, 62.0),
            listOf(1200.0, 63.0), listOf(1320.0, 64.0),
        )
        val gaps = timedLaneGaps(points, 120.0) // one gap: unix-min [4, 20]
        assertEquals(1, gaps.size)
        val runs = timedLaneRuns(points, gaps, 0.0, 480.0)
        assertEquals(2, runs.size) // the gap splits the lane into two runs
        // The break lands at the gap: run 1 ends before the window, run 2 starts at/after it.
        assertTrue(runs[0].last().minute < gaps[0].startMinute / 480.0)
        assertTrue(runs[1].first().minute >= gaps[0].endMinute / 480.0 - 1e-9)
    }

    @Test
    fun `the lane's breaks match the gaps the icon reports`() {
        // Single source of truth: two isolated gaps → the icon reports 2, the lane breaks into 3.
        val points = listOf(
            listOf(0.0, 60.0), listOf(120.0, 61.0),        // run A
            listOf(600.0, 62.0), listOf(720.0, 63.0),      // gap 1: unix-min [2, 10]; run B
            listOf(1500.0, 64.0), listOf(1620.0, 65.0),    // gap 2: unix-min [12, 25]; run C
        )
        val gaps = timedLaneGaps(points, 120.0)
        assertEquals(2, gaps.size)
        val runs = timedLaneRuns(points, gaps, 0.0, 480.0)
        assertEquals(gaps.size + 1, runs.size) // one more run than gaps
    }

    // ── ticket 42: coverage window + bounded copy ───────────────────────────

    @Test
    fun `signalCoverageWindow spans the earliest first to latest last sample`() {
        val night = NightRow(
            seriesT = NightTimedSeries(
                hr = listOf(listOf(600.0, 60.0), listOf(1200.0, 61.0)),      // unix-min [10, 20]
                motion = listOf(listOf(300.0, 1.0), listOf(1800.0, 2.0)),    // unix-min [5, 30]
            ),
        )
        val cov = signalCoverageWindow(night)
        assertEquals(5.0, cov!!.first, 1e-6)  // earliest first sample (motion @ unix-min 5)
        assertEquals(30.0, cov!!.second, 1e-6) // latest last sample (motion @ unix-min 30)
    }

    @Test
    fun `signalCoverageWindow is null without series_t`() {
        assertTrue(signalCoverageWindow(NightRow()) == null)
    }

    @Test
    fun `the gap total is bounded by the coverage window`() {
        // Interior gaps live inside the sampling window, so their merged total can never
        // exceed the coverage span — the honesty the coverage line promises.
        val night = NightRow(
            startUnix = 0L,
            endUnix = 480 * 60L, // an 8h night
            fullStages = listOf(1, 2, 3, 4), // clean hypnogram → no staging gaps
            seriesT = NightTimedSeries(
                hr = listOf(
                    listOf(0.0, 60.0), listOf(120.0, 61.0), listOf(240.0, 62.0), // dense
                    listOf(1200.0, 63.0), listOf(1320.0, 64.0),                  // gap [4, 20]
                    listOf(2400.0, 65.0), listOf(2520.0, 66.0),                  // gap [22, 40]
                ),
            ),
        )
        val win = NightWindow(0, 480, 480)
        val gaps = overnightGaps(night, win)
        val cov = signalCoverageWindow(night)
        assertTrue(cov != null)
        val totalMin = gaps.sumOf { it.endMinute - it.startMinute }
        assertTrue(
            "gap total $totalMin exceeds coverage span ${cov!!.second - cov!!.first}",
            totalMin <= cov!!.second - cov!!.first + 1e-6,
        )
    }

    @Test
    fun `unixMinuteClockLabel maps a unix minute onto the night clock`() {
        // Night starts 22:00 (win.a = 1320), anchor at unix-min 1000; a sample at unix-min
        // 1032 is 32 min into the night → 22:32 → "10:32 PM".
        val win = NightWindow(1320, 1800, 480)
        assertEquals("10:32 PM", unixMinuteClockLabel(1032.0, 1000.0, win))
    }
}