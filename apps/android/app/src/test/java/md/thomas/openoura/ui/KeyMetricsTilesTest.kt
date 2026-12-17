package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.NightSeries
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The key-metrics tile mapping (ticket 6): which night values become tiles, in the
 * capture's order, and how a sparse night degrades. Pure — no Compose.
 */
class KeyMetricsTilesTest {

    @Test
    fun `a full night yields the six tiles in capture order`() {
        val night = NightRow(
            rhr = 67.0,
            series = NightSeries(hr = listOf(70.0, 80.0)),
            spo2Mean = 96.0,
            skinTemp = 36.2,
            inBedH = 10.63,
            efficiency = 76.0,
        )
        assertEquals(
            listOf(
                "Resting heart rate" to "67 bpm",
                "Average heart rate" to "75 bpm",
                "Blood oxygen" to "96%",
                "Skin temp" to "36.2 °C",
                "Time in bed" to "10 h 38 min",
                "Sleep efficiency" to "76%",
            ),
            keyMetricTiles(night),
        )
    }

    @Test
    fun `a sparse night shows only the tiles its data supports`() {
        val night = NightRow(spo2Mean = 96.0)
        assertEquals(listOf("Blood oxygen" to "96%"), keyMetricTiles(night))
    }

    @Test
    fun `an empty night yields no tiles at all`() {
        assertEquals(emptyList<Pair<String, String>>(), keyMetricTiles(NightRow()))
    }
}