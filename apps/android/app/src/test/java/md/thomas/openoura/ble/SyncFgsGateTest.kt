package md.thomas.openoura.ble

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sync worker must never escalate to its connectedDevice foreground service without the
 * BLE grants — on API 34+ starting that type unheld throws SecurityException and kills the
 * process (observed after `pm clear`, before any permission flow). The gate is pure, so it is
 * unit-testable off-device: it takes the held-permission set and the SDK level as inputs.
 */
class SyncFgsGateTest {

    @Test
    fun `required set is the BLE pair on API 31+ and location before that`() {
        assertEquals(
            setOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
            BlePermissions.requiredFor(34).toSet(),
        )
        assertEquals(
            setOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
            BlePermissions.requiredFor(31).toSet(),
        )
        assertEquals(
            setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            BlePermissions.requiredFor(30).toSet(),
        )
    }

    @Test
    fun `fgs allowed when the full required set is granted`() {
        val ble = setOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        assertTrue(BlePermissions.syncFgsAllowed(ble, 34))
        assertTrue(BlePermissions.syncFgsAllowed(ble, 31))
        assertTrue(
            BlePermissions.syncFgsAllowed(setOf(Manifest.permission.ACCESS_FINE_LOCATION), 30)
        )
    }

    @Test
    fun `fgs refused when any required grant is missing`() {
        assertFalse(BlePermissions.syncFgsAllowed(setOf(Manifest.permission.BLUETOOTH_SCAN), 34))
        assertFalse(BlePermissions.syncFgsAllowed(setOf(Manifest.permission.BLUETOOTH_CONNECT), 34))
        assertFalse(BlePermissions.syncFgsAllowed(emptySet(), 34))
        assertFalse(BlePermissions.syncFgsAllowed(emptySet(), 30))
    }

    @Test
    fun `the BLE pair alone is not enough before API 31`() {
        assertFalse(
            BlePermissions.syncFgsAllowed(
                setOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
                30,
            )
        )
    }

    @Test
    fun `extra grants do not block the gate`() {
        val granted = setOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        assertTrue(BlePermissions.syncFgsAllowed(granted, 34))
    }
}