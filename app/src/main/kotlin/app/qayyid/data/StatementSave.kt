package app.qayyid.data

import java.io.OutputStream

/**
 * Writing an exported statement to the file the merchant picked. One place, because the two screens that export
 * statements used to each carry their own copy of this, and only one of them checked that the write happened: a storage
 * provider that answers with no stream (which is what a revoked permission looks like) left the wallet screen saying
 * "saved" with nothing on disk.
 *
 * The rule: true only when every byte was written. No stream, a throw while opening, or a throw while writing are all
 * false, and the screen says so instead of claiming a file it does not have.
 */
object StatementSave {
    /**
     * Writes [bytes] to the stream [open] returns and closes it. [open] is called inside the same guard as the write,
     * because opening is where a refused permission shows up.
     */
    fun write(bytes: ByteArray, open: () -> OutputStream?): Boolean {
        return try {
            val out = open() ?: return false
            out.use { it.write(bytes) }
            true
        } catch (_: Exception) {
            false
        }
    }
}
