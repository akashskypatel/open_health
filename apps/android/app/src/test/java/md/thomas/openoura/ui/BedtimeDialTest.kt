package md.thomas.openoura.ui

import md.thomas.openoura.data.IdealBedtime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers behind the Today-home bedtime dial (ticket 4): arc geometry incl. the
 * midnight wrap, and the serif headline / wind-down / provenance copy. No Compose needed.
 */
class BedtimeDialTest {

    private fun rec(bedtimeMin: Int, windDownMin: Int, nights: Int) =
        IdealBedtime.Recommendation(bedtimeMin, windDownMin, nights, needH = 8.0, wakeMin = 6 * 60 + 30)

    // ── arc geometry ─────────────────────────────────────────────────────────

    @Test
    fun `arc ends and interior hours map linearly across the 180 degree sweep`() {
        assertEquals(200.0, arcAngleDeg(20 * 60).toDouble(), 1e-3)
        assertEquals(222.5, arcAngleDeg(21 * 60).toDouble(), 1e-3)
        assertEquals(245.0, arcAngleDeg(22 * 60).toDouble(), 1e-3)
        assertEquals(290.0, arcAngleDeg(0 * 60).toDouble(), 1e-3)
        assertEquals(380.0, arcAngleDeg(4 * 60).toDouble(), 1e-3)
    }

    @Test
    fun `arc wraps across midnight`() {
        // 23:00 is 180 min into the span; 02:00 is 360 min in.
        assertEquals(267.5, arcAngleDeg(23 * 60).toDouble(), 1e-3)
        assertEquals(335.0, arcAngleDeg(2 * 60).toDouble(), 1e-3)
        // Whole-day offsets and negatives normalize the same way.
        assertEquals(245.0, arcAngleDeg(22 * 60 + 1440).toDouble(), 1e-3)
        assertEquals(267.5, arcAngleDeg(-60).toDouble(), 1e-3)
    }

    @Test
    fun `arc band fades to zero across the outer fade fraction at both ends`() {
        assertEquals(0f, arcFadeAlpha(0f), 1e-6f)
        assertEquals(0.5f, arcFadeAlpha(ARC_END_FADE / 2f), 1e-6f)
        assertEquals(1f, arcFadeAlpha(ARC_END_FADE), 1e-6f)
        assertEquals(1f, arcFadeAlpha(0.5f), 1e-6f)
        assertEquals(1f, arcFadeAlpha(1f - ARC_END_FADE), 1e-6f)
        assertEquals(0.5f, arcFadeAlpha(1f - ARC_END_FADE / 2f), 1e-6f)
        assertEquals(0f, arcFadeAlpha(1f), 1e-6f)
    }

    @Test
    fun `times outside the evening span clamp to the nearer arc end`() {
        // 19:00 is 60 min before the span starts → start end; 05:00 is 60 min past the
        // end → end end; noon is equidistant and takes the end.
        assertEquals(200.0, arcAngleDeg(19 * 60).toDouble(), 1e-3)
        assertEquals(380.0, arcAngleDeg(5 * 60).toDouble(), 1e-3)
        assertEquals(380.0, arcAngleDeg(12 * 60).toDouble(), 1e-3)
    }

    // ── copy ─────────────────────────────────────────────────────────────────

    @Test
    fun `headline is 12-hour like the capture`() {
        assertEquals("Around 10:00 PM", bedtimeHeadline(22 * 60))
        assertEquals("Around 8:00 PM", bedtimeHeadline(20 * 60))
        assertEquals("Around 12:00 AM", bedtimeHeadline(0))
        assertEquals("Around 1:00 AM", bedtimeHeadline(60))
        assertEquals("Around 10:00 PM", bedtimeHeadline(22 * 60 + 1440))
    }

    @Test
    fun `wind-down sentence carries the recommendation's wind-down time`() {
        val text = windDownCopy(rec(bedtimeMin = 22 * 60, windDownMin = 21 * 60, nights = 7))
        assertTrue(text, text.contains("9:00 PM"))
        assertTrue(text, text.startsWith("If you can, start winding down"))
    }

    @Test
    fun `provenance line pluralizes the night count`() {
        assertTrue(bedtimeProvenance(rec(22 * 60, 21 * 60, 1)).contains("1 main night:"))
        assertTrue(bedtimeProvenance(rec(22 * 60, 21 * 60, 7)).contains("7 main nights:"))
    }
}