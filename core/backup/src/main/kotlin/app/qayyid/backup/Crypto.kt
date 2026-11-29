package app.qayyid.backup

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Own PBKDF2-HMAC-SHA256 over UTF-8 bytes so Arabic passwords derive the same key on every JVM and Android version. */
object Kdf {
    fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations >= 1)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        mac.update(salt); mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val t = u.copyOf()
        for (n in 2..iterations) {
            u = mac.doFinal(u)
            for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        return t
    }

    /** Single-block HKDF-SHA256 (RFC 5869) for a 32-byte output. */
    fun hkdf(ikm: ByteArray, info: ByteArray): ByteArray {
        val ext = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ByteArray(32), "HmacSHA256")) }
        val prk = ext.doFinal(ikm)
        val exp = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
        exp.update(info); exp.update(1)
        return exp.doFinal()
    }
}

/** Recovery key: 32 random bytes shown as 11 groups of 5 base32 characters; the last 2 bytes are a typo check. */
object RecoveryKey {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun generate(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    fun format(key: ByteArray): String {
        require(key.size == 32)
        val data = key + MessageDigest.getInstance("SHA-256").digest(key).copyOf(2)
        val sb = StringBuilder(); var buf = 0; var bits = 0
        for (b in data) {
            buf = (buf shl 8) or (b.toInt() and 0xff); bits += 8
            while (bits >= 5) { sb.append(ALPHABET[(buf shr (bits - 5)) and 31]); bits -= 5 }
            buf = buf and ((1 shl bits) - 1)
        }
        if (bits > 0) sb.append(ALPHABET[(buf shl (5 - bits)) and 31])
        return sb.toString().chunked(5).joinToString("-")
    }

    /** Returns the 32 key bytes, or null when the text has a wrong character or fails the typo check. */
    fun parse(text: String): ByteArray? {
        val clean = text.uppercase().filter { it != '-' && !it.isWhitespace() }
        if (clean.length != 55) return null
        var buf = 0; var bits = 0
        val out = java.io.ByteArrayOutputStream()
        for (c in clean) {
            val v = ALPHABET.indexOf(c); if (v < 0) return null
            buf = (buf shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buf shr (bits - 8)) and 0xff); bits -= 8; buf = buf and ((1 shl bits) - 1) }
        }
        val data = out.toByteArray()
        if (data.size != 34) return null
        val key = data.copyOf(32)
        val check = MessageDigest.getInstance("SHA-256").digest(key).copyOf(2)
        return if (check[0] == data[32] && check[1] == data[33]) key else null
    }
}

internal object Gcm {
    fun seal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        return c.doFinal(plain)
    }

    /** Returns null when authentication fails. */
    fun open(key: ByteArray, nonce: ByteArray, aad: ByteArray, sealed: ByteArray): ByteArray? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        c.doFinal(sealed)
    } catch (e: java.security.GeneralSecurityException) { null }
}
