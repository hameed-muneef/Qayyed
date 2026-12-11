package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class QybTest {
    private val meta = mapOf("created_at" to 1L, "app_version" to "0.0.1", "db_schema_version" to 1)
    private val pw = "correct horse".toCharArray()
    private val rk = RecoveryKey.generate()
    private val fast = 1000

    private fun make(data: ByteArray, password: CharArray = pw, key: ByteArray = rk): ByteArray {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, password, key, meta, iterations = fast).use { it.write(data) }
        return bo.toByteArray()
    }
    private fun read(file: ByteArray, s: Secret): ByteArray = Qyb.decrypt(ByteArrayInputStream(file), s).readBytes()
    private fun sample(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

    @Test fun pbkdf2MatchesRfc7914Vector() {
        val dk = Kdf.pbkdf2("passwd".toByteArray(), "salt".toByteArray(), 1)
        assertEquals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc", dk.joinToString("") { "%02x".format(it) })
    }

    @Test fun pbkdf2AgreesWithPlatformForAsciiMoreIterations() {
        val spec = javax.crypto.spec.PBEKeySpec("secret".toCharArray(), "NaCl".toByteArray(), 2000, 256)
        val platform = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        assertContentEquals(platform, Kdf.pbkdf2("secret".toByteArray(), "NaCl".toByteArray(), 2000))
    }

    @Test fun roundTripSmallMultiChunkAndEmpty() {
        for (n in listOf(0, 1, 100, Qyb.CHUNK - 1, Qyb.CHUNK, Qyb.CHUNK + 1, 3 * Qyb.CHUNK + 17)) {
            val d = sample(n)
            assertContentEquals(d, read(make(d), Secret.Password(pw)), "size $n")
            assertContentEquals(d, read(make(d), Secret.Recovery(RecoveryKey.format(rk))), "size $n via recovery key")
        }
        val d = sample(200_000)
        assertContentEquals(d, read(make(d), Secret.Recovery(RecoveryKey.format(rk))))
    }

    @Test fun defaultIterationsRoundTrip() {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, pw, rk, meta).use { it.write("hello".toByteArray()) }
        assertEquals("hello", String(read(bo.toByteArray(), Secret.Password(pw))))
        assertTrue(String(bo.toByteArray(), Charsets.ISO_8859_1).contains("600000"))
    }

    @Test fun arabicPasswordAndNormalisation() {
        val arabic = "كلمة سر قوية ١٢٣".toCharArray()
        val f = make("data".toByteArray(), password = arabic)
        assertEquals("data", String(read(f, Secret.Password(arabic))))
        val composed = "é".toCharArray(); val decomposed = "e\u0301".toCharArray()
        assertEquals("x", String(read(make("x".toByteArray(), password = composed), Secret.Password(decomposed))))
    }

    @Test fun wrongSecretsAreRejected() {
        val f = make(sample(1000))
        assertFailsWith<WrongSecretException> { read(f, Secret.Password("wrong".toCharArray())) }
        assertFailsWith<WrongSecretException> { read(f, Secret.Recovery(RecoveryKey.format(RecoveryKey.generate()))) }
        assertFailsWith<WrongSecretException> { read(f, Secret.Recovery("not a key")) }
    }

    @Test fun recoveryKeyTextHasTypoCheck() {
        val text = RecoveryKey.format(rk)
        assertEquals(11, text.split("-").size)
        assertContentEquals(rk, RecoveryKey.parse(text.lowercase().replace("-", " ")))
        // The index is load-bearing, not incidental: character 7 of the 55 is bits 35..39 of the stream, which is the low five bits of
        // key byte 4, so the mutation always lands inside the key and always changes it. Moved to the last character (index 54), a change
        // in the three padding bits that parse drops would decode identically and this case would fail every time instead of rarely.
        val chars = text.toCharArray(); val i = text.indexOf('-') + 2
        chars[i] = if (chars[i] == 'A') 'B' else 'A'
        val parsed = RecoveryKey.parse(String(chars))
        // The typo check is two bytes (Crypto.kt:43 and :68), so a mistyped key passes it 1 time in 65,536. What the product guarantees is
        // not that parse refuses every typo, but that a wrong key never opens the file: Qyb.kt:192-198 derives the KEK from whatever parse
        // returns, and the authenticated unwrap throws WrongSecretException. So a collision passes here as the design says it should, while
        // a parse that handed back the original key, or a file that opened, still fails. Run 625 failed this case on exactly that collision.
        if (parsed != null) {
            assertTrue(!parsed.contentEquals(rk), "a typo must not parse back to the original key")
            assertFailsWith<WrongSecretException> { read(make(sample(64)), Secret.Recovery(String(chars))) }
        }
    }

    /**
     * The branch the random case cannot reach: a typo that passes the 16-bit check.
     *
     * This key and this one-character edit collide, found by search once rather than waited for, so the dangerous path runs on every
     * run instead of 1 time in 65,536. What the product promises is not that the check catches every typo but that a wrong key never
     * opens the file: Qyb.kt:192-198 derives the KEK from whatever parse returned and the authenticated unwrap throws. Both halves of
     * that are asserted here, and a parse that handed back the original key would fail the first of them.
     */
    @Test fun aTypoThatPassesTheCheckStillCannotOpenTheFile() {
        val key = byteArrayOf(91, -81, -90, -64, 63, 42, 11, -51, 12, -8, 24, 54, -35, -88, -98, 62,
            -98, 126, 115, 92, 111, 120, -21, 99, -11, 121, -23, 45, -98, -19, 120, 0)
        val text = RecoveryKey.format(key)
        val chars = text.toCharArray(); val i = text.indexOf('-') + 2
        chars[i] = if (chars[i] == 'A') 'B' else 'A'
        val collided = requireNotNull(RecoveryKey.parse(String(chars))) {
            "this fixture must pass the typo check or it proves nothing: " + String(chars)
        }
        assertTrue(!collided.contentEquals(key), "a typo that passes the check must still not be the original key")
        assertFailsWith<WrongSecretException> { read(make(sample(64), key = key), Secret.Recovery(String(chars))) }
    }

    @Test fun anyDamageIsDetected() {
        val d = sample(3 * Qyb.CHUNK)
        val f = make(d)
        val hdrLen = 12 + java.nio.ByteBuffer.wrap(f, 8, 4).int
        val positions = listOf(0, 9, 20, hdrLen - 3, hdrLen + 2, hdrLen + 100, f.size / 2, f.size - 1, f.size - 20)
        for (p in positions) {
            val bad = f.copyOf(); bad[p] = (bad[p].toInt() xor 0x01).toByte()
            val ok = try { read(bad, Secret.Password(pw)); false } catch (e: Exception) {
                e is WrongSecretException || e is CorruptBackupException || e is NewerFormatException
            }
            assertTrue(ok, "damage at byte $p must be rejected with a backup error")
        }
    }

    @Test fun truncationReorderAndExtraDataAreDetected() {
        val f = make(sample(3 * Qyb.CHUNK + 5))
        for (cut in listOf(5, 30, f.size / 3, f.size / 2, f.size - 1)) {
            assertFailsWith<CorruptBackupException>("cut at $cut") { read(f.copyOf(cut), Secret.Password(pw)) }
        }
        assertFailsWith<CorruptBackupException> { read(f + byteArrayOf(0, 0, 0, 20) + ByteArray(20), Secret.Password(pw)) }
        // drop the whole last chunk: previous chunk was not flagged last, so it must fail
        val hdr = 12 + java.nio.ByteBuffer.wrap(f, 8, 4).int
        var o = hdr; val ends = ArrayList<Int>()
        while (o < f.size) { o += 4 + java.nio.ByteBuffer.wrap(f, o, 4).int; ends += o }
        assertFailsWith<CorruptBackupException> { read(f.copyOf(ends[ends.size - 2]), Secret.Password(pw)) }
        // swap chunk 0 and 1
        val c0 = f.copyOfRange(hdr, ends[0]); val c1 = f.copyOfRange(ends[0], ends[1]); val rest = f.copyOfRange(ends[1], f.size)
        assertFailsWith<CorruptBackupException> { read(f.copyOf(hdr) + c1 + c0 + rest, Secret.Password(pw)) }
    }

    @Test fun newerFormatAndGarbage() {
        val f = make("x".toByteArray())
        val text = String(f, Charsets.ISO_8859_1)
        val patched = text.replaceFirst("\"format_version\":1", "\"format_version\":" + (Qyb.FORMAT_VERSION + 1)).toByteArray(Charsets.ISO_8859_1)
        assertEquals(Qyb.FORMAT_VERSION + 1, assertFailsWith<NewerFormatException> { read(patched, Secret.Password(pw)) }.found)
        assertFailsWith<CorruptBackupException> { read("hello world, not a backup".toByteArray(), Secret.Password(pw)) }
        assertFailsWith<CorruptBackupException> { read(ByteArray(0), Secret.Password(pw)) }
    }

    @Test fun headerHoldsNoBusinessDataAndBackupsDiffer() {
        val a = make("same".toByteArray()); val b = make("same".toByteArray())
        assertNotEquals(a.toList(), b.toList())
        val header = Qyb.readHeader(ByteArrayInputStream(a))
        assertEquals(1L, header["format_version"])
        assertTrue(header.containsKey("wraps") && header.containsKey("kdf"))
        assertTrue(!String(a, Charsets.ISO_8859_1).contains("same"))
    }

    @Test fun miniJsonRoundTrip() {
        val v = linkedMapOf("a" to "x\"y\\z\n\u0001é", "n" to -5L, "l" to listOf(1L, null, true), "o" to linkedMapOf("k" to "v"))
        assertEquals(v, MiniJson.parseObject(MiniJson.write(v)))
    }

    private fun withHeader(file: ByteArray, newHeader: String): ByteArray {
        val oldLen = java.nio.ByteBuffer.wrap(file, 8, 4).int
        val hb = newHeader.toByteArray(Charsets.UTF_8)
        return file.copyOfRange(0, 8) + java.nio.ByteBuffer.allocate(4).putInt(hb.size).array() + hb + file.copyOfRange(12 + oldLen, file.size)
    }

    @Test fun deeplyNestedHeaderIsCorruptNotACrash() {
        val file = make(sample(10))
        val deep = "[".repeat(20_000)
        assertFailsWith<CorruptBackupException> { Qyb.readHeader(ByteArrayInputStream(withHeader(file, deep))) }
        assertFailsWith<CorruptBackupException> { read(withHeader(file, "{\"a\":" + deep), Secret.Password(pw)) }
    }

    @Test fun miniJsonRefusesTooDeepNestingButAcceptsNormal() {
        assertFailsWith<IllegalArgumentException> { MiniJson.parse("[".repeat(MiniJson.MAX_DEPTH + 1) + "]".repeat(MiniJson.MAX_DEPTH + 1)) }
        MiniJson.parse("[".repeat(MiniJson.MAX_DEPTH) + "]".repeat(MiniJson.MAX_DEPTH))
    }

    @Test fun nonceTooLongIsCorruptNotAnUncaughtException() {
        val file = make(sample(10))
        val hdr = Qyb.readHeader(ByteArrayInputStream(file)).toMutableMap()
        @Suppress("UNCHECKED_CAST")
        val cipher = (hdr["cipher"] as Map<String, Any?>).toMutableMap()
        cipher["nonce_prefix"] = java.util.Base64.getEncoder().encodeToString(ByteArray(8))
        hdr["cipher"] = cipher
        assertFailsWith<CorruptBackupException> { read(withHeader(file, MiniJson.write(hdr)), Secret.Password(pw)) }
        cipher["nonce_prefix"] = java.util.Base64.getEncoder().encodeToString(ByteArray(2))
        assertFailsWith<CorruptBackupException> { read(withHeader(file, MiniJson.write(hdr)), Secret.Password(pw)) }
    }
}
