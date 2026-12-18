package md.thomas.openoura.ui

import md.thomas.openoura.data.IdealBedtime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure copy helpers behind the Today-home bedtime hero (ticket 4, re-scoped by ticket 27
 * when the arc dial became the horizontal time bar): the serif headline, wind-down sentence
 * and provenance line. The tick-placement geometry lives in BedtimeBarTest.
 */
class BedtimeDialTest {

    private fun rec(bedtimeMin: Int, windDownMin: Int, nights: Int) =
        IdealBedtime.Recommendation(bedtimeMin, windDownMin, nights, needH = 8.0, wakeMin = 6 * 60 + 30)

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