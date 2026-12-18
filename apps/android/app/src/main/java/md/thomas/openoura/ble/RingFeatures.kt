package md.thomas.openoura.ble

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.store.isValidRingKey
import uniffi.oura_core.FeatureModeRequest
import uniffi.oura_core.RingSession

/**
 * The ring's runtime feature modes (docs/ring-features.md): what the firmware actually
 * measures while worn, as opposed to the read-only capabilities. The phone drives
 * SetFeatureMode / GetFeatureStatus over the same scan→connect→RingSession pipeline the
 * sync uses ([SyncEngine]) — one short-lived session per tap, never a background worker,
 * never a foreground service.
 *
 * Honesty rules baked into the copy:
 *  - Ring 4 on some firmwares never answers GetFeatureStatus, so the status read returns
 *    nulls; a row then shows the last mode set FROM THIS PHONE and says the ring hasn't
 *    confirmed it — never a fake "confirmed".
 *  - A refusal is the ring's own verdict (INVALID_SUBTAG = firmware-locked,
 *    NOT_SUPPORTED 0x01 = firmware lacks the feature, NOT_AVAILABLE 0x02 = a server gate
 *    or precondition); the row says so instead of pretending the change landed.
 *  - raw_data (0x12) and research_data (0x01) are entitlement-locked no-ops per the docs,
 *    and the REQUESTED/CONNECTED_LIVE modes are not exposed — [RingFeatureTable] is the
 *    whole UI surface.
 */

/** The mode values the app exposes: OFF and AUTOMATIC (the ring also knows 2/3; not exposed). */
const val FEATURE_MODE_OFF: UByte = 0u
const val FEATURE_MODE_AUTOMATIC: UByte = 1u

/** One toggleable consumer feature: firmware id + the label the Sync screen shows. */
data class RingFeature(val id: UByte, val label: String)

/**
 * The toggleable set, in display order. Excludes raw_data (0x12) and research_data
 * (0x01) — entitlement-locked no-ops — per docs/ring-features.md.
 */
object RingFeatureTable {
    val toggleable: List<RingFeature> = listOf(
        RingFeature(0x02u, "Daytime heart rate"),
        RingFeature(0x03u, "Exercise heart rate"),
        RingFeature(0x04u, "Blood oxygen"),
        RingFeature(0x08u, "Resting heart rate"),
        RingFeature(0x0bu, "Real steps & gait"),
        RingFeature(0x0cu, "Experimental sampler"),
        RingFeature(0x0du, "Raw PPG (heart-age)"),
        RingFeature(0x10u, "Ambient light"),
    )

    /** The ids as the FFI's GetFeatureStatus list wants them (a ByteArray of u8). */
    fun featureIds(): ByteArray = ByteArray(toggleable.size) { toggleable[it].id.toByte() }
}

/**
 * What a row shows: what the ring CONFIRMED via GetFeatureStatus, what was last set FROM
 * THIS PHONE (the fallback when the firmware never answers), or nothing at all.
 */
enum class FeatureRowDisplay { CONFIRMED_ON, CONFIRMED_OFF, LOCAL_ON, LOCAL_OFF, UNKNOWN }

/** Pure: the ring's answer wins; otherwise the persisted intent; otherwise unknown. */
fun rowDisplay(statusMode: UByte?, lastSetMode: UByte?): FeatureRowDisplay = when {
    statusMode != null ->
        if (statusMode == FEATURE_MODE_OFF) FeatureRowDisplay.CONFIRMED_OFF else FeatureRowDisplay.CONFIRMED_ON
    lastSetMode != null ->
        if (lastSetMode == FEATURE_MODE_OFF) FeatureRowDisplay.LOCAL_OFF else FeatureRowDisplay.LOCAL_ON
    else -> FeatureRowDisplay.UNKNOWN
}

/** Pure: the honest line under a row when no fresh result is showing. */
fun displayNote(display: FeatureRowDisplay): String = when (display) {
    FeatureRowDisplay.CONFIRMED_ON -> "on — measuring while worn"
    FeatureRowDisplay.CONFIRMED_OFF -> "off — the ring isn't measuring it"
    FeatureRowDisplay.LOCAL_ON -> "on — set on this phone; the ring hasn't confirmed"
    FeatureRowDisplay.LOCAL_OFF -> "off — set on this phone; the ring hasn't confirmed"
    FeatureRowDisplay.UNKNOWN -> "unknown — the ring hasn't answered; toggle to set it"
}

/** Pure: which segment position the row's control sits at. */
fun switchOn(display: FeatureRowDisplay): Boolean =
    display == FeatureRowDisplay.CONFIRMED_ON || display == FeatureRowDisplay.LOCAL_ON

/** Pure: a stored mode int → the mode, or null when nothing usable is stored. */
fun parseStoredMode(value: Int): UByte? = if (value in 0..3) value.toUByte() else null

/** Pure: the ring's per-request verdict → the row's result line. */
fun outcomeCopy(mode: UByte, ok: Boolean, error: String?): String =
    if (ok) successCopy(mode) else refusalCopy(error)

fun successCopy(mode: UByte): String = when (mode) {
    FEATURE_MODE_OFF -> "off — the ring stops measuring it"
    else -> "on — measuring while worn"
}

/**
 * Pure: a refusal → honest copy. The ring's raw verdict text is the truth; the docs attach
 * a meaning to it: INVALID_SUBTAG = firmware-locked, NOT_SUPPORTED (0x01) = firmware lacks
 * the feature, NOT_AVAILABLE (0x02) = a server gate or precondition. Anything else passes
 * through verbatim rather than being dressed up.
 */
