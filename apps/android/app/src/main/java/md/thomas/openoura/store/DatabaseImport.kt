package md.thomas.openoura.store

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import md.thomas.openoura.diag.Diagnostics.log
import uniffi.oura_core.MergeReport
import uniffi.oura_core.mergeDatabase
import java.io.File

/**
 * Imports a database backup (e.g. one exported from the desktop `oura` CLI) by merging
 * it into the live synced store — the import half of the Android backup/restore story,
 * the mirror of [`md.thomas.openoura.ble.RingSync.resetLocalDatabase`]'s opposite end.
 *
 * The merge is additive and idempotent: rows the live store already has are skipped,
 * and the sync cursor is never moved, so importing never loses what this device synced
 * nor resets where the next ring sync resumes. The merge itself lives in `merge_database`
 * (oura-core); this only stages the picked content:// file to a real path SQLite can open.
 */
object DatabaseImport {

    /** Outcome of an import attempt, ready to render as a status line. */
    sealed interface Result {
        data class Merged(val report: MergeReport) : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Copy the picked document into the cache, then merge it into the writable DB at
     * [DB.writePath]. Runs on [Dispatchers.IO]; a picked URI is a content:// that SQLite
     * cannot open directly, so it is staged to a real file first and removed afterwards.
     */
    suspend fun merge(context: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        val staged = File(context.cacheDir, "import-${System.currentTimeMillis()}.db")
        try {
            val opened = context.contentResolver.openInputStream(uri)
            if (opened == null) return@withContext Result.Failed("could not read the picked file")
            opened.use { input -> staged.outputStream().use { input.copyTo(it) } }
            val report = mergeDatabase(DB.writePath(context), staged.absolutePath)
            log(
                "db",
                "merged backup: +${report.eventsInserted} events, " +
                    "${report.eventsDuplicated} duplicates skipped, cursor=${report.cursor}",
            )
            Result.Merged(report)
        } catch (e: Throwable) {
            log("db", "import failed: ${e.message ?: e.toString()}")
            Result.Failed(e.message ?: e.toString())
        } finally {
            staged.delete()
        }
    }
}