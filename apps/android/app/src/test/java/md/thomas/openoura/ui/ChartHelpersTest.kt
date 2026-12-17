package md.thomas.openoura.ui

import md.thomas.openoura.data.SleepTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure helpers behind the ticket-8 chart grammar (12-hour axis labels, gap-aware stats,
 * percent/duration formatting, the "Why the gaps?" copy). No UI involved — these are the
 * strings and numbers the charts print, so they are tested without Compose.
 */
class ChartHelpersTest {

    // ── 12-hour clock ────────────────────────────────────────────────────────

    @Test
    fun `clock12 wraps midnight and keeps minutes`() {
        assertEquals("12:00 AM", formatClock12(0))
        assertEquals("1:10 AM", formatClock12(70))
        assertEquals("8:46 AM", formatClock12(526))
        assertEquals("12:00 PM", formatClock12(720))
        assertEquals("10:10 PM", formatClock12(1330))
        assertEquals("1:00 AM", formatClock12(1500))
        assertEquals("11:00 PM", formatClock12(-60))
    }

    @Test
    fun `hour ticks drop the minutes`() {
        assertEquals("12 AM", formatHourTick12(0))
        assertEquals("2 AM", formatHourTick12(120))
        assertEquals("12 PM", formatHourTick12(720))
        assertEquals("12 AM", formatHourTick12(1440))
    }

    @Test
    fun `axis labels are edges plus interior hour ticks`() {
        val labels = axisLabels(0, 300)
        assertEquals(
            listOf(0 to true, 60 to false, 120 to false, 180 to false, 240 to false, 300 to true),
            labels.map { it.minute to it.edge },
        )
    }

    @Test
    fun `axis labels skip an hour tick that lands on an edge`() {
        // 120 is already the start edge, so the first interior tick is 180.
        val labels = axisLabels(120, 300)
        assertEquals(
            listOf(120 to true, 180 to false, 240 to false, 300 to true),
            labels.map { it.minute to it.edge },
        )
    }

    @Test
    fun `axis labels survive an overnight window and a degenerate one`() {
        val overnight = axisLabels(1330, 1966)
        assertEquals(1330 to true, overnight.first().minute to overnight.first().edge)
        assertEquals(1966 to true, overnight.last().minute to overnight.last().edge)
        assertTrue(overnight.all { it.minute in 1330..1966 })
        assertEquals(listOf(AxisLabel(120, true)), axisLabels(120, 120))
    }

    // ── gaps ─────────────────────────────────────────────────────────────────

    @Test
    fun `gaps split the series into runs and drop samples inside them`() {
        // The gap holds no samples at all — the run still breaks across it.
        val points = listOf(0.0, 1.0, 2.0, 10.0, 11.0, 20.0).map { SignalPoint(it, it) }
        val runs = splitRunsByGaps(points, listOf(SignalGap(3.0, 9.0)))
        assertEquals(
            listOf(listOf(0.0, 1.0, 2.0), listOf(10.0, 11.0, 20.0)),
            runs.map { run -> run.map { it.minute } },
        )
        // A sample that lands inside a gap window is dropped instead.
        val withSample = listOf(0.0, 5.0, 10.0).map { SignalPoint(it, it) }
        assertEquals(
            listOf(listOf(0.0), listOf(10.0)),
            splitRunsByGaps(withSample, listOf(SignalGap(3.0, 9.0))).map { run -> run.map { it.minute } },
        )
    }

    @Test
    fun `gap end is exclusive`() {
        val points = listOf(SignalPoint(0.0, 1.0), SignalPoint(9.0, 2.0))
        val runs = splitRunsByGaps(points, listOf(SignalGap(3.0, 9.0)))
        assertEquals(listOf(listOf(0.0), listOf(9.0)), runs.map { run -> run.map { it.minute } })
    }

    @Test
    fun `no gaps means one run`() {
        val points = listOf(0.0, 1.0, 2.0).map { SignalPoint(it, it) }
        assertEquals(1, splitRunsByGaps(points, emptyList()).size)
        assertEquals(emptyList<List<SignalPoint>>(), splitRunsByGaps(emptyList(), emptyList()))
    }

