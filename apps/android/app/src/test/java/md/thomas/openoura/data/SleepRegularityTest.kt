package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Schedule-consistency rating: circular dispersion maths (midnight wrap matters),
 * band boundaries, nap exclusion, windowing and the thin-history contract.
 */
class SleepRegularityTest {

    private fun night(ymd: String, start: String, end: String, inBedH: Double = 8.0) =
        NightRow(ymd = ymd, start = start, end = end, inBedH = inBedH)

    @Test
    fun `circular sd treats times across midnight as neighbours`() {
        // 23:50, 00:10, 00:00 → shifted 710, 730, 720 → mean 720, sd ≈ 8.
        // Measured linearly these times are ~23h apart — the wrap is the point.
        val sd = SleepRegularity.circularSd(listOf(23 * 60 + 50, 10, 0))
        assertTrue("expected a small sd, got $sd", sd in 0..10)
    }

    @Test
    fun `a steady schedule rates optimal`() {
        val nights = (1..10).map {
            night("2026-11-%02d".format(it), "22:30", "06:30")
        }
        val r = SleepRegularity.rating(nights)!!
        assertEquals("Optimal", r.label)
        assertEquals(0, r.bedtimeSd)
        assertEquals(0, r.wakeSd)
        assertEquals(10, r.nights)
    }

    @Test
    fun `a drifting schedule rates irregular`() {
        val nights = listOf(
            night("2026-11-01", "21:00", "05:30"),
            night("2026-11-02", "23:30", "08:00"),
            night("2026-11-03", "00:30", "09:30"),
            night("2026-11-04", "22:00", "07:00"),
        )
        val r = SleepRegularity.rating(nights)!!
        assertEquals("Irregular", r.label)
        assertTrue(r.bedtimeSd > 60 || r.wakeSd > 60)
    }

    @Test
    fun `naps are excluded from the dispersion`() {
        val nights = listOf(
            night("2026-11-01", "22:30", "06:30"),
            night("2026-11-02", "22:30", "06:30"),
            night("2026-11-03", "22:30", "06:30"),
            night("2026-11-04", "13:00", "14:00", inBedH = 1.0), // nap
        )
        val r = SleepRegularity.rating(nights)!!
        assertEquals(3, r.nights)
        assertEquals("Optimal", r.label)
    }

    @Test
    fun `fewer than three main sleeps yields no rating`() {
        assertNull(SleepRegularity.rating(listOf(
            night("2026-11-01", "22:30", "06:30"),
            night("2026-11-02", "22:30", "06:30"),
        )))
        assertNull(SleepRegularity.rating(emptyList()))
    }

    @Test
    fun `the window keeps only the most recent nights`() {
        // 20 nights: the 6 oldest are wildly irregular; the window is the most recent
        // 14 main sleeps, so they must not drag the rating.
        val nights = (1..20).map { i ->
            if (i <= 6) night("2026-10-%02d".format(i), "18:00", "02:00")
            else night("2026-11-%02d".format(i - 6), "22:30", "06:30")
        }
        val r = SleepRegularity.rating(nights)!!
        assertEquals(SleepRegularity.WINDOW_DAYS, r.nights)
        assertEquals("Optimal", r.label)
    }
}