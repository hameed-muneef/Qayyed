package app.qayyid.backup

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.UUID

class WrongSecretException : Exception("wrong password or recovery key")
class CorruptBackupException(msg: String) : Exception(msg)
class NewerFormatException(val found: Int) : Exception("backup format $found is newer than supported")

sealed interface Secret {
    class Password(val chars: CharArray) : Secret
    class Recovery(val text: String) : Secret
}

/**
 * `.qyb` container, format version 1 (see docs/architecture/BACKUP_AND_RESTORE_DESIGN.md).
 * file = magic(8) | header_len(4, big endian) | header (JSON) | chunks
 * chunk = length(4) | AES-256-GCM(ciphertext+tag); nonce = prefix(4) | counter(8);
 * AAD = SHA-256(header) | counter(8) | lastFlag(1), so reordering, truncation and header edits are detected.
 * The data key is wrapped once per supplied secret: under the password when one is given, and always under the
 * recovery key. A scheduled backup passes no password (nobody is there to type one), so its file opens with the
 * recovery key only. No key from the phone is ever involved.
 */
object Qyb {
    /**
     * Highest container version this app reads. Version 1 = ledger only; version 2 = ledger plus a `cashbook` record;
     * version 3 = allocation rows carry an origin. An older app reading a newer file says "update the app" instead of
     * restoring something it would misread, and version 3 is the one that matters for money: a pre-3 file's allocation
     * rows are the old write-time FIFO spread and are dropped on restore, not carried over as manual placements.
     * Version 4 = the book carries its default currency and display currency, plus `fx_rate` records. A version 4 file
     * restores into an older build only if that build knows the record; it does not, so it says "update the app" - the
     * right answer again, because a restore that silently dropped the display currency would hand back a book whose
     * totals look foreign without saying why. Version 3 files still restore: absent keys mean the country currency and
     * no rates, which is exactly what those books had.
     * Version 5 = the shared box rows (`box`, `shared_op`) are in the file. A build that stops at 4 must refuse such a file
     * with this exception ("update the app"): without the bump it reaches the record loop in BackupService, meets a type
     * it does not know and fails the WHOLE restore with the generic "check failed" message.
     */
    /**
     * Version 7 = the book may hold amounts in a currency whose smallest unit is not a hundredth, and each currency row says
     * which. A version 7 file reaching a build that stops at 6 is refused whole ("update the app"), which is the right answer:
     * that build reads every integer as hundredths and would show a Kuwaiti fils as a tenth of what it is. A book that holds
     * only two-decimal currencies is still written at the older version, so an ordinary file keeps restoring into a phone that
     * has not updated yet.
     */
    const val FORMAT_VERSION = 7

    /** First version whose files may carry a currency at a scale other than hundredths. */
    const val SCALE_FROM_VERSION = 7

    /**
     * What a business backup is written with. It stays 5 on purpose: a business file from this build must keep opening in a build
     * that stops at 5 (an existing install that has not updated yet), so nothing about it changes.
     */
    const val BUSINESS_FORMAT_VERSION = 5

    /**
     * Version 6 = the file carries a `mode` in its header. Only personal backups are written with it, so an older build refuses a
     * personal file ("update the app") instead of restoring a personal ledger over a business one. The header is part of the
     * AAD of every chunk, so the mode cannot be edited without breaking decryption: it is trustworthy from this version on, and a
     * file without it (any version below 6) is a business file and can only be restored as one.
     */
    const val MODE_FROM_VERSION = 6

    /** First version whose files carry exchange rates. The restore screen warns about missing rates below this one only. */
    const val RATES_FROM_VERSION = 4

    /**
     * First version whose files carry payment placements. A file below this one restores without them, so which debts look paid
     * is decided again from the oldest debt up: the totals still balance, but a debt that was covered can come back open, and the
     * collection view and the aging with it. The restore screen says so before the merchant taps, because the file it is holding
     * is older than the feature and nothing in the book records what the placements were.
     */
    const val PLACEMENTS_FROM_VERSION = 3

    /** First version whose files carry the shared box rows. */
    const val BOX_FROM_VERSION = 5
    const val CHUNK = 64 * 1024
    const val DEFAULT_ITERATIONS = 600_000

    /**
     * The most key-derivation rounds a file may ask for. The app writes [DEFAULT_ITERATIONS] (600,000) today, so this cap
     * is twice what any file this app produced can carry, and a later build may double the cost without touching the
     * reader. It used to be 5,000,000, which a damaged or hand-made header could demand: minutes of derivation on a phone
     * with no progress bar and no way to stop it, on the screen where the merchant is trying to get his book back.
     */
    internal const val MAX_ITERATIONS = 1_200_000

