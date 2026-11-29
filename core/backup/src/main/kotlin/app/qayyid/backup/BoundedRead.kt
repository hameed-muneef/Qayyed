package app.qayyid.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Reads a whole file into memory, but only if it is no bigger than [max] bytes. A restore reads the chosen file into
 * memory, so a wrong pick (a video, a huge download) must come back as "not a backup", never as an out-of-memory crash.
 */
object BoundedRead {
    /** A real backup is a few MB even with tens of thousands of entries; 256 MB is far above that. */
    const val MAX_BACKUP_BYTES = 256 * 1024 * 1024

    /** The bytes, or null when the stream holds more than [max] bytes or memory runs out. */
    fun readUpTo(input: InputStream, max: Int = MAX_BACKUP_BYTES): ByteArray? {
        return try {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > max) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