    @Test
    fun `stats ignore gap windows and non-finite samples`() {
        val series = SignalSeries(
            points = listOf(SignalPoint(0.0, 10.0), SignalPoint(60.0, 20.0), SignalPoint(120.0, 30.0)),
            gaps = listOf(SignalGap(50.0, 70.0)),
        )
        val stats = signalStats(series)!!
        assertEquals(20.0, stats.mean, 1e-9)
        assertEquals(10.0, stats.min, 1e-9)
        assertEquals(30.0, stats.max, 1e-9)

        assertNull(signalStats(SignalSeries(emptyList())))
        val withNan = SignalSeries(listOf(SignalPoint(0.0, 10.0), SignalPoint(60.0, Double.NaN), SignalPoint(120.0, 30.0)))
        assertEquals(20.0, signalStats(withNan)!!.mean, 1e-9)
    }

    @Test
    fun `x domain covers points and gaps alike`() {
        val series = SignalSeries(
            points = listOf(SignalPoint(100.0, 1.0), SignalPoint(200.0, 2.0)),
            gaps = listOf(SignalGap(250.0, 300.0)),
        )
        assertEquals(100.0 to 300.0, signalXDomain(series))
        assertEquals(0.0 to 1.0, signalXDomain(SignalSeries(emptyList())))
    }

    @Test
    fun `mean label sits on the baseline and clamps at the edges`() {
        assertEquals(0.5, meanLabelYFrac(SignalStats(5.0, 0.0, 10.0)).toDouble(), 1e-6)
        assertEquals(0.5, meanLabelYFrac(SignalStats(5.0, 5.0, 5.0)).toDouble(), 1e-6)
        assertEquals(0.12, meanLabelYFrac(SignalStats(10.0, 0.0, 10.0)).toDouble(), 1e-6)
        assertEquals(0.88, meanLabelYFrac(SignalStats(0.0, 0.0, 10.0)).toDouble(), 1e-6)
    }

    // ── formatting ───────────────────────────────────────────────────────────

    @Test
    fun `percent rounds to whole numbers and hides empties`() {
        assertEquals("26%", formatPercent(26.04))
        assertEquals("60%", formatPercent(60.4))
        assertEquals("14%", formatPercent(13.5))
        assertNull(formatPercent(null))
        assertNull(formatPercent(0.0))
        assertNull(formatPercent(-5.0))
        assertNull(formatPercent(Double.NaN))
    }

    @Test
    fun `durations read like the capture`() {
        assertEquals("2 h 37 min", formatDurationHm(157.0))
        assertEquals("1 h 5 min", formatDurationHm(65.0))
        assertEquals("55 min", formatDurationHm(55.0))
        assertEquals("2 h", formatDurationHm(120.0))
        assertEquals("0 min", formatDurationHm(0.0))
        assertNull(formatDurationHm(null))
        assertNull(formatDurationHm(-1.0))
    }

    @Test
    fun `axis pins stay whole when they are whole`() {
        assertEquals("77", formatPin(77.0))
        assertEquals("22", formatPin(22.0))
        assertEquals("76.5", formatPin(76.5))
    }

    // ── "Why the gaps?" copy ─────────────────────────────────────────────────

    @Test
    fun `gap copy counts gaps and totals their minutes`() {
        val text = gapExplanationText(listOf(SignalGap(0.0, 30.0), SignalGap(60.0, 102.0)))
        assertTrue(text, text.contains("2 gaps"))
        assertTrue(text, text.contains("1 h 12 min"))
        assertTrue(text, text.contains("longest 42 min"))
    }

    @Test
    fun `gap copy is singular for one gap and quiet when there are none`() {
        val one = gapExplanationText(listOf(SignalGap(10.0, 40.0)))
        assertTrue(one, one.contains("1 gap cover"))
        val none = gapExplanationText(emptyList())
        assertTrue(none, none.contains("No gaps"))
    }

    // ── stage summary rows ───────────────────────────────────────────────────

    @Test
    fun `stage rows follow the capture order and pass percentages through`() {
        val times = SleepTimes(deep = 55 * 60, light = 258 * 60, rem = 89 * 60, awake = 157 * 60, unclassified = 0)
        val rows = stageSummaryRows(times, deepPct = 14.0, lightPct = 60.0, remPct = 26.0, wakePct = null)
        assertEquals(listOf("Awake", "REM", "Light", "Deep"), rows.map { it.label })
        assertEquals(listOf(4, 3, 2, 1), rows.map { it.stage })
        assertEquals(157.0, rows[0].minutes!!, 1e-9)
        assertNull(rows[0].percent)
        assertEquals("26%", formatPercent(rows[1].percent))
    }

    @Test
    fun `stage rows are empty without staging`() {
        assertEquals(emptyList<StageSummaryRow>(), stageSummaryRows(null, 1.0, 2.0, 3.0, 4.0))
    }
}