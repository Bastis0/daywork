package de.daywork.android

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import de.daywork.app.platform.FilePort
import de.daywork.app.platform.PickedFile
import de.daywork.app.platform.SaveResult
import de.daywork.core.importer.Csv
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Storage Access Framework. One per process: the activity may be recreated (rotation) while the file dialog is open. */
object AndroidFilePort : FilePort {
    private var launcher: ActivityResultLauncher<Intent>? = null
    private var pending: CompletableDeferred<Intent?>? = null
    private lateinit var app: Context

    /** Call in `onCreate`. */
    fun attach(activity: ComponentActivity) {
        app = activity.applicationContext
        launcher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            pending?.complete(if (r.resultCode == Activity.RESULT_OK) r.data else null)
            pending = null
        }
    }

    private suspend fun launch(intent: Intent): Intent? = withContext(Dispatchers.Main) {
        pending?.complete(null)
        val d = CompletableDeferred<Intent?>()
        pending = d
        (launcher ?: throw IOException("no activity")).launch(intent)
        d.await()
    }

    override suspend fun openCsv(): List<PickedFile> {
        // Providers report CSV under many types (text/csv, text/comma-separated-values, octet-stream …).
        val data = launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
        ) ?: return emptyList()
        val uris = data.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        return withContext(Dispatchers.IO) {
            uris.map { uri ->
                val input = app.contentResolver.openInputStream(uri) ?: throw IOException("cannot open")
                PickedFile(name(uri), input.use { it.readAtMost(Csv.MAX_BYTES + 1) })
            }
        }
    }

    private fun InputStream.readAtMost(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun name(uri: Uri): String = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "CSV"

    /** The dialog has created the file already; a failed export must not leave it behind empty. Anything with content stays. */
    private fun removeIfEmpty(uri: Uri) {
        runCatching {
            val empty = app.contentResolver.openInputStream(uri)?.use { it.read() } == -1
            if (empty) DocumentsContract.deleteDocument(app.contentResolver, uri)
        }
    }

    override suspend fun save(name: String, mime: String, bytes: ByteArray): SaveResult = try {
        val uri = launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name))?.data
        if (uri == null) SaveResult.CANCELLED
        else withContext(Dispatchers.IO) {
            try {
                (app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot open")).use { it.write(bytes) }
                SaveResult.SAVED
            } catch (e: IOException) {
                removeIfEmpty(uri)
                throw e
            }
        }
    } catch (e: IOException) {
        SaveResult.FAILED
    } catch (e: SecurityException) {
        SaveResult.FAILED
    } catch (e: ActivityNotFoundException) {
        SaveResult.FAILED
    }
}
