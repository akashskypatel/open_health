package md.thomas.openoura.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import md.thomas.openoura.ble.BlePermissions
import md.thomas.openoura.ble.FeatureRowDisplay
import md.thomas.openoura.ble.RingFeature
import md.thomas.openoura.ble.KeyDisplay
import md.thomas.openoura.ble.KeyRevealed
import md.thomas.openoura.ble.RingFeatureTable
import md.thomas.openoura.ble.RingFeatures
import md.thomas.openoura.ble.RingPairing
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.ble.SyncEngine
import md.thomas.openoura.ble.displayNote
import md.thomas.openoura.ble.ringKeyFileName
import md.thomas.openoura.ble.rowDisplay
import md.thomas.openoura.ble.switchOn
import md.thomas.openoura.diag.Diagnostics
import md.thomas.openoura.store.DatabaseExport
import md.thomas.openoura.store.DatabaseImport
import md.thomas.openoura.store.RingKeyStore
import md.thomas.openoura.store.isValidRingKey

/**
 * Pairing instructions, the 32-hex ring-key field, the sync control and a copyable
 * diagnostics transcript. Port of `SyncView` in apps/ios/OuraApp/OuraApp.swift.
 */
@Composable
fun SyncScreen(ring: RingSync, onBack: () -> Unit, onSynced: () -> Unit) {
    val colors = Obs.colors
    val context = LocalContext.current
    var key by remember { mutableStateOf(RingKeyStore.load(context) ?: "") }
    var showDiagnostics by remember { mutableStateOf(false) }
    var permissionNote by remember { mutableStateOf<String?>(null) }
    var importNote by remember { mutableStateOf<String?>(null) }
    var exportNote by remember { mutableStateOf<String?>(null) }
    var diagNote by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Merge a database backup (e.g. from the desktop `oura` CLI) into the live store.
    // Additive and cursor-preserving — see DatabaseImport. Gated on `ring.busy` so it
    // never contends with a running sync's writes; the Rust side's busy_timeout is the
    // backstop for a scheduled worker that starts in the gap.
    val pickDatabase = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (ring.busy) {
            importNote = "can't import while a sync is running — wait for it to finish"
            return@rememberLauncherForActivityResult
        }
        importNote = "importing…"
        scope.launch {
            val note = when (val result = DatabaseImport.merge(context, uri)) {
                is DatabaseImport.Result.Merged -> {
                    val r = result.report
                    "merged ${r.eventsInserted} new event(s), skipped ${r.eventsDuplicated} duplicate(s) — sync cursor unchanged"
                }
                is DatabaseImport.Result.Failed -> "import failed: ${result.message}"
            }
            importNote = note
            if (note.startsWith("merged")) onSynced()
        }
    }

    // Export the live database to a file the user picks (e.g. Downloads) so it can be
    // moved off the device. VACUUM INTO gives one consistent copy — see DatabaseExport.
    val createDatabase = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (ring.busy) {
            exportNote = "can't export while a sync is running — wait for it to finish"
            return@rememberLauncherForActivityResult
        }
        val cloud = cloudProviderName(uri.authority)
        exportNote = if (cloud == null) "exporting…" else "exporting to $cloud…"
        scope.launch {
            exportNote = when (val result = DatabaseExport.exportTo(context, uri)) {
                is DatabaseExport.Result.Exported ->
                    if (cloud == null) "exported ${formatBytes(result.bytes)}"
                    else "exported ${formatBytes(result.bytes)} to $cloud — $cloud may show the " +
                        "file with 0 bytes until its own upload finishes. The upload runs in " +
                        "the background. Pick Downloads (or another on-device folder) for an " +
                        "instant file."
                is DatabaseExport.Result.Failed -> "export failed: ${result.message}"
            }
        }
    }

    // Pairing + factory reset (redesign 46/47): the same short-lived ring session as the
    // feature toggles, so the same gates. Pairing works with NO key stored — that is the
    // point: it mints one on the phone and shows it exactly once, copy + save-file behind
    // an explicit warning. The wipe rides a two-screen warned gate (resetStep 1 → 2).
    var pairPending by remember { mutableStateOf(false) }
    var pairNote by remember { mutableStateOf<String?>(null) }
    var revealedKey by remember { mutableStateOf<KeyRevealed?>(null) }
    var keyShown by remember { mutableStateOf(false) }
    var savedKeyNote by remember { mutableStateOf<String?>(null) }
    var pendingInstallKey by remember { mutableStateOf<String?>(null) }
    var pendingPair by remember { mutableStateOf(false) }
    var pendingReset by remember { mutableStateOf(false) }
    var resetStep by remember { mutableStateOf(0) }
    var resetPending by remember { mutableStateOf(false) }
    var resetNote by remember { mutableStateOf<String?>(null) }

    fun startPairing(existingKeyHex: String?) {
        if (pairPending || ring.busy || SyncEngine.isRunning()) {
            if (ring.busy || SyncEngine.isRunning()) pairNote = "sync in progress — try after"
            return
        }
        pairPending = true
        pairNote = if (existingKeyHex.isNullOrEmpty()) "pairing…" else "installing that key…"
        scope.launch {
            val result = RingPairing.pair(context, scope, existingKeyHex)
            pairPending = false
            pairNote = result.line
            result.report?.let { revealedKey = KeyRevealed(it.serial, it.keyHex, it.minted) }
        }
    }

    fun runFactoryReset() {
        if (resetPending) return
        if (ring.busy || SyncEngine.isRunning()) {
            resetNote = "sync in progress — reset after it finishes"
            return
        }
        resetPending = true
        resetNote = "resetting the ring…"
        scope.launch {
            val result = RingPairing.factoryReset(context, scope)
            resetPending = false
            resetNote = result.line
            if (!result.bad) {
                // The ring no longer answers to the stored key; the reveal card and
                // gate are meaningless afterwards.
                revealedKey = null
                keyShown = false
                resetStep = 0
                pairNote = null
            }
        }
    }

    // Pairing needs only the BLE grants (a seconds-long session, no ongoing
    // notification) and — unlike the sync button — never starts a sync afterwards.
    val pairPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val install = pendingInstallKey
        val wasPair = pendingPair
        val wasReset = pendingReset
        pendingInstallKey = null
        pendingPair = false
        pendingReset = false
        if (!BlePermissions.granted(context)) {
            pairNote = "needs Bluetooth permission — grant it to pair or reset the ring"
        } else if (wasReset) {
            runFactoryReset()
        } else if (wasPair) {
            startPairing(install)
        }
    }

    fun requestPairing(existingKeyHex: String? = null) {
        val missing = BlePermissions.missing(context)
        if (missing.isNotEmpty()) {
            pendingInstallKey = existingKeyHex
            pendingPair = true
            pairPermissionLauncher.launch(missing.toTypedArray())
            return
        }
        startPairing(existingKeyHex)
    }

    // Save-key-file export: the key leaving the phone is a deliberate, warned user
    // gesture (the system file picker), never an automatic event.
    val saveKeyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val reveal = revealedKey
        if (uri == null) {
            savedKeyNote = "save cancelled — copy the key instead if you need it now"
            return@rememberLauncherForActivityResult
        }
        if (reveal == null) return@rememberLauncherForActivityResult
        val wrote = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(reveal.keyHex.toByteArray()) } != null
        }.getOrDefault(false)
        savedKeyNote = if (wrote) "key file written — keep it somewhere safe"
        else "couldn't write the file — use copy instead"
    }

    // Save the diagnostics transcript (plus any retained crash logs) to a text file the
    // user picks - the paper trail for bug reports happens off the device (redesign 49).
    val saveDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) {
            diagNote = "export cancelled."
            return@rememberLauncherForActivityResult
        }
        val text = Diagnostics.exportText(context)
        val wrote = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(text.toByteArray())
            } != null
        }.getOrDefault(false)
        diagNote = if (wrote) "exported ${formatBytes(text.length.toLong())} of diagnostics."
        else "couldn't write the file — copy all still works."
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Only the Bluetooth grants gate the sync; a denied POST_NOTIFICATIONS just hides the
        // ongoing notification, so check the live grant state rather than the returned map.
        if (BlePermissions.granted(context)) {
            permissionNote = null
            if (isValidRingKey(key)) ring.sync()
        } else {
            permissionNote = BlePermissions.rationale()
        }
    }

    // Ring features (redesign 45): the display fallback starts from what was last set on
    // this phone; the ring's own answers replace it when a session reads them. One tap =
    // one short-lived session (RingFeatures.applyToggle); the segment only moves when the
    // ring actually accepted the change, so a refusal leaves the row where it was.
    val featureStates = remember {
        mutableStateOf(
            RingFeatureTable.toggleable.associate { f -> f.id to RingFeatures.displayFromPrefs(context, f.id) }
        )
    }
    var pendingFeature by remember { mutableStateOf<UByte?>(null) }
    var pendingToggle by remember { mutableStateOf<Pair<UByte, Boolean>?>(null) }
    val featureNotes = remember { mutableStateOf<Map<UByte, FeatureNote>>(emptyMap()) }

    fun setFeatureNote(feature: UByte, note: FeatureNote) {
        featureNotes.value = featureNotes.value + (feature to note)
    }

    fun applyFeatureToggle(feature: UByte, on: Boolean) {
        pendingFeature = feature
        setFeatureNote(feature, FeatureNote("applying…", false))
        scope.launch {
            val result = RingFeatures.applyToggle(context, scope, feature, on)
            pendingFeature = null
            setFeatureNote(feature, FeatureNote(result.line, result.bad))
            val states = featureStates.value.toMutableMap()
            result.confirmed.forEach { (id, mode) ->
                states[id] = rowDisplay(mode, RingFeatures.lastSet(context, id))
            }
            states[feature] = rowDisplay(result.confirmed[feature], RingFeatures.lastSet(context, feature))
            featureStates.value = states
        }
    }

    // Feature toggles need only the BLE grants (no ongoing notification — the session is
    // seconds long), so they ask for a different set than the sync button and, unlike it,
    // never start a sync afterwards: the grant callback just applies the pending tap.
    val featurePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val pending = pendingToggle
        pendingToggle = null
        if (BlePermissions.granted(context) && pending != null) {
            applyFeatureToggle(pending.first, pending.second)
        } else {
            pending?.first?.let {
                setFeatureNote(it, FeatureNote("needs Bluetooth permission — grant it to toggle ring features", true))
            }
        }
    }

    fun toggleFeature(feature: RingFeature, on: Boolean) {
        // One session at a time — the ring serves a single BLE link.
        if (pendingFeature != null) return
        if (ring.busy || SyncEngine.isRunning()) {
            setFeatureNote(feature.id, FeatureNote("sync in progress — try after", true))
            return
        }
        val missing = BlePermissions.missing(context)
        if (missing.isNotEmpty()) {
            pendingToggle = feature.id to on
            featurePermissionLauncher.launch(missing.toTypedArray())
            return
        }
        applyFeatureToggle(feature.id, on)
    }

    // A completed sync should refresh what is on screen behind this sheet.
    LaunchedEffect(ring.lastSummary) {
        if (ring.lastSummary != null) onSynced()
    }

    Sheet("Sync", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                // Ticket 29: utility screen — keep content clear of the system bar inset.
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = systemBottomInset(),
                ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                "Put the ring on its charger. A worn ring advertises only intermittently, and " +
                    "it holds a single Bluetooth link — if the official app is connected on " +
                    "another phone, nothing here will find it.",
                fontFamily = Obs.prose,
                fontSize = 14.sp,
                color = colors.ink2,
            )

            Rule("ring auth key")
            BasicTextField(
                value = key,
                onValueChange = {
                    key = it.trim()
                    // Persist as soon as it is a valid key, not only after a successful
                    // sync — so a typed key survives an app restart even if the first
                    // sync attempt fails or is interrupted. Stored Keystore-encrypted.
                    if (isValidRingKey(key)) RingKeyStore.save(context, key)
                },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Obs.ui, fontSize = 14.sp, color = colors.ink),
                cursorBrush = SolidColor(colors.ink),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.rule.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            )
            Text(
                if (key.isEmpty()) "32 hex characters, exported from the phone that onboarded this ring."
                else if (isValidRingKey(key)) "Looks like a valid key."
                else "A ring key is exactly 32 hex characters — this one is ${key.length}.",
                fontFamily = Obs.ui,
                fontSize = 11.sp,
                color = if (key.isEmpty() || isValidRingKey(key)) colors.muted else colors.bad,
            )

            Rule("pair a ring")
            Text(
                "No desktop needed. Pairing installs a fresh key on a factory-reset ring " +
                    "and shows it once — save it before dismissing. A ring that already " +
                    "holds a key refuses pairing until it is factory-reset.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionRowInline(if (pairPending) "pairing…" else "Pair a new ring") {
                    if (!pairPending) requestPairing()
                }
                if (isValidRingKey(key)) {
                    ActionRowInline(if (pairPending) "working…" else "Install this pasted key") {
                        if (!pairPending) requestPairing(existingKeyHex = key)
                    }
                }
            }
            pairNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }
            revealedKey?.let { reveal ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bad.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(reveal.headline, fontFamily = Obs.ui, fontSize = 13.sp, color = colors.ink)
                    Text(
                        KeyDisplay(reveal.keyHex, revealed = keyShown).text,
                        modifier = Modifier.fillMaxWidth(),
                        fontFamily = Obs.ui,
                        fontSize = 14.sp,
                        color = colors.ink,
                    )
                    Text(reveal.warning, fontFamily = Obs.prose, fontSize = 12.sp, color = colors.bad)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionRowInline(if (keyShown) "hide key" else "reveal") { keyShown = !keyShown }
                        ActionRowInline("copy") { RingPairing.copyToClipboard(context, reveal.keyHex) }
                        ActionRowInline("save key file…") {
                            saveKeyLauncher.launch(ringKeyFileName(reveal.serial))
                        }
                        ActionRowInline("done") {
                            revealedKey = null
                            keyShown = false
                            savedKeyNote = null
                        }
                    }
                    savedKeyNote?.let {
                        Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
                    }
                }
            }

            ActionRow(if (ring.busy) "Syncing…" else "Connect & Sync") {
                if (ring.busy) return@ActionRow
                // Ask for any missing Bluetooth grants and — on API 33+ — notification
                // permission so the ongoing sync notification is visible. The sync starts
                // from the launcher callback once Bluetooth is granted.
                val toRequest = syncPermissionsToRequest(context)
                if (toRequest.isNotEmpty()) {
                    permissionLauncher.launch(toRequest)
                } else {
                    ring.sync()
                }
            }
            permissionNote?.let {
                Text(it, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.bad)
            }
            if (ring.status.isNotEmpty()) {
                Text(ring.status, fontFamily = Obs.ui, fontSize = 12.sp, color = colors.ink2)
            }
            ring.lastSummary?.let { report ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ObsStat("serial", report.serial)
                    ObsStat("events synced", "${report.eventsSynced}")
                    ObsStat("newly inserted", "${report.inserted}")
                    ObsStat("next cursor", "${report.nextCursor}")
                }
            }

            Rule("ring features")
            Text(
                "Toggle the ring's background measurements. The ring is the gatekeeper — it " +
                    "refuses what its firmware or account doesn't allow, and the row says so. " +
                    "When it won't answer status reads, a row shows what you last set here.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            RingFeatureTable.toggleable.forEach { feature ->
                FeatureRow(
                    feature = feature,
                    display = featureStates.value[feature.id] ?: FeatureRowDisplay.UNKNOWN,
                    note = featureNotes.value[feature.id],
                    pending = pendingFeature == feature.id,
                    onToggle = { on -> toggleFeature(feature, on) },
                )
            }

            Rule("database backup")
            ActionRow("Export database…") { createDatabase.launch("oura-export.db") }
            Text(
                "Writes a clean, single-file copy of the database on this phone — your ring " +
                    "records, not the ring key. Save it somewhere you can reach (e.g. Downloads), " +
                    "then move it off the device.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            exportNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }
            ActionRow("Merge database backup…") { pickDatabase.launch(arrayOf("*/*")) }
            Text(
                "Adds records from a backup file (e.g. exported from the desktop app) into the " +
                    "database on this phone. Records already here are skipped, nothing is deleted, " +
                    "and the sync cursor is left alone — the next sync resumes where it left off.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            importNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }

            Rule("danger zone")
            ActionRow("Reset local sync database") { ring.resetLocalDatabase() }
            Text(
                "Deletes the synced database only. Your ring keeps its history, and the next " +
                    "sync drains it again from the start.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )

            // Factory-reset the RING (redesign 47): two sequential warning screens, no
            // shortcut. Step 1 says what dies; step 2 is the notice of what follows and
            // names the exact serial the core will refuse to wipe any other ring for.
            ActionRow(if (resetPending) "Resetting the ring…" else "Factory-reset the ring") {
                if (!resetPending && resetStep == 0) {
                    resetNote = null
                    if (RingPairing.storedSerial(context) == null) {
                        resetNote = "this app never paired a ring, so it holds no serial to guard " +
                            "the wipe — pair a ring on this screen first, or reset from the desktop tooling"
                    } else {
                        resetStep = 1
                    }
                }
            }
            Text(
                "Wipes the ring itself back to factory state — its key, its bond, and " +
                    "anything it hasn't synced yet. Use it to hand the ring on or start over.",
                fontFamily = Obs.prose,
                fontSize = 12.sp,
                color = colors.muted,
            )
            if (resetStep == 1) {
                WarningCard(
                    body = RingPairing.resetWarningBody,
                    confirm = "Continue",
                    onConfirm = { resetStep = 2 },
                    onCancel = { resetStep = 0; resetNote = null },
                )
            } else if (resetStep == 2) {
                val serial = RingPairing.storedSerial(context)
                WarningCard(
                    body = RingPairing.resetNoticeBody(serial),
                    confirm = RingPairing.resetConfirmLabel(serial),
                    onConfirm = {
                        val missing = BlePermissions.missing(context)
                        if (missing.isNotEmpty()) {
                            pendingReset = true
                            pairPermissionLauncher.launch(missing.toTypedArray())
                        } else {
                            runFactoryReset()
                        }
                    },
                    onCancel = { resetStep = 0; resetNote = null },
                )
                Text(
                    "second warning — confirming now sends the wipe to the ring",
                    fontFamily = Obs.ui,
                    fontSize = 11.sp,
                    color = colors.bad,
                )
            }
            resetNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }

            Rule("diagnostics")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Segmented(
                    options = listOf("hide", "show"),
                    selectedIndex = if (showDiagnostics) 1 else 0,
                    onSelect = { showDiagnostics = it == 1 },
                )
                Spacer(Modifier.weight(1f))
                ActionRowInline("copy all") { copyDiagnostics(context) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionRowInline("export") {
                    saveDiagnosticsLauncher.launch(
                        diagnosticsFileName(java.util.Date()),
                    )
                }
                ActionRowInline("clear") {
                    val deleted = Diagnostics.clear(context)
                    diagNote = "Cleared the transcript" +
                        if (deleted > 0) " and deleted $deleted crash log(s)." else "."
                }
                ActionRowInline("share") {
                    // Write the same payload to a cache file the FileProvider can expose
                    // (and only that folder), then hand it straight to the share sheet -
                    // no save-then-attach detour (redesign 50).
                    val outcome = runCatching {
                        val dir = java.io.File(context.cacheDir, "diagnostics-share").apply { mkdirs() }
                        dir.listFiles()?.forEach { it.delete() }
                        val name = diagnosticsFileName(java.util.Date())
                        java.io.File(dir, name).writeText(Diagnostics.exportText(context))
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context, "${context.packageName}.fileprovider", java.io.File(dir, name),
                        )
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(android.content.Intent.createChooser(send, null))
                        name
                    }
                    diagNote = outcome.getOrNull()?.let { "opened the share sheet with $it." }
                        ?: "couldn't start the share: ${outcome.exceptionOrNull()?.message}"
                }
            }
            diagNote?.let {
                Text(it, fontFamily = Obs.ui, fontSize = 11.sp, color = colors.ink2)
            }
            if (showDiagnostics) {
                val crashes = remember { Diagnostics.previousCrashes(context) }
                if (crashes.isNotEmpty()) {
                    Text(
                        "${crashes.size} previous crash log(s) retained; 'copy all' includes them.",
                        fontFamily = Obs.ui,
                        fontSize = 11.sp,
                        color = colors.bad,
                    )
                }
                Text(
                    Diagnostics.transcript().takeLast(20_000),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .background(colors.rule.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                    fontFamily = Obs.ui,
                    fontSize = 10.sp,
                    color = colors.ink2,
                )
            }
        }
    }
}

