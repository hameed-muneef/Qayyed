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
        "txt" -> "text/plain"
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

    private val WA_PACKAGES = WhatsApp.PACKAGES

    /**
     * The file written to cache and the send intent built, without starting anything. The disk work is the caller's to do off
     * the main thread; [startSend] is then the only part that touches the screen.
     */
    fun whatsappSend(ctx: Context, f: StatementFile, text: String?): Intent {
        val chooser = intent(ctx, f, "", text)
        @Suppress("DEPRECATION") return chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
    }

    /** Starts a send intent built by [whatsappSend] straight into WhatsApp or WhatsApp Business, never the chooser. */
    fun startSend(ctx: Context, send: Intent) {
        var last: android.content.ActivityNotFoundException? = null
        for (pkg in WA_PACKAGES) {
            try { ctx.startActivity(Intent(send).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { ctx !is android.app.Activity } ?: 0)); return }
            catch (e: android.content.ActivityNotFoundException) { last = e }
        }
        throw last ?: android.content.ActivityNotFoundException()
    }

    /** Starts the share straight into WhatsApp (or WhatsApp Business) only, never the all-apps chooser. Throws ActivityNotFoundException when neither is installed. */
    fun startWhatsapp(ctx: Context, f: StatementFile, text: String?) = startSend(ctx, whatsappSend(ctx, f, text))

    /** Opens a wa.me link in WhatsApp only (never the browser). Throws ActivityNotFoundException when WhatsApp is missing. */
    fun openWhatsappLink(ctx: Context, link: String) {
        var last: android.content.ActivityNotFoundException? = null
        for (pkg in WA_PACKAGES) {
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { ctx !is android.app.Activity } ?: 0)); return }
            catch (e: android.content.ActivityNotFoundException) { last = e }
        }
        throw last ?: android.content.ActivityNotFoundException()
    }

    /** Called at app start: no statement copy stays in the cache longer than needed. */
    fun clean(ctx: Context) { File(ctx.cacheDir, DIR).listFiles()?.forEach { it.delete() } }
}
