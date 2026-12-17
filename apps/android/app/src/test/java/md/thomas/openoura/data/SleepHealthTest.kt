package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Long-term sleep health: windowing, typical score, trend direction, band labels and
 * the accumulating (thin-history) state. Pure aggregation over nightly scores.
 */
class SleepHealthTest {

    private fun scored(ymd: String, score: Int?) = NightRow(
        ymd = ymd,
        inBedH = 8.0,
        sleepScore = score?.let { SleepScore(it.toDouble()) },
    )

    /** 14 nights ending 2026-11-14, scores rising from 60 to 80. */
    private fun risingHistory(): List<NightRow> = (1..14).map { i ->
        scored("2026-11-%02d".format(i), 58 + i)
    }

    @Test
    fun `typical score is the window median`() {
        val o = SleepHealth.overview(risingHistory(), null)
        assertEquals(14, o.scoredNights)
        // scores 59..72 → median (65+66)/2 = 65.5 → 65
        assertEquals(65, o.typicalScore)
        assertEquals(14, o.windowNights)
    }

    @Test
    fun `trend compares the halves`() {
        val o = SleepHealth.overview(risingHistory(), null)
        // earlier half 59..65 (median 62), recent half 66..72 (median 69) → +7
        assertEquals(7.0, o.trend!!, 0.01)
    }

    @Test
    fun `bands follow the typical score and regularity`() {
        val good = (1..10).map { scored("2026-11-%02d".format(it), 85) }
        assertEquals("Looking good", SleepHealth.overview(good, null).band)
        // ...unless the schedule is irregular, even at a good score
        val irregular = SleepRegularity.Rating("Irregular", 90, 90, 10)
        assertEquals("Mixed", SleepHealth.overview(good, irregular).band)
        val mid = (1..10).map { scored("2026-11-%02d".format(it), 70) }
        assertEquals("Mixed", SleepHealth.overview(mid, null).band)
        val low = (1..10).map { scored("2026-11-%02d".format(it), 50) }
        assertEquals("Needs attention", SleepHealth.overview(low, null).band)
    }

    @Test
    fun `fewer than three scored nights accumulates without a band`() {
        val thin = listOf(scored("2026-11-13", 70), scored("2026-11-14", null))
        val o = SleepHealth.overview(thin, null)
        assertNull(o.band)
        assertNull(o.trend)
        assertEquals(1, o.scoredNights)
        assertEquals(70, o.typicalScore)
    }

    @Test
    fun `nights outside the window do not count`() {
        val nights = risingHistory() + listOf(
            scored("2026-09-01", 10), scored("2026-09-02", 12), scored("2026-09-03", 14),
        )
        val o = SleepHealth.overview(nights, null)
        assertEquals(14, o.scoredNights) // the September nights are outside 14 days
        assertEquals(65, o.typicalScore)
    }

    @Test
    fun `a window with nothing scored reports no typical`() {
        val o = SleepHealth.overview(listOf(scored("2026-11-14", null)), null)
        assertNull(o.typicalScore)
        assertNull(o.band)
        assertEquals(0, o.scoredNights)
    }
}