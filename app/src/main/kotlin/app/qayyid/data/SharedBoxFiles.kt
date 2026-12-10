package app.qayyid.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.qayyid.domain.BoxFileKeep
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * The shared-box file on its way out and in. One text file, written to the cache folder (exposed only through the
 * FileProvider) and handed to the share sheet, or read whole from whatever the merchant picked. No network anywhere.
 *
 * The extension is ours so the file is recognisable when it comes back, and the MIME type is deliberately not text/plain:
 * a chat app that decides to preview or rewrite a text file would break the checksum, and the receiving phone would then
 * refuse a file that was fine when it left.
 */
object SharedBoxFiles {
    const val EXTENSION = "qayyidbox"
    const val MIME = "application/octet-stream"

    /**
     * Our own type, used only to recognise the file when a system hands it over without its name. It is never the type
     * the file is shared with: chat apps handle a generic binary file far more reliably than an unknown type.
     */
    const val TYPE = "application/x-qayyid-box"

    /** A file larger than this is not one of ours, and is refused before anything reads it into memory. */
    const val MAX_BYTES = 8 * 1024 * 1024

    private const val DIR = "box"

    /**
     * The name the merchant sees in the share sheet: the shop and the day, so a phone holding several files can tell them
     * apart. Only letters, digits, spaces, dashes and underscores survive, and the name is capped, so no name can escape
     * the cache folder or a filesystem limit.
     */
    fun fileName(day: String, boxName: String): String {
        val clean = boxName.trim().replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().replace(' ', '_').take(24)
        return (if (clean.isEmpty()) "box" else clean) + "_" + day + "." + EXTENSION
    }

    /** Writes [text] into the cache folder and returns the chooser. Throws on a write error: the caller shows the failure. */
    fun intent(ctx: Context, text: String, name: String, title: String): Intent =
        Intent.createChooser(sendIntent(ctx, text, name), title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /**
     * The same file, sent straight into WhatsApp or WhatsApp Business. Never the all-apps chooser and never the browser: the
     * merchant is told the file goes to a WhatsApp group, so that is the only place it can go. Throws
     * ActivityNotFoundException when neither is installed, and the caller says so instead of opening something else.
     */
    fun startWhatsapp(ctx: Context, text: String, name: String) = startSend(ctx, sendIntent(ctx, text, name))

    /** Starts a send intent built by [sendIntent] straight into WhatsApp or WhatsApp Business, never the chooser. */
    fun startSend(ctx: Context, send: Intent) {
        var last: android.content.ActivityNotFoundException? = null
        for (pkg in WhatsApp.PACKAGES) {
            try {
                ctx.startActivity(Intent(send).setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { ctx !is android.app.Activity } ?: 0))
                return
            } catch (e: android.content.ActivityNotFoundException) { last = e }
        }
        throw last ?: android.content.ActivityNotFoundException()
    }

    /**
     * The file, in the cache folder, as a send intent. Old copies are cleared by age, never all of them: the file this
     * intent names has to outlive the share sheet, because a cancelled handoff is re-shared from the same file and a URI
     * whose file was deleted under it has nothing to send. [BoxFileKeep] holds the age and the cap.
     */
    fun sendIntent(ctx: Context, text: String, name: String): Intent {
        val dir = File(ctx.cacheDir, DIR).apply { mkdirs() }
        BoxFileKeep.stale(dir.listFiles()?.map { it.name to it.lastModified() } ?: emptyList(), System.currentTimeMillis())
            .forEach { File(dir, it).delete() }
        val file = File(dir, name).apply { writeText(text) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Reads a file the merchant picked. Null means "not a file we can use": too large, or unreadable. */
    fun read(ctx: Context, uri: Uri): String? = readFrom { ctx.contentResolver.openInputStream(uri) }

    /**
     * The reading itself, separated so it can be tested without a phone: it refuses anything over the cap rather than
     * loading it, and decodes as UTF-8 because the file is written that way.
     */
    fun readFrom(open: () -> InputStream?): String? {
        val input = open() ?: return null
        val bytes = input.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_BYTES) return null
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }
}
