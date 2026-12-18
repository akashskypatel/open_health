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
import md.thomas.openoura.ble.RingSync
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
        exportNote = "exporting…"
        scope.launch {
            exportNote = when (val result = DatabaseExport.exportTo(context, uri)) {
                is DatabaseExport.Result.Exported -> "exported ${formatBytes(result.bytes)}"
                is DatabaseExport.Result.Failed -> "export failed: ${result.message}"
            }
        }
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
    Diagnostics.flush()
    val crashes = Diagnostics.previousCrashes(context).joinToString("\n\n") {
        "── ${it.name} ──\n${it.readText()}"
    }
    val text = buildString {
        append(Diagnostics.transcript())
        if (crashes.isNotEmpty()) {
            append("\n\n══ previous crashes ══\n")
            append(crashes)
        }
    }
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("open oura diagnostics", text))
}

/** Human-readable size for the export status line. */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
