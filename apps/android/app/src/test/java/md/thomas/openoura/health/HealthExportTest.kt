package md.thomas.openoura.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure half of the Health Connect export (redesign 48): the time-true heart-rate
 * sample mapping. Everything deciding WHAT LEAVES THE PHONE from the core's night series
 * is here; the client session and permission dance are exercised on-device.
 */
class HealthExportTest {

    @Test
    fun `unix-stamped pairs become stamped samples`() {
        val samples = hrSamples(listOf(listOf(1_700_000_000.0, 61.0), listOf(1_700_000_240.0, 58.0)))
        assertEquals(2, samples.size)
        assertEquals(1_700_000_000L, samples[0].time.epochSecond)
        assertEquals(61L, samples[0].beatsPerMinute)
        // Order is the core's; the record's span uses first..last, so it must be kept.
        assertEquals(1_700_000_240L, samples[1].time.epochSecond)
    }

    @Test
    fun `malformed or implausible points are dropped not guessed`() {
        val samples = hrSamples(
            listOf(
                listOf(1_700_000_000.0, 61.0), // good
                listOf(1_700_000_060.0), // missing value
                listOf(0.0, 60.0), // no real timestamp
                listOf(1_700_000_120.0, 0.0), // bpm 0 is not a heartbeat
                listOf(1_700_000_180.0, -5.0), // nor is a negative one
                listOf(1_700_000_240.0, 400.0), // outside any plausible human HR
                listOf(Double.NaN, 61.0),
            ),
        )
        assertEquals(1, samples.size)
        assertEquals(61L, samples[0].beatsPerMinute)
    }

    @Test
    fun `an empty series yields no record`() {
        assertTrue(hrSamples(emptyList()).isEmpty())
    }

    @Test
    fun `the requested permission set matches the manifest one for one`() {
        // The redesign-48 bug: RestingHeartRateRecord needs WRITE_RESTING_HEART_RATE, not
        // WRITE_HEART_RATE. This list must be kept identical to the health permission
        // declarations in app/src/main/AndroidManifest.xml — a mismatch makes the app
        // invisible to Health Connect or leaves the export permanently denied.
        assertEquals(
            setOf(
                "android.permission.health.WRITE_SLEEP",
                "android.permission.health.WRITE_HEART_RATE",
                "android.permission.health.WRITE_RESTING_HEART_RATE",
                "android.permission.health.WRITE_HEART_RATE_VARIABILITY",
                "android.permission.health.WRITE_STEPS",
                "android.permission.health.WRITE_ACTIVE_CALORIES_BURNED",
                "android.permission.health.WRITE_DISTANCE",
                "android.permission.health.READ_HEIGHT",
                "android.permission.health.READ_WEIGHT",
            ),
            HealthExport.permissions,
        )
    }
}