    /** Whether a header's round count is one this reader will run: at least one round, and no more than the cap above. */
    internal fun iterationsAccepted(iterations: Int): Boolean = iterations in 1..MAX_ITERATIONS
    private const val MAX_HEADER = 1 shl 20
    private val MAGIC = byteArrayOf('Q'.code.toByte(), 'Y'.code.toByte(), 'D'.code.toByte(), 'B'.code.toByte(),
        'K'.code.toByte(), 'U'.code.toByte(), 'P'.code.toByte(), 1)
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    private fun passwordBytes(chars: CharArray): ByteArray =
        Normalizer.normalize(String(chars), Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)

    private fun wrapAad(type: String, backupId: String) = "qyb1-wrap|$type|$backupId".toByteArray(Charsets.UTF_8)

    private fun chunkAad(headerHash: ByteArray, counter: Long, last: Boolean) =
        ByteBuffer.allocate(headerHash.size + 9).put(headerHash).putLong(counter).put(if (last) 1 else 0).array()

    private fun nonce(prefix: ByteArray, counter: Long) = ByteBuffer.allocate(12).put(prefix).putLong(counter).array()

    /**
     * Returns the stream to write the plaintext into. Closing it writes the final chunk; a backup whose
     * stream was never closed is detected as truncated on read. [meta] goes into the header in clear,
     * so it must hold no business data.
     * [password] may be null: the file then carries no password wrap and opens with the recovery key alone
     * (the scheduled backup; a password can never be asked for in an unattended run). The kdf header is still
     * written, so a build old enough to read the kdf before choosing a wrap keeps restoring such a file by key.
     */
    fun encrypt(
        out: OutputStream, password: CharArray?, recoveryKey: ByteArray, meta: Map<String, Any?>,
        iterations: Int = DEFAULT_ITERATIONS, random: SecureRandom = SecureRandom(), formatVersion: Int = 1,
    ): OutputStream {
        require(recoveryKey.size == 32)
        require(formatVersion in 1..FORMAT_VERSION)
        val dataKey = ByteArray(32).also { random.nextBytes(it) }
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val prefix = ByteArray(4).also { random.nextBytes(it) }
        val backupId = UUID.randomUUID().toString()
        val pwKek = password?.let { Kdf.pbkdf2(passwordBytes(it), salt, iterations) }
        val rcKek = Kdf.hkdf(recoveryKey, "qyb1-recovery".toByteArray())
        fun wrap(type: String, kek: ByteArray): Map<String, Any?> {
            val n = ByteArray(12).also { random.nextBytes(it) }
            return linkedMapOf("type" to type, "nonce" to b64.encodeToString(n),
                "wrapped_key" to b64.encodeToString(Gcm.seal(kek, n, wrapAad(type, backupId), dataKey)))
        }
        val header = LinkedHashMap<String, Any?>()
        header["format_version"] = formatVersion
        header.putAll(meta)
        header["backup_id"] = backupId
        header["kdf"] = linkedMapOf("alg" to "PBKDF2-HMAC-SHA256", "iterations" to iterations, "salt" to b64.encodeToString(salt))
        header["wraps"] = listOfNotNull(pwKek?.let { wrap("password", it) }, wrap("recovery", rcKek))
        header["cipher"] = linkedMapOf("alg" to "AES-256-GCM", "chunk_size" to CHUNK, "nonce_prefix" to b64.encodeToString(prefix))
        val headerBytes = MiniJson.write(header).toByteArray(Charsets.UTF_8)
        val headerHash = MessageDigest.getInstance("SHA-256").digest(headerBytes)
        out.write(MAGIC); out.write(ByteBuffer.allocate(4).putInt(headerBytes.size).array()); out.write(headerBytes)

        return object : OutputStream() {
            private val buf = ByteArray(CHUNK); private var n = 0; private var counter = 0L; private var closed = false
            private fun emit(last: Boolean) {
                val sealed = Gcm.seal(dataKey, nonce(prefix, counter), chunkAad(headerHash, counter, last), buf.copyOf(n))
                out.write(ByteBuffer.allocate(4).putInt(sealed.size).array()); out.write(sealed)
                counter++; n = 0
            }
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                check(!closed); var o = off; var left = len
                while (left > 0) {
                    if (n == CHUNK) emit(false)
                    val k = minOf(left, CHUNK - n); System.arraycopy(b, o, buf, n, k); n += k; o += k; left -= k
                }
            }
            override fun flush() = out.flush()
            override fun close() { if (!closed) { closed = true; emit(true); out.flush(); out.close() } }
        }
    }

    /** Header fields that are safe to show before asking for a password. */
    fun readHeader(input: InputStream): Map<String, Any?> = readHeaderRaw(DataInputStream(input)).first

    private fun readHeaderRaw(d: DataInputStream): Pair<Map<String, Any?>, ByteArray> {
        try {
            val m = ByteArray(8); d.readFully(m)
            if (!m.contentEquals(MAGIC)) throw CorruptBackupException("not a QAYYID backup")
            val len = d.readInt()
            if (len <= 0 || len > MAX_HEADER) throw CorruptBackupException("bad header size")
            val hb = ByteArray(len); d.readFully(hb)
            val header = try { MiniJson.parseObject(String(hb, Charsets.UTF_8)) } catch (e: Exception) { throw CorruptBackupException("bad header") }
            return header to hb
        } catch (e: EOFException) { throw CorruptBackupException("file too short") }
    }

    /** Opens the plaintext stream. Throws [WrongSecretException], [NewerFormatException] or [CorruptBackupException]. */
    @Suppress("UNCHECKED_CAST")
    fun decrypt(input: InputStream, secret: Secret): InputStream {
        val d = DataInputStream(input)
        val (header, hb) = readHeaderRaw(d)
        val version = (header["format_version"] as? Long)?.toInt() ?: throw CorruptBackupException("no version")
        if (version > FORMAT_VERSION) throw NewerFormatException(version)
        if (version < 1) throw CorruptBackupException("bad version")
        try {
            val backupId = header["backup_id"] as String
            val kdf = header["kdf"] as Map<String, Any?>
            val wraps = header["wraps"] as List<Map<String, Any?>>
            val cipher = header["cipher"] as Map<String, Any?>
            val prefix = unb64.decode(cipher["nonce_prefix"] as String)
            if (prefix.size != 4) throw CorruptBackupException("bad nonce prefix")
            val (type, kek) = when (secret) {
                is Secret.Password -> {
                    val it = (kdf["iterations"] as Long).toInt()
                    if (!iterationsAccepted(it)) throw CorruptBackupException("bad kdf parameters")
                    "password" to Kdf.pbkdf2(passwordBytes(secret.chars), unb64.decode(kdf["salt"] as String), it)
                }
                is Secret.Recovery -> {
                    val rk = RecoveryKey.parse(secret.text) ?: throw WrongSecretException()
                    "recovery" to Kdf.hkdf(rk, "qyb1-recovery".toByteArray())
                }
            }
            val w = wraps.first { it["type"] == type }
            val dataKey = Gcm.open(kek, unb64.decode(w["nonce"] as String), wrapAad(type, backupId),
                unb64.decode(w["wrapped_key"] as String)) ?: throw WrongSecretException()
            val headerHash = MessageDigest.getInstance("SHA-256").digest(hb)
            return chunkReader(input, dataKey, prefix, headerHash)
        } catch (e: ClassCastException) { throw CorruptBackupException("bad header fields") }
        catch (e: NoSuchElementException) { throw CorruptBackupException("missing key wrap") }
        catch (e: NullPointerException) { throw CorruptBackupException("bad header fields") }
        catch (e: IllegalArgumentException) { throw CorruptBackupException("bad header fields") }
    }

    private fun chunkReader(raw: InputStream, key: ByteArray, prefix: ByteArray, headerHash: ByteArray): InputStream {
        val inp = PushbackInputStream(raw, 1)
        return object : InputStream() {
            private var cur = ByteArray(0); private var pos = 0; private var counter = 0L; private var finished = false
            private fun fill(): Boolean {
                if (finished) return false
                val lenBytes = ByteArray(4)
                var got = 0
                while (got < 4) { val r = inp.read(lenBytes, got, 4 - got); if (r < 0) break; got += r }
                if (got != 4) throw CorruptBackupException("truncated backup")
                val len = ByteBuffer.wrap(lenBytes).int
                if (len < 16 || len > CHUNK + 16) throw CorruptBackupException("bad chunk size")
                val sealed = ByteArray(len)
                var o = 0
                while (o < len) { val r = inp.read(sealed, o, len - o); if (r < 0) throw CorruptBackupException("truncated backup"); o += r }
                val next = inp.read()
                val last = next < 0
                if (!last) inp.unread(next)
                cur = Gcm.open(key, nonce(prefix, counter), chunkAad(headerHash, counter, last), sealed)
                    ?: throw CorruptBackupException("chunk $counter failed authentication (damaged, reordered or cut)")
                counter++; pos = 0
                if (last) finished = true
                return true
            }
            override fun read(): Int {
                while (pos >= cur.size) { if (!fill()) return -1 }
                return cur[pos++].toInt() and 0xff
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (pos >= cur.size) { if (!fill()) return -1 }
                val k = minOf(len, cur.size - pos); System.arraycopy(cur, pos, b, off, k); pos += k; return k
            }
        }
    }
}
