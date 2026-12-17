package md.thomas.openoura.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The profile editor's imperial/metric conversion. Storage stays metric, so these
 * helpers are the only place the two unit systems meet — pin them before the toggle
 * ships. The constants are the exact legal definitions (1 in = 2.54 cm, 1 lb =
 * 0.45359237 kg), not rounded approximations.
 */
class UnitsTest {

    @Test
    fun `cm splits into whole feet and remaining inches`() {
        val (ft, inches) = Units.cmToFeetInches(178.0)
        assertEquals(5, ft)
        assertEquals(10.1, inches, 0.05) // 178 cm = 5'10.08"
    }

    @Test
    fun `feet and inches recombine to the original cm`() {
        assertEquals(178.0, Units.feetInchesToCm(5.0, 10.0787), 0.01)
        assertEquals(0.0, Units.feetInchesToCm(0.0, 0.0), 1e-9)
    }

    @Test
    fun `a sub-foot height stays all inches`() {
        val (ft, inches) = Units.cmToFeetInches(90.0) // 35.4 in
        assertEquals(2, ft)
        assertEquals(11.4, inches, 0.05)
    }

    @Test
    fun `kg and lb convert through the exact legal factor`() {
        // 75 kg = 165.35 lb, 165 lb = 74.84 kg (1 lb = 0.45359237 kg exactly).
        assertEquals(165.35, Units.kgToLb(75.0), 0.01)
        assertEquals(74.84, Units.lbToKg(165.0), 0.01)
        assertEquals(75.0, Units.lbToKg(Units.kgToLb(75.0)), 1e-6) // round-trip
    }

    @Test
    fun `fmt1 renders one decimal`() {
        assertEquals("10.1", Units.fmt1(10.06))
        assertEquals("5.0", Units.fmt1(5.0))
    }
}