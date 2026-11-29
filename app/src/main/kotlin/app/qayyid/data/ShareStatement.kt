package app.qayyid.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Sends a statement file through the Android share sheet. Always started by an explicit tap, never in the background.
 * The file is copied to the cache folder (exposed only through the FileProvider), old copies are removed first, and no network is used.
 */
object ShareStatement {
    private const val DIR = "shared"

    fun mimeOf(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "csv" -> "text/csv"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }

    /** Writes [f] to cache/shared and returns the share intent (chooser). Throws on a write error: the caller shows the failure message. */
    fun intent(ctx: Context, f: StatementFile, title: String, text: String? = null): Intent {
        val dir = File(ctx.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val name = f.fileName.replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        val file = File(dir, name).apply { writeBytes(f.bytes) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(name)
            putExtra(Intent.EXTRA_STREAM, uri)
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Called at app start: no statement copy stays in the cache longer than needed. */
    fun clean(ctx: Context) { File(ctx.cacheDir, DIR).listFiles()?.forEach { it.delete() } }
}
