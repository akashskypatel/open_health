package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.SleepScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers behind the day-report header (ticket 5): prev/next day math over the
 * newest-first day list, tab labels, short dates and the share-intent payload.
 */
class DayTabsTest {

    @Test
    fun `day steps walk the newest-first list and stop at the ends`() {
        val days = listOf("2026-12-16", "2026-12-15", "2026-12-14")
        // forward = the newer day; the list is newest-first, so forward decrements.
        assertEquals("2026-12-15", dayStep(days, "2026-12-16", forward = false))
        assertEquals("2026-12-16", dayStep(days, "2026-12-15", forward = true))
        assertEquals("2026-12-14", dayStep(days, "2026-12-15", forward = false))
        assertNull(dayStep(days, "2026-12-16", forward = true))
        assertNull(dayStep(days, "2026-12-14", forward = false))
        assertNull(dayStep(days, "2026-01-01", forward = true))
    }

    @Test
    fun `tab labels are Today and Yesterday beside the newest day`() {
        val days = listOf("2026-12-16", "2026-12-15", "2026-12-14")
        assertEquals("Today", dayTabLabel("2026-12-16", days))
        assertEquals("Yesterday", dayTabLabel("2026-12-15", days))
        assertEquals("Dec 14", dayTabLabel("2026-12-14", days))
        assertEquals("2026-01-01", dayTabLabel("2026-01-01", emptyList()))
    }

    @Test
    fun `header labels are Today and Yesterday beside the newest day, else weekday date`() {
        val days = listOf("2026-12-16", "2026-12-15", "2026-12-14")
        assertEquals("Today", dayHeaderLabel("2026-12-16", days))
        assertEquals("Yesterday", dayHeaderLabel("2026-12-15", days))
        assertEquals("Mon, Dec 14", dayHeaderLabel("2026-12-14", days))
        assertEquals("2026-01-01", dayHeaderLabel("2026-01-01", emptyList()))
    }

    @Test
    fun `weekday short dates format EEE MMM d and pass junk through`() {
        assertEquals("Tue, Dec 15", weekdayShortDate("2026-12-15"))
        assertEquals("Wed, Dec 16", weekdayShortDate("2026-12-16"))
        assertEquals("not-a-date", weekdayShortDate("not-a-date"))
    }

    @Test
    fun `short dates parse ymd and pass junk through`() {
        assertEquals("Dec 16", shortDate("2026-12-16"))
        assertEquals("Jan 1", shortDate("2026-01-01"))
        assertEquals("not-a-date", shortDate("not-a-date"))
    }

    @Test
    fun `share text carries score band asleep and window`() {
        val night = NightRow(
            sleepScore = SleepScore(56.0),
            efficiency = 88.0,
            start = "22:30",
            end = "07:15",
        )
        val text = nightShareText(night)
        assertTrue(text, text.contains("56/100"))
        assertTrue(text, text.contains("Fair"))
        assertTrue(text, text.contains("efficiency 88%"))
        assertTrue(text, text.contains("22:30 – 07:15"))
    }
}