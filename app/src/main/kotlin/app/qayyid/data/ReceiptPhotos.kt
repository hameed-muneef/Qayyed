package app.qayyid.data

import android.content.Context
import java.io.File

/**
 * The photo of a receipt, attached to one debt or one payment.
 *
 * Kept as a file next to the book rather than as a column: the ledger's own rule is that an entry is never edited, so the
 * attachment is a fact about an entry id that never changes, and adding a table would mean a Room migration and a new schema
 * file for something no query reads. The file is named after the entry, so an entry has one photo, and deleting the photo
 * deletes that one file.
 *
 * Nothing here reads the network, asks for a permission or leaves the app's private directory: the picker hands over a stream
 * and the bytes are copied in. The photo is NOT in the encrypted backup yet, and [fileName] says so where a reader will look -
 * that gap is the owner's to decide on, because a backup that silently drops a receipt is worse than one that says it has none.
 */
object ReceiptPhotos {
    /** The directory the photos live in, inside the app's own files. */
    fun dir(ctx: Context): File = File(ctx.filesDir, "receipts")

    /** What the picker may hand over. A phone photo is a few megabytes; anything far larger is not a receipt. */
    const val MAX_BYTES: Long = 8L * 1024L * 1024L

    /**
     * The file name for one entry's photo.
     *
     * The entry id is a ULID, but it is written here from whatever the caller holds, so every character that is not safe in a
     * file name becomes '_' and a leading dot is refused: a name that walks up a directory would write a photo outside the
     * folder, and one starting with a dot would be hidden from the list that cleans the folder.
     */
    fun fileName(entryId: String): String {
        val safe = entryId.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }.joinToString("")
        val trimmed = safe.trimStart('.')
        return (if (trimmed.isEmpty()) "entry" else trimmed) + ".jpg"
    }

    /** Whether a photo of this size may be kept. */
    fun accepts(byteCount: Long): Boolean = byteCount in 1..MAX_BYTES

    fun file(ctx: Context, entryId: String): File = File(dir(ctx), fileName(entryId))

    fun has(ctx: Context, entryId: String): Boolean = file(ctx, entryId).let { it.isFile && it.length() > 0L }

    /**
     * Writes the photo for [entryId], replacing any photo it already had. A size the picker should not have produced is refused
     * rather than stored: [accepts] is the rule, and the caller says so on screen.
     */
    fun save(ctx: Context, entryId: String, bytes: ByteArray): Boolean {
        if (!accepts(bytes.size.toLong())) return false
        val target = file(ctx, entryId)
        target.parentFile?.mkdirs()
        // Written beside the target and renamed over it, so a failure halfway through never leaves half a photo where a whole
        // one was: the merchant would see a broken receipt and have no way to know it was his phone, not his money.
        val temp = File(target.parentFile, target.name + ".part")
        return runCatching {
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }.getOrDefault(false)
    }

    fun read(ctx: Context, entryId: String): ByteArray? =
        runCatching { file(ctx, entryId).takeIf { it.isFile }?.readBytes() }.getOrNull()

    fun remove(ctx: Context, entryId: String): Boolean =
        runCatching { file(ctx, entryId).takeIf { it.exists() }?.delete() ?: true }.getOrDefault(false)
}
