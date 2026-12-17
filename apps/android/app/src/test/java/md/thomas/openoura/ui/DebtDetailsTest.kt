package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.NightSeries
import md.thomas.openoura.data.SleepMetrics
import md.thomas.openoura.data.SleepTimes
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * redesign 7 pure helpers: the debt-slider fraction (clamped 0..1, guards for
 * non-finite input and a dead ceiling) and the Details row mapping (every value the
 * pre-redesign readouts and the `clinical` list carried, in the capture's order, and
 * how a sparse night degrades). No Compose involved.
 */
class DebtDetailsTest {

    // ── fraction() — the debt slider position ─────────────────────────────────

    @Test
    fun `fraction maps debt onto the None-to-High track`() {
        assertEquals(0f, fraction(0.0, DEBT_HIGH_MIN), 1e-6f)
        assertEquals(0.5f, fraction(270.0, DEBT_HIGH_MIN), 1e-6f)
        assertEquals(1f, fraction(DEBT_HIGH_MIN, DEBT_HIGH_MIN), 1e-6f)
    }

    @Test
    fun `fraction clamps outside the track and degrades to the None end`() {
        assertEquals(1f, fraction(9_999.0, DEBT_HIGH_MIN), 1e-6f)
        assertEquals(0f, fraction(-45.0, DEBT_HIGH_MIN), 1e-6f)
        assertEquals(0f, fraction(Double.NaN, DEBT_HIGH_MIN), 1e-6f)
        assertEquals(0f, fraction(120.0, 0.0), 1e-6f)
    }

    // ── detailsRows() — the Details section ───────────────────────────────────

    private val fullNight = NightRow(
        start = "22:15",
        end = "07:15",
        inBedH = 9.0,
        efficiency = 76.0,
        breathRate = 14.4,
        series = NightSeries(hr = listOf(70.0, 52.0, 61.0)),
    )

    private val fullTimes =
        SleepTimes(deep = 3600, light = 12_000, rem = 5400, awake = 1800, unclassified = 0)

    private val fullMetrics = SleepMetrics(
        asleepMin = 350.0, solMin = 12.0, remLatencyMin = 88.0, wasoMin = 90.0,
        awakenings = 13, cycles = 3, fragIndex = 17.0,
        deepFirstHalfPct = 84.0, remFirstHalfPct = 50.0,
    )

    @Test
    fun `a fully staged night yields every row in the capture's order`() {
        assertEquals(
            listOf(
                "time asleep", "time in bed", "sleep efficiency", "sleep onset", "rem latency",
                "wake after sleep onset", "awakenings", "cycles", "fragmentation",
                "lowest heart rate", "breathing",
            ),
            detailsRows(fullNight, fullMetrics, fullTimes).map { it.label },
        )
    }

    @Test
    fun `values and captions follow the capture's phrasing`() {
        val rows = detailsRows(fullNight, fullMetrics, fullTimes).associateBy { it.label }
        assertEquals("5h 50m", rows.getValue("time asleep").value)
        // The capture captions the asleep row with the in-bed total ("Total: duration …").
        assertEquals("Total: duration 9h 00m", rows.getValue("time asleep").caption)
        assertEquals("22:15 – 07:15", rows.getValue("time in bed").caption)
        assertEquals("76%", rows.getValue("sleep efficiency").value)
        assertEquals("17.0 /h", rows.getValue("fragmentation").value)
        assertEquals("52 bpm", rows.getValue("lowest heart rate").value)
        assertEquals("14.4 /min", rows.getValue("breathing").value)
    }

    @Test
    fun `a sparse night keeps only the rows its data supports`() {
        val sparse = NightRow(start = "02:00", end = "03:30", inBedH = 1.5)
        val rows = detailsRows(sparse, null, null)
        assertEquals(listOf("time asleep", "time in bed"), rows.map { it.label })
        assertEquals("—", rows.first().value)
        assertEquals("Total: duration 1h 30m", rows.first().caption)
    }

    @Test
    fun `every Details row carries an honest definition for the info sheet`() {
        for (row in detailsRows(fullNight, fullMetrics, fullTimes)) {
            assertEquals("$row.label definition too thin", true, row.definition.length >= 20)
        }
    }
}