fun refusalCopy(error: String?): String {
    val e = error.orEmpty().lowercase()
    return when {
        e.contains("invalid_subtag") || e.contains("0x03") ->
            "the ring refused — INVALID_SUBTAG means this feature is firmware-locked"
        e.contains("not_supported") || e.contains("0x01") ->
            "the ring refused — its firmware doesn't support this feature"
        e.contains("not_available") || e.contains("0x02") ->
            "the ring refused — not available (a server gate or precondition isn't met)"
        e.contains("auth") ->
            "the ring rejected authentication — check the key on the Sync screen"
        e.contains("timed out") || e.contains("no matching") || e.contains("no set_feature_mode response") ->
            "the ring didn't answer — put it next to the phone on its charger"
        error != null -> "the ring refused: $error"
        else -> "the ring refused the change"
    }
}

/**
 * The on-device half: one tap → one short-lived session (connect → auth → SetFeatureMode →
 * best-effort GetFeatureStatus → disconnect), mirroring [SyncEngine]'s pipeline minus the
 * drain, retries and wake lock — a toggle is seconds, not a multi-minute sync. The status
 * read rides the SAME session (the ticket's "opportunistically on the same session"):
 * Ring 4's nulls are the expected shape, not an error, and the row keeps its honest
 * fallback. Nothing here touches the DB or the sync cursor.
 */
object RingFeatures {

    /** What one tap produced: the row's honest line, whether it is a problem, and any
     *  modes the ring actually confirmed via GetFeatureStatus (may be empty). */
    data class Result(val line: String, val bad: Boolean, val confirmed: Map<UByte, UByte>)

    /** The mode last set from this phone, if any (the display fallback). */
    fun lastSet(context: Context, feature: UByte): UByte? =
        parseStoredMode(Prefs.of(context).getInt(modeKey(feature), -1))

    fun saveLastSet(context: Context, feature: UByte, mode: UByte) {
        Prefs.of(context).edit().putInt(modeKey(feature), mode.toInt()).apply()
    }

    /** The row's display from persisted state alone (no ring answer): the fallback path. */
    fun displayFromPrefs(context: Context, feature: UByte): FeatureRowDisplay =
        rowDisplay(null, lastSet(context, feature))

    private fun modeKey(feature: UByte): String =
        Prefs.FEATURE_MODE_PREFIX + "0x%02x".format(feature.toInt())

    suspend fun applyToggle(
        context: Context,
        scope: CoroutineScope,
        feature: UByte,
        on: Boolean,
    ): Result {
        val key = RingKeyStore.load(context)?.trim()
        if (key == null || !isValidRingKey(key)) {
            return Result("no ring key stored yet — open Sync and paste your 32-hex key", true, emptyMap())
        }
        // Same grant semantics the sync worker gates on (ticket 40): the full per-SDK BLE
        // set must be held before a scan is even attempted.
        if (!BlePermissions.syncFgsAllowed(context)) {
            return Result("needs Bluetooth permission — open Sync to grant it", true, emptyMap())
        }
        // Backstop under the UI's ring.busy check: the process-wide sync lock means a
        // drain is mid-flight and the ring's single link is taken.
        if (SyncEngine.isRunning()) {
            return Result("sync in progress — try after", true, emptyMap())
        }

        val mode = if (on) FEATURE_MODE_AUTOMATIC else FEATURE_MODE_OFF
        log("features", "setting feature 0x%02x to mode $mode".format(feature.toInt()))

        val t = BleTransport(context, nameContains = "Oura")
        try {
            t.connect()
        } catch (e: Throwable) {
            log("features", "connect failed: $e")
            t.shutdown()
            return Result("couldn't reach the ring — put it next to the phone on its charger", true, emptyMap())
        }

        val session = RingSession(RingWriter(t, scope))
        val pump: Job = scope.launch(Dispatchers.IO) {
            // Swallow teardown races: a frame arriving after session.close() must not
            // crash the pump coroutine.
            runCatching { t.notifications().consumeEach { session.pushFrame(it) } }
        }
        try {
            val outcomes = withContext(Dispatchers.IO) {
                session.setFeatureModes(key, listOf(FeatureModeRequest(feature, mode)))
            }
            val outcome = outcomes.firstOrNull()
            val line = if (outcome == null) {
                "the ring didn't answer the change — put it next to the phone on its charger"
            } else {
                outcomeCopy(outcome.mode, outcome.ok, outcome.error)
            }
            // Persist the intent only when the ring actually accepted the change.
            if (outcome?.ok == true) saveLastSet(context, feature, mode)

            val confirmed = runCatching {
                withContext(Dispatchers.IO) {
                    session.featureModesStatus(key, RingFeatureTable.featureIds())
                }
            }.getOrNull()
                ?.mapNotNull { s -> s.mode?.let { s.feature to it } }
                ?.toMap()
                ?: emptyMap()
            log("features", "outcome ok=${outcome?.ok} confirmed=${confirmed.size}")
            return Result(line, outcome?.ok != true, confirmed)
        } catch (e: Throwable) {
            log("features", "apply failed: $e")
            return Result(refusalCopy(e.message), true, emptyMap())
        } finally {
            // Cancel (not join — the caller's scope may itself be cancelling), then drop
            // the ring's single BLE link so the official app and the next scan can see it.
            pump.cancel()
            session.close()
            t.shutdown()
        }
    }
}