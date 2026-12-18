package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.SleepScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers behind the day-report header (tickets 5 + 33): header labels, short
 * dates and the share-intent payload. (dayStep/dayTabLabel retired with the day strip —
 * the HorizontalPager walks days now.)
 */
class DayTabsTest {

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
    fun `reversed day index maps newest-first days to oldest-first pages`() {
        val days = listOf("2026-12-16", "2026-12-15", "2026-12-14")
        // Pages run oldest→newest = [14, 15, 16]; higher index = newer day, so
        // swipe-left (pager advances) moves toward newer days.
        assertEquals(2, dayPageIndex(days, "2026-12-16")) // newest → right-most page
        assertEquals(1, dayPageIndex(days, "2026-12-15"))
        assertEquals(0, dayPageIndex(days, "2026-12-14")) // oldest → left-most page
        assertEquals(-1, dayPageIndex(days, "2026-01-01")) // unknown day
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