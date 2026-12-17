package md.thomas.openoura.store

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import md.thomas.openoura.diag.Diagnostics.log
import uniffi.oura_core.backupDatabase
import java.io.File

/**
 * Exports the live synced database to a file the user can reach — the export half of
 * the Android backup/restore story, the mirror of [`DatabaseImport`].
 *
 * Uses `backup_database` (SQLite `VACUUM INTO`), not a raw file copy: the store runs in
 * WAL mode, so the `.db` alone can be missing the newest events, and VACUUM INTO folds
 * the write-ahead log in and produces one consistent, self-contained file. It reads the
 * source without modifying it. The ring auth key is never part of the database, so the
 * export carries ring records only.
 */
object DatabaseExport {

    /** Outcome of an export attempt, ready to render as a status line. */
    sealed interface Result {
        data class Exported(val bytes: Long) : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Write a clean copy of the DB at [DB.readPath] into the picked [uri]. Runs on
     * [Dispatchers.IO]; VACUUM INTO needs a real filesystem path, so the copy is staged
     * to the cache and streamed to the content:// destination, then removed.
     */
    suspend fun exportTo(context: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        val staged = File(context.cacheDir, "export-${System.currentTimeMillis()}.db")
        try {
            val bytes = backupDatabase(DB.readPath(context), staged.absolutePath).toLong()
            val out = context.contentResolver.openOutputStream(uri)
            if (out == null) return@withContext Result.Failed("could not open the destination")
            out.use { dest -> staged.inputStream().use { src -> src.copyTo(dest) } }
            log("db", "exported database: $bytes bytes")
            Result.Exported(bytes)
        } catch (e: Throwable) {
            log("db", "export failed: ${e.message ?: e.toString()}")
            Result.Failed(e.message ?: e.toString())
        } finally {
            staged.delete()
        }
    }
}