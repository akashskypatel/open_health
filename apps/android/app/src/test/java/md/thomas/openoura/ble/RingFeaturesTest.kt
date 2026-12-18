package md.thomas.openoura.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure half of the ring-feature toggles (redesign 45): the feature table, the
 * outcome→copy mapping, and the prefs-fallback display logic. All of it is off-device —
 * the ring's verdicts are plain values, so the honesty rules are unit-testable without
 * BLE. The on-device session ([RingFeatures.applyToggle]) is exercised on the physical
 * ring by the orchestrator.
 */
class RingFeaturesTest {

    @Test
    fun `feature table is the eight toggleable features in display order`() {
        assertEquals(
            listOf(0x02, 0x03, 0x04, 0x08, 0x0b, 0x0c, 0x0d, 0x10),
            RingFeatureTable.toggleable.map { it.id.toInt() },
        )
        assertEquals(
            listOf(
                "Daytime heart rate",
                "Exercise heart rate",
                "Blood oxygen",
                "Resting heart rate",
                "Real steps & gait",
                "Experimental sampler",
                "Raw PPG (heart-age)",
                "Ambient light",
            ),
            RingFeatureTable.toggleable.map { it.label },
        )
    }

    @Test
    fun `entitlement-locked features are not exposed`() {
        val ids = RingFeatureTable.toggleable.map { it.id.toInt() }
        assertFalse(ids.contains(0x12)) // raw_data — entitlement-locked no-op per docs
        assertFalse(ids.contains(0x01)) // research_data — entitlement-locked
    }

    @Test
    fun `feature ids marshal to the FFI byte list`() {
        val bytes = RingFeatureTable.featureIds()
        assertEquals(8, bytes.size)
        assertEquals(listOf<Byte>(0x02, 0x03, 0x04, 0x08, 0x0b, 0x0c, 0x0d, 0x10), bytes.toList())
    }

    @Test
    fun `the ring's answer wins over the persisted intent`() {
        assertEquals(FeatureRowDisplay.CONFIRMED_ON, rowDisplay(1u, 0u))
        assertEquals(FeatureRowDisplay.CONFIRMED_OFF, rowDisplay(0u, 1u))
    }

    @Test
    fun `without an answer the row falls back to the last-set intent`() {
        assertEquals(FeatureRowDisplay.LOCAL_ON, rowDisplay(null, 1u))
        assertEquals(FeatureRowDisplay.LOCAL_OFF, rowDisplay(null, 0u))
    }

    @Test
    fun `nothing known is unknown, never a guess`() {
        assertEquals(FeatureRowDisplay.UNKNOWN, rowDisplay(null, null))
    }

    @Test
    fun `local-intent notes never claim confirmation`() {
        assertTrue(displayNote(FeatureRowDisplay.LOCAL_ON).contains("hasn't confirmed"))
        assertTrue(displayNote(FeatureRowDisplay.LOCAL_OFF).contains("hasn't confirmed"))
        // The confirmed-on copy must not leak into the fallback: it would be a fake "confirmed".
        assertFalse(displayNote(FeatureRowDisplay.LOCAL_ON).contains("measuring while worn"))
        assertFalse(displayNote(FeatureRowDisplay.UNKNOWN).contains("on —"))
    }

    @Test
    fun `confirmed-on carries the ticket's copy`() {
        assertEquals("on — measuring while worn", displayNote(FeatureRowDisplay.CONFIRMED_ON))
    }

    @Test
    fun `success copy follows the mode`() {
        assertEquals("on — measuring while worn", outcomeCopy(1u, true, null))
        assertTrue(outcomeCopy(0u, true, null).startsWith("off"))
    }

    @Test
    fun `refusals carry the ring's meaning`() {
        assertTrue(
            outcomeCopy(1u, false, "protocol error: set_feature_mode result 0x01")
                .contains("firmware doesn't support")
        )
        assertTrue(
            outcomeCopy(1u, false, "protocol error: set_feature_mode result 0x02")
                .contains("not available")
        )
        assertTrue(
            outcomeCopy(4u, false, "protocol error: set_feature_mode result 0x03 (INVALID_SUBTAG)")
                .contains("firmware-locked")
        )
    }

    @Test
    fun `auth and unreachable refusals are honest`() {
        assertTrue(
            outcomeCopy(1u, false, "authenticating before feature change: authentication failed: bad key")
                .contains("authentication")
        )
        assertTrue(outcomeCopy(1u, false, "timed out while scanning").contains("charger"))
    }

    @Test
    fun `an unknown refusal passes the ring's text through`() {
        val line = outcomeCopy(1u, false, "some future verdict")
        assertTrue(line.contains("some future verdict"))
    }

    @Test
    fun `stored mode parsing rejects junk`() {
        assertEquals(FEATURE_MODE_OFF, parseStoredMode(0))
        assertEquals(FEATURE_MODE_AUTOMATIC, parseStoredMode(1))
        assertNull(parseStoredMode(-1)) // nothing stored
        assertNull(parseStoredMode(9)) // corrupt
    }

    @Test
    fun `segment position follows the display`() {
        assertTrue(switchOn(FeatureRowDisplay.CONFIRMED_ON))
        assertTrue(switchOn(FeatureRowDisplay.LOCAL_ON))
        assertFalse(switchOn(FeatureRowDisplay.CONFIRMED_OFF))
        assertFalse(switchOn(FeatureRowDisplay.LOCAL_OFF))
        assertFalse(switchOn(FeatureRowDisplay.UNKNOWN))
    }
}