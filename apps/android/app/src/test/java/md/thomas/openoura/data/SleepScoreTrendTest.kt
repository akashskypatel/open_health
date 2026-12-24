package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Home sleep-score trend (redesign ticket 53): per-wake-morning aggregation, the
 * same-longest-night rule as the hero, honest gaps for unscored mornings, the calendar
 * window, and the empty cases. Pure — no clock, no context.
 */
class SleepScoreTrendTest {

    private fun night(ymd: String, score: Int?, inBedH: Double = 8.0, start: String? = null, end: String? = null) =
        NightRow(
            ymd = ymd,
            start = start,
            end = end,
            inBedH = inBedH,
            sleepScore = score?.let { SleepScore(it.toDouble()) },
        )

    @Test
    fun `one slot per calendar day with the score of its longest night`() {
        val got = sleepScoreTrend(
            listOf(
                night("2026-12-20", 74),
                night("2026-12-21", 51),
                night("2026-12-22", 66),
            ),
        )
        assertEquals(
            listOf("2026-12-20" to 74, "2026-12-21" to 51, "2026-12-22" to 66),
            got.map { it.date to it.score },
        )
    }

    @Test
    fun `an unscored night stays visible as a gap, not a skipped day`() {
        // The line must not connect Dec-20 to Dec-22 over the unscored Dec-21: the chart
        // draws segments only between adjacent non-null scores, so a null here is the fix.
        val got = sleepScoreTrend(
            listOf(night("2026-12-20", 74), night("2026-12-21", null), night("2026-12-22", 66)),
        )
        assertEquals(listOf(74, null, 66), got.map { it.score })
    }

    @Test
    fun `two same-morning nights use the longest scored one, like the hero does`() {
        val nap = night("2026-12-22", 90, inBedH = 1.0)
        val main = night("2026-12-21", 55, inBedH = 8.0, start = "23:30", end = "07:15")
        val got = sleepScoreTrend(listOf(nap, main))
        // Both belong to the same day (the nap's date is Dec-22; the main night crossed
        // midnight into Dec-22). One slot, won by the 8 h night — the nap never doubles it.
        assertEquals(listOf("2026-12-22" to 55), got.map { it.date to it.score })
    }

    @Test
    fun `a cross-midnight night is plotted on the morning you woke`() {
        val got = sleepScoreTrend(listOf(night("2026-12-21", 60, start = "23:15", end = "06:40")))
        assertEquals("2026-12-22", got.single().date)
    }

    @Test
    fun `the window keeps the last 14 calendar days of the span`() {
        val nights = (1..25).map { i -> night("2026-11-%02d".format(i), 50 + i % 30) }
        val got = sleepScoreTrend(nights, maxDays = 14)
        assertEquals(14, got.size)
        assertEquals("2026-11-12", got.first().date)
        assertEquals("2026-11-25", got.last().date)
    }

    @Test
    fun `unscored history yields nothing and a single day renders nothing`() {
        assertEquals(0, sleepScoreTrend(listOf(night("2026-12-21", null))).size)
        assertEquals(0, sleepScoreTrend(emptyList()).size)
        // One night only → one slot; the card itself refuses to draw below two slots.
        val one = sleepScoreTrend(listOf(night("2026-12-21", 70)))
        assertEquals(1, one.size)
        assertEquals(70, one.single().score)
    }

    @Test
    fun `the scored slot carries the night's id for navigation`() {
        val n = night("2026-12-21", 70, start = "23:00", end = "07:00")
        val slot = sleepScoreTrend(listOf(n)).first { it.date == "2026-12-22" }
        assertEquals(n.id, slot.scoredNightId)
    }
}
