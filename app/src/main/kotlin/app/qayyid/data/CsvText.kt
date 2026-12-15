package app.qayyid.data

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * The text of a merchant's CSV file, decoded before anything reads it.
 *
 * A CSV out of Excel is not always UTF-8: on a Windows machine with an Arabic locale it is written in the system code page, and
 * reading those bytes as UTF-8 turns every name into question marks - which the importer would then happily create as customers.
 * So the order is: a byte-order mark wins, then strict UTF-8 (a decode that fails on a bad byte is not UTF-8), and then
 * windows-1256, the code page Excel uses for Arabic. Nothing is guessed beyond that: a file that is neither is refused by the
 * caller rather than read as a page of noise.
 */
object CsvText {
    /** The encodings tried, in order. Exposed so the caller can say which one it used if it ever matters. */
    fun decode(bytes: ByteArray): Pair<String, String>? {
        if (bytes.isEmpty()) return "" to "UTF-8"
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        if (bytes.size >= 3 && bytes[0] == utf8Bom[0] && bytes[1] == utf8Bom[1] && bytes[2] == utf8Bom[2]) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8) to "UTF-8"
        }
        strictUtf8(bytes)?.let { return it to "UTF-8" }
        return runCatching { String(bytes, Charset.forName("windows-1256")) to "windows-1256" }.getOrNull()
    }

    /** UTF-8 or null: a single invalid byte means the file is not UTF-8, however much of it decoded. */
    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