/** One ring-feature row: label, the off/on segment, and the honest result line. */
private data class FeatureNote(val text: String, val bad: Boolean)

@Composable
private fun FeatureRow(
    feature: RingFeature,
    display: FeatureRowDisplay,
    note: FeatureNote?,
    pending: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = Obs.colors
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                feature.label,
                modifier = Modifier.weight(1f),
                fontFamily = Obs.ui,
                fontSize = 13.sp,
                color = colors.ink,
            )
            Segmented(
                options = listOf("off", "on"),
                selectedIndex = if (switchOn(display)) 1 else 0,
                onSelect = { onToggle(it == 1) },
            )
        }
        Text(
            note?.text ?: displayNote(display),
            fontFamily = Obs.ui,
            fontSize = 11.sp,
            color = when {
                pending -> colors.muted
                note?.bad == true -> colors.bad
                else -> colors.ink2
            },
        )
    }
}

/**
 * One warned confirmation card (factory-reset gate screens 1 and 2): the full body is
 * the warning, so the buttons stay small and the copy carries the weight.
 */
@Composable
private fun WarningCard(body: String, confirm: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val colors = Obs.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bad.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
            .border(1.dp, colors.bad.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(body, fontFamily = Obs.prose, fontSize = 13.sp, color = colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionRowInline("Cancel") { onCancel() }
            Text(
                confirm,
                modifier = Modifier
                    .clickable(onClick = onConfirm)
                    .background(colors.bad.copy(alpha = 0.15f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                fontFamily = Obs.ui,
                fontSize = 12.sp,
                color = colors.bad,
            )
        }
    }
}

@Composable
private fun ActionRowInline(label: String, onClick: () -> Unit) {
    val colors = Obs.colors
    Text(
        label,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(colors.rule.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        fontFamily = Obs.ui,
        fontSize = 12.sp,
        color = colors.ink,
    )
}

/**
 * The permissions to ask for before a manual sync: any missing Bluetooth grants, plus
 * POST_NOTIFICATIONS on API 33+ so the ongoing sync notification can show. The notification
 * grant is best-effort — a denial doesn't stop the sync, only hides its notification.
 */
private fun syncPermissionsToRequest(context: Context): Array<String> {
    val ble = BlePermissions.missing(context)
    val notif = if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
    return (ble + notif).toTypedArray()
}

private fun copyDiagnostics(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("open oura diagnostics", Diagnostics.exportText(context)))
}

/**
 * Default name for the diagnostics export file: sortable, collision-resistant, and the
 * same stamp shape the crash log files already use.
 */
internal fun diagnosticsFileName(
    date: java.util.Date,
    format: java.text.SimpleDateFormat = java.text.SimpleDateFormat(
        "yyyyMMdd-HHmmss", java.util.Locale.US,
    ),
): String = "openoura-diagnostics-${format.format(date)}.txt"

/**
 * Names the cloud-backed document providers this app knows from the picked file's SAF
 * authority, lower-cased. The Export database copy adds an upload warning for these
 * only: an unknown provider gets no claim in either direction. A cloud location is
 * not a failure — the app's write completes; the provider uploads afterwards.
 */
internal fun cloudProviderName(authority: String?): String? {
    val a = authority?.lowercase() ?: return null
    return when {
        a.contains("docs.storage") -> "Google Drive"
        a.contains("skydrive") -> "OneDrive"
        a.contains("dropbox") -> "Dropbox"
        else -> null
    }
}

/** Human-readable size for the export status line. */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
