package md.thomas.openoura.ble

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.store.isValidRingKey
import uniffi.oura_core.PairReport
import uniffi.oura_core.RingSession

/**
 * Adopting and wiping a ring straight from the phone (redesign 46/47) — the on-device
 * equivalents of desktop `oura pair` and `oura factory-reset`. Both ride the exact
 * scan→connect→[RingSession] pipeline the feature toggles use ([RingFeatures.applyToggle]):
 * one short-lived session per user action, no worker, no foreground service, no wake lock.
 *
 *  - **Pair** ([pair]) mints a fresh auth key on the phone (`session.pair(null)`) or
 *    re-installs one the user already holds (`session.pair(existingKeyHex)` — the paste
 *    box). Only a factory-reset ring answers `set_auth_key`, so pairing is also the
 *    recovery path after a wipe. The minted key is shown ONCE ([KeyRevealed]); the user
 *    backs it up with copy-to-clipboard or a save-file export, both explicit gestures.
 *  - **Factory reset** ([factoryReset]) is destructive: the UI gates it behind two
 *    warned screens ([resetWarningBody] then [resetNoticeBody]), and the core re-checks
 *    the answering ring's serial against the one this phone recorded before the wipe
 *    byte leaves the phone. An empty reply IS success — the ring drops the link before
 *    it can answer, which the copy states honestly ("should have forgotten").
 */
object RingPairing {

    /** Per-action verdict for the Sync screen row. */
    data class Result(val line: String, val bad: Boolean, val report: PairReport? = null)

    /** Labels these actions publish under in the sync status map. */
    const val PAIR_LABEL = "Pair a ring"
    const val INSTALL_LABEL = "Install existing key"
    const val RESET_LABEL = "Reset the ring"

    /** True while a pairing/reset session holds the ring's single link. */
    @Volatile
    var isRunning: Boolean = false
        private set

    /** Serial of the ring last paired BY THIS PHONE; the wipe gate names it. */
    private const val PREF_PAIRED_SERIAL = "paired_ring_serial"

    fun storedSerial(context: Context): String? =
        context.getSharedPreferences("openoura_sync", Context.MODE_PRIVATE)
            .getString(PREF_PAIRED_SERIAL, null)

    private fun rememberSerial(context: Context, serial: String?) {
        if (serial.isNullOrBlank()) return
        context.getSharedPreferences("openoura_sync", Context.MODE_PRIVATE)
            .edit().putString(PREF_PAIRED_SERIAL, serial).apply()
    }

    /**
     * One pairing session: connect → `pair(existingKeyHex ?: mint)`. On success the key
     * is stored via [RingKeyStore] BEFORE the row promises anything, and the serial is
     * recorded for the future wipe gate. [existingKeyHex] null/blank → fresh mint.
     */
    suspend fun pair(context: Context, scope: CoroutineScope, existingKeyHex: String?): Result {
        val install = existingKeyHex?.trim().orEmpty()
        if (install.isNotEmpty() && !isValidRingKey(install)) {
            return Result("that key isn't 32 hex characters — fix what you pasted and try again", true)
        }
        gate(context)?.let { return it }

        isRunning = true
        val t = BleTransport(context, nameContains = "Oura")
        try {
            try {
                t.connect()
            } catch (e: Throwable) {
                log("pair", "connect failed: $e")
                return Result("couldn't reach the ring — put it next to the phone on its charger", true)
            }
            val session = RingSession(RingWriter(t, scope))
            val pump: Job = scope.launch(Dispatchers.IO) {
                runCatching { t.notifications().consumeEach { session.pushFrame(it) } }
            }
            try {
                val report = withContext(Dispatchers.IO) {
                    session.pair(install.ifEmpty { null })
                }
                RingKeyStore.save(context, report.keyHex)
                rememberSerial(context, report.serial)
                log("pair", "paired serial=${report.serial} minted=${report.minted}")
                val line = if (report.minted) {
                    "paired — write this key down: the app can't show it again in full"
                } else {
                    "key installed — the ring now answers to it"
                }
                return Result(line, false, report)
            } catch (e: Throwable) {
                return Result(pairFailureCopy(e.message), true)
            } finally {
                pump.cancel()
                session.close()
            }
        } finally {
            t.shutdown()
            isRunning = false
        }
    }

    /**
     * One factory-reset session. [confirmSerial] is the serial the two-step UI showed
     * the user; the core refuses to wipe any other ring that answers. Success means the
     * wipe byte was accepted (empty reply included, by core design).
     */
    suspend fun factoryReset(context: Context, scope: CoroutineScope): Result {
        val key = RingKeyStore.load(context)?.trim()
        if (key == null || !isValidRingKey(key)) {
            return Result("no ring key stored yet — pair a ring on this screen first", true)
        }
        val confirmSerial = storedSerial(context)
        if (confirmSerial.isNullOrBlank()) {
            return Result(
                "this app never paired that ring, so it can't name its serial to guard the wipe — " +
                    "pair it here first, or factory-reset it from the desktop tooling",
                true,
            )
        }
        gate(context)?.let { return it }

        isRunning = true
        val t = BleTransport(context, nameContains = "Oura")
        try {
            try {
                t.connect()
            } catch (e: Throwable) {
                log("reset", "connect failed: $e")
                return Result("couldn't reach the ring — put it next to the phone on its charger", true)
            }
            val session = RingSession(RingWriter(t, scope))
            val pump: Job = scope.launch(Dispatchers.IO) {
                runCatching { t.notifications().consumeEach { session.pushFrame(it) } }
            }
            try {
                val wiped = withContext(Dispatchers.IO) {
                    session.factoryReset(key, confirmSerial)
                }
                log("reset", "wiped serial=$wiped")
                return Result(
                    "ring $wiped reset — it should have forgotten its key; pair it again to use it",
                    false,
                )
            } catch (e: Throwable) {
                return Result(refusalCopy(e.message), true)
            } finally {
                pump.cancel()
                session.close()
            }
        } finally {
            t.shutdown()
            isRunning = false
        }
    }

    /** Shared pre-flight: BLE grants held (same semantics as the toggles) + ring free. */
    private fun gate(context: Context): Result? {
        if (!BlePermissions.syncFgsAllowed(context)) {
            return Result("needs Bluetooth permission — grant it to reach the ring", true)
        }
        if (SyncEngine.isRunning()) {
            return Result("sync in progress — try after", true)
        }
        if (isRunning) {
            return Result("a pairing/reset is already running — one at a time", true)
        }
        return null
    }

    /**
     * Pair errors in the house voice. The core's set_auth_key failure already ends with
     * "is the ring factory-reset?"; the stateful hint beats raw protocol text.
     */
    fun pairFailureCopy(error: String?): String = when {
        error == null -> "the ring didn't answer — put it next to the phone on its charger"
        error.contains("set_auth_key") || error.contains("factory-reset") ->
            "the ring refused to take a new key — it still holds one; factory-reset it first"
        error.contains("verification failed") ->
            "a key was installed but the ring rejected verification — try pairing again"
        error.contains("reading the ring serial") ->
            "the link died mid-session — put the ring next to the phone and retry"
        else -> refusalCopy(error)
    }

    /** Copy the ring key to the system clipboard; called only from explicit taps. */
    fun copyToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Ring auth key", text))
    }

    // ---- the two-screen wipe gate: pure copy, unit-tested ----------------------

    /** Screen one: what dies. Pushes a sync first; promises nothing on this phone is touched. */
    val resetWarningBody: String
        get() = "This wipes the ring itself: its key, its bond, and any history it has not " +
            "yet synced are destroyed. Nothing on this phone is deleted, but after the wipe " +
            "this app can no longer talk to the ring until it is paired again. " +
            "Sync first if the ring still holds days you have not downloaded."

    /** Screen two: the notice of consequences, naming the exact ring that will answer. */
    fun resetNoticeBody(serial: String?): String =
        "Reset ring ${serial ?: "(serial unknown)"} to factory state?" +
            "\n\nThe ring forgets its key and every pairing — it answers nothing until paired again. " +
            "It keeps counting events where it left off, so after pairing you should reset this " +
            "app's local sync database to start a clean history. The app will NOT delete your local " +
            "data by itself, and the 32-character hex key will no longer work with this ring."

    /** Second-screen button label carries the serial so the tap is never ambiguous. */
    fun resetConfirmLabel(serial: String?): String =
        if (serial.isNullOrBlank()) "Reset ring now" else "Reset ring $serial now"
}

/**
 * Success state of a pairing session: the minted/installed key shown ONCE on the Sync
 * screen, masked until revealed, with copy + save-file actions behind an explicit loss
 * warning. Dismissing this card ends the plaintext key's reachability in-app.
 */
data class KeyRevealed(
    val serial: String,
    val keyHex: String,
    val minted: Boolean,
) {
    val headline: String
        get() = if (minted) "Ring paired — save this key now" else "Key installed — back it up now"

    val warning: String
        get() = "The app stores it, but cannot show it again in full. Lose this key and the " +
            "ring must be factory-reset and paired again — its unsynced history is gone then."
}

/** A key rendered as text; masked to its tail until the user reveals it. */
data class KeyDisplay(
    val keyHex: String,
    val revealed: Boolean = false,
) {
    val text: String
        get() = if (revealed) keyHex
        else "•".repeat((keyHex.length - 4).coerceAtLeast(0)) + keyHex.takeLast(4)

    fun reveal(): KeyDisplay = copy(revealed = true)
}

/** Backup file name for the ring key; SAF cannot reject these, but sanitize anyway. */
fun ringKeyFileName(serial: String?): String {
    val sanitized = serial
        ?.replace(Regex("[^A-Za-z0-9._-]"), "-")
        ?.takeIf { it.isNotBlank() }
    return if (sanitized == null) "oura-ring.key" else "oura-ring-$sanitized.key"
}
