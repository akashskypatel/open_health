package md.thomas.openoura.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * iOS has one Bluetooth permission; Android split it at API 31 and, before that,
 * required a location grant because a BLE scan could be used to infer position. We
 * declare `neverForLocation` so modern devices skip the location prompt entirely.
 */
object BlePermissions {

    /** The permissions this OS version actually requires, in the order to request them. */
    fun required(): List<String> = requiredFor(Build.VERSION.SDK_INT)

    /**
     * The permissions a given SDK level requires. API 31 split Bluetooth into
     * BLUETOOTH_SCAN + BLUETOOTH_CONNECT; before that a scan legally required
     * ACCESS_FINE_LOCATION. Pure — the SDK level is a parameter, not a Build.VERSION read —
     * so the FGS gate below can be unit-tested off-device.
     */
    fun requiredFor(sdk: Int): List<String> =
        if (sdk >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun missing(context: Context): List<String> = required().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    fun granted(context: Context): Boolean = missing(context).isEmpty()

    /**
     * Pure gate: may the sync worker escalate to its `connectedDevice` foreground service?
     *
     * On API 34+ starting that FGS type without its permission set throws SecurityException
     * and kills the process — observed after `pm clear`, before any permission flow. The gate
     * is the full BLE set [requiredFor] demands on this SDK level: when any grant is missing
     * the worker must stay a plain background run instead of escalating.
     */
    fun syncFgsAllowed(granted: Set<String>, sdk: Int): Boolean =
        granted.containsAll(requiredFor(sdk))

    /** The on-device [syncFgsAllowed] the sync worker calls before escalating. */
    fun syncFgsAllowed(context: Context): Boolean {
        val held = required().filter {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }.toSet()
        return syncFgsAllowed(held, Build.VERSION.SDK_INT)
    }

    /** Plain-language explanation for the sync screen when a grant is outstanding. */
    fun rationale(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "Open Oura needs Nearby devices permission to find and talk to your ring. " +
                "It never uses it for location."
        } else {
            "On this Android version a Bluetooth scan requires the Location permission. " +
                "Open Oura never reads your location — it only looks for the ring."
        }
}
