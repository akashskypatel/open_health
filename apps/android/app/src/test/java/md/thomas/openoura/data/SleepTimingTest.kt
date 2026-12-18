package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The ideal-bedtime heuristic: circular wake median, need resolution, nap exclusion,
 * 15-minute rounding, and the thin-history contract. Pure functions.
 */
class SleepTimingTest {

    private fun night(end: String, inBedH: Double) = NightRow(end = end, inBedH = inBedH)

    @Test
    fun `circular median treats times across midnight as neighbours`() {
        // 23:30, 23:50, 00:30 — anchored at noon these are 690, 710, 750 → median 710 = 23:50
        assertEquals(23 * 60 + 50, IdealBedtime.circularMedian(listOf(23 * 60 + 30, 23 * 60 + 50, 30)))
        // 23:50 vs 00:10 are 20 minutes apart, not 23h40m: median of the pair sits between
        val med = IdealBedtime.circularMedian(listOf(23 * 60 + 50, 10))
        assertEquals(10, med) // upper median of the two shifted values
    }

    @Test
    fun `recommendation subtracts need and latency from typical wake, on a 15-min grid`() {
        // wake 07:15, one main night in bed 9.0 h → need proxy 9.0 h
        // 07:15 − 9h − 15min = 22:00 exactly
        val rec = IdealBedtime.recommend(listOf(night("07:15", 9.0)))!!
        assertEquals(22 * 60, rec.bedtimeMin)
        assertEquals(21 * 60, rec.windDownMin)
        assertEquals(1, rec.nightsUsed)
        assertEquals(9.0, rec.needH, 1e-9)
        assertEquals(7 * 60 + 15, rec.wakeMin)
    }

    @Test
    fun `a valid sleep-debt need overrides the in-bed proxy`() {
        val rec = IdealBedtime.recommend(listOf(night("07:15", 9.0)), needHOverride = 8.0)!!
        // 07:15 − 8h − 15min = 23:00
        assertEquals(23 * 60, rec.bedtimeMin)
        assertEquals(8.0, rec.needH, 1e-9)
    }

    @Test
    fun `rounds to the nearest 15 minutes and wraps past midnight`() {
        // wake 06:07, need 7.5 h → raw = 367 − 450 − 15 = −98 min
        // → round(−98/15)·15 = −105 → wrapped = 1335 = 22:15
        val rec = IdealBedtime.recommend(listOf(night("06:07", 7.5)))!!
        assertEquals(22 * 60 + 15, rec.bedtimeMin)
    }

    @Test
    fun `naps do not count and thin history degrades honestly`() {
        // only a nap → no recommendation
        assertNull(IdealBedtime.recommend(listOf(night("13:30", 1.0))))
        // naps mixed with one main night → recommendation from the main night only
        val rec = IdealBedtime.recommend(
            listOf(night("13:30", 1.0), night("07:00", 8.0), night("14:00", 0.5))
        )!!
        assertEquals(1, rec.nightsUsed)
        // no parseable wake times → null
        assertNull(IdealBedtime.recommend(listOf(NightRow(inBedH = 8.0))))
    }

    @Test
    fun `median wake across nights is circular`() {
        // wakes 07:30, 07:00, 23:50 → shifted 1170, 1140, 710 → sorted 710, 1140, 1170
        // → median 1140 → 07:00
        val rec = IdealBedtime.recommend(
            listOf(night("07:30", 8.0), night("07:00", 8.0), night("23:50", 8.0))
        )!!
        assertEquals(7 * 60, rec.wakeMin)
        assertEquals(3, rec.nightsUsed)
    }

    @Test
    fun `minuteOfDay parses and rejects`() {
        assertEquals(1335, IdealBedtime.minuteOfDay("22:15"))
        assertNull(IdealBedtime.minuteOfDay(null))
        assertNull(IdealBedtime.minuteOfDay("22:15:00"))
        assertNull(IdealBedtime.minuteOfDay("25:00"))
        assertNull(IdealBedtime.minuteOfDay("ab:cd"))
    }
}