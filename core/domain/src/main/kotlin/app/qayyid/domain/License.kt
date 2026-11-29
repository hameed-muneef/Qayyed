package app.qayyid.domain

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Offline licence check (docs/architecture/LICENSING_DESIGN.md sections 2 and 6). Pure function, no network, no clock read:
 * time is passed in. Token = base64url(header) "." base64url(payload) "." base64url(signature), ES256 (ECDSA P-256, raw r||s).
 * Header: {"alg":"ES256","typ":"QLIC","kid":"..."}. Payload: {"v":1,"lid":"..","did":"..","plan":"PRO","iat":..,"nbf":..,"exp":..,"grace_s":..,"seq":..} (seconds).
 * Only the public key is in the app. Nothing here can create a token.
 */
enum class LicenseStatus { FREE, ACTIVE, GRACE, EXPIRED, INVALID }

data class LicenseState(val status: LicenseStatus, val plan: String? = null, val expiresAt: Long? = null, val graceEndsAt: Long? = null, val licenseId: String? = null) {
    /** Pro features are on during ACTIVE and GRACE only. */
    val pro: Boolean get() = (status == LicenseStatus.ACTIVE || status == LicenseStatus.GRACE) && plan == "PRO"
    companion object { val FREE = LicenseState(LicenseStatus.FREE) }
}

object LicenseVerifier {
    /** Longest period a token may claim, so a hostile or buggy token cannot run for centuries (100 years: the longest preset is "lifetime" = 36500 days, always bound to one phone and signed). */
    const val MAX_PERIOD_S = 100L * 366 * 86400
    class Result(val state: LicenseState, /** Persist this as the new "latest time seen". */ val highWater: Long)

    /**
     * [keys] maps kid to an X.509 (SubjectPublicKeyInfo) encoded P-256 public key. [lastSeen] is the persisted high-water mark of time.
     * Never throws: anything wrong is [LicenseStatus.INVALID].
     */
    fun evaluate(token: String?, keys: Map<String, ByteArray>, deviceId: String, now: Long, lastSeen: Long): Result {
        val hw = maxOf(now, lastSeen)
        if (token.isNullOrBlank()) return Result(LicenseState.FREE, hw)
        val bad = Result(LicenseState(LicenseStatus.INVALID), hw)
        try {
            val parts = token.trim().split('.')
            if (parts.size != 3) return bad
            val dec = Base64.getUrlDecoder()
            val header = flat(String(dec.decode(parts[0]), Charsets.UTF_8)) ?: return bad
            val payload = flat(String(dec.decode(parts[1]), Charsets.UTF_8)) ?: return bad
            if (header["alg"] != "ES256" || header["typ"] != "QLIC") return bad
            val keyBytes = keys[header["kid"] as? String ?: return bad] ?: return bad
            if (!verify(keyBytes, (parts[0] + "." + parts[1]).toByteArray(Charsets.US_ASCII), dec.decode(parts[2]))) return bad
            if ((payload["v"] as? Long) != 1L) return bad
            if (payload["did"] != deviceId) return bad
            val plan = payload["plan"] as? String ?: return bad
            val lid = payload["lid"] as? String ?: return bad
            val nbf = payload["nbf"] as? Long ?: return bad
            val exp = payload["exp"] as? Long ?: return bad
            val grace = payload["grace_s"] as? Long ?: return bad
            if (nbf < 0 || exp <= nbf || exp - nbf > MAX_PERIOD_S || grace < 0 || grace > 30L * 86400) return bad
            // Clock rollback (LICENSING_DESIGN section 6.2, owner decision): time is never allowed to go back. now' = max(system time, latest time seen), no tolerance.
            // Known consequence (M3): a clock that once jumped far FORWARD keeps the phone at that later time, so an active plan can read as expired until the real time catches up.
            val t = hw
            val st = when {
                t < nbf -> LicenseState(LicenseStatus.INVALID)
                t < exp -> LicenseState(LicenseStatus.ACTIVE, plan, exp, exp + grace, lid)
                t < exp + grace -> LicenseState(LicenseStatus.GRACE, plan, exp, exp + grace, lid)
                else -> LicenseState(LicenseStatus.EXPIRED, plan, exp, exp + grace, lid)
            }
            return Result(st, hw)
        } catch (e: Exception) { return bad }
    }

    private fun verify(spki: ByteArray, data: ByteArray, rawSig: ByteArray): Boolean {
        if (rawSig.size != 64) return false
        val pk: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        val s = Signature.getInstance("SHA256withECDSA")
        s.initVerify(pk); s.update(data)
        return s.verify(rawToDer(rawSig))
    }

    private fun rawToDer(raw: ByteArray): ByteArray {
        fun int(b: ByteArray): ByteArray {
            var i = 0; while (i < b.size - 1 && b[i] == 0.toByte()) i++
            var v = b.copyOfRange(i, b.size)
            if (v[0] < 0) v = byteArrayOf(0) + v
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val r = int(raw.copyOfRange(0, 32)); val s = int(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, (r.size + s.size).toByte()) + r + s
    }

    /** Reads a flat JSON object of strings and integers. Anything else (nesting, arrays, floats) returns null. */
    internal fun flat(text: String): Map<String, Any>? {
        val m = LinkedHashMap<String, Any>(); var i = 0
        fun ws() { while (i < text.length && text[i].isWhitespace()) i++ }
        fun str(): String? {
            if (i >= text.length || text[i] != '"') return null
            i++; val sb = StringBuilder()
            while (i < text.length) {
                val c = text[i++]
                if (c == '"') return sb.toString()
                if (c == '\\') { if (i >= text.length) return null; val e = text[i++]; when (e) { '"', '\\', '/' -> sb.append(e); 'n' -> sb.append('\n'); else -> return null } } else sb.append(c)
            }
            return null
        }
        ws(); if (i >= text.length || text[i] != '{') return null; i++; ws()
        if (i < text.length && text[i] == '}') return m
        while (true) {
            ws(); val k = str() ?: return null; ws()
            if (i >= text.length || text[i] != ':') return null; i++; ws()
            if (i >= text.length) return null
            val v: Any = if (text[i] == '"') (str() ?: return null) else {
                val st = i; if (text[i] == '-') i++
                while (i < text.length && text[i].isDigit()) i++
                text.substring(st, i).toLongOrNull() ?: return null
            }
            m[k] = v; ws()
            if (i >= text.length) return null
            if (text[i] == ',') { i++; continue }
            if (text[i] == '}') { i++; ws(); return if (i == text.length) m else null }
            return null
        }
    }
}
