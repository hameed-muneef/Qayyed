package app.qayyid.domain

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Throwaway keys made inside the test. No real key exists in this repository. */
class LicenseTest {
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val keys = mapOf("k1" to kp.public.encoded)
    private val DAY = 86400L
    private val T0 = 1_800_000_000L

    private fun derToRaw(der: ByteArray): ByteArray {
        var o = 2; if (der[1].toInt() and 0x80 != 0) o += 1
        fun rd(): ByteArray { val len = der[o + 1].toInt(); var v = der.copyOfRange(o + 2, o + 2 + len); o += 2 + len
            while (v.size > 32 && v[0] == 0.toByte()) v = v.copyOfRange(1, v.size); return ByteArray(32 - v.size) + v }
        return rd() + rd()
    }
    private fun token(did: String = "dev1", nbf: Long = T0, exp: Long = T0 + 30 * DAY, grace: Long = 7 * DAY, plan: String = "PRO",
                      kid: String = "k1", signer: java.security.PrivateKey = kp.private, alg: String = "ES256", v: Int = 1): String {
        val h = b64.encodeToString("""{"alg":"$alg","typ":"QLIC","kid":"$kid"}""".toByteArray())
        val p = b64.encodeToString("""{"v":$v,"lid":"L1","did":"$did","plan":"$plan","iat":$nbf,"nbf":$nbf,"exp":$exp,"grace_s":$grace,"seq":1}""".toByteArray())
        val s = Signature.getInstance("SHA256withECDSA").apply { initSign(signer); update("$h.$p".toByteArray()) }.sign()
        return "$h.$p." + b64.encodeToString(derToRaw(s))
    }
    private fun ev(t: String?, now: Long, last: Long = 0, did: String = "dev1") = LicenseVerifier.evaluate(t, keys, did, now, last)

    @Test fun noTokenIsFree() { assertEquals(LicenseStatus.FREE, ev(null, T0).state.status); assertFalse(ev("", T0).state.pro) }
    @Test fun validTokenIsActivePro() { val r = ev(token(), T0 + DAY); assertEquals(LicenseStatus.ACTIVE, r.state.status); assertTrue(r.state.pro) }
    @Test fun graceBoundariesToTheSecond() {
        val exp = T0 + 30 * DAY; val t = token()
        assertEquals(LicenseStatus.ACTIVE, ev(t, exp - 1).state.status)
        assertEquals(LicenseStatus.GRACE, ev(t, exp).state.status)
        assertTrue(ev(t, exp).state.pro)
        assertEquals(LicenseStatus.GRACE, ev(t, exp + 7 * DAY - 1).state.status)
        assertEquals(LicenseStatus.EXPIRED, ev(t, exp + 7 * DAY).state.status)
        assertFalse(ev(t, exp + 7 * DAY).state.pro)
    }
    @Test fun notYetValidIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(token(nbf = T0 + 10 * DAY, exp = T0 + 40 * DAY), T0).state.status) }
    @Test fun wrongDeviceIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(token(did = "dev2"), T0 + DAY).state.status) }
    @Test fun wrongSignerIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(token(signer = other.private), T0 + DAY).state.status) }
    @Test fun unknownKidIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(token(kid = "zz"), T0 + DAY).state.status) }
    @Test fun twoKeysRotation() {
        val both = mapOf("k1" to kp.public.encoded, "k2" to other.public.encoded)
        assertEquals(LicenseStatus.ACTIVE, LicenseVerifier.evaluate(token(kid = "k2", signer = other.private), both, "dev1", T0 + DAY, 0).state.status)
        assertEquals(LicenseStatus.ACTIVE, LicenseVerifier.evaluate(token(), both, "dev1", T0 + DAY, 0).state.status)
    }
    @Test fun tamperedPayloadIsInvalid() {
        val parts = token().split('.')
        val forged = b64.encodeToString(String(Base64.getUrlDecoder().decode(parts[1])).replace("\"dev1\"", "\"dev1\"").replace("PRO", "PRX").toByteArray())
        assertEquals(LicenseStatus.INVALID, ev(parts[0] + "." + forged + "." + parts[2], T0 + DAY).state.status)
        val longer = b64.encodeToString(String(Base64.getUrlDecoder().decode(parts[1])).replace("\"exp\":${T0 + 30 * DAY}", "\"exp\":${T0 + 300 * DAY}").toByteArray())
        assertEquals(LicenseStatus.INVALID, ev(parts[0] + "." + longer + "." + parts[2], T0 + DAY).state.status)
    }
    @Test fun wrongAlgorithmAndVersionAndShapeAreInvalid() {
        assertEquals(LicenseStatus.INVALID, ev(token(alg = "none"), T0 + DAY).state.status)
        assertEquals(LicenseStatus.INVALID, ev(token(v = 2), T0 + DAY).state.status)
        for (junk in listOf("a.b", "a.b.c", "....", "!!!.@@@.###", "x".repeat(5000))) assertEquals(LicenseStatus.INVALID, ev(junk, T0).state.status, junk)
    }
    @Test fun hugeExpiryIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(token(exp = T0 + 100_000 * DAY), T0 + DAY).state.status) }
    @Test fun clockRolledBackDoesNotExtend() {
        val t = token() // expires at T0+30d
        val after = T0 + 31 * DAY
        val r = ev(t, after); assertEquals(LicenseStatus.GRACE, r.state.status)
        // the user sets the phone clock back 20 days: still judged by the later time seen
        val back = ev(t, after - 20 * DAY, last = r.highWater)
        assertEquals(LicenseStatus.GRACE, back.state.status)
        assertEquals(after, back.highWater)
        // no tolerance: even a small backwards step is judged by the later time seen (design 6.2)
        assertEquals(LicenseStatus.GRACE, ev(t, T0 + 30 * DAY - 10, last = T0 + 30 * DAY + 100).state.status)
        assertEquals(T0 + 30 * DAY + 100, ev(t, T0 + 30 * DAY - 10, last = T0 + 30 * DAY + 100).highWater)
    }
    /** M3, a known consequence of the owner's decision: one forward clock jump past the end of the plan locks it until real time catches up, even after the clock is set right. */
    @Test fun forwardClockJumpKeepsThePlanLockedUntilRealTimeCatchesUp() {
        val t = token() // expires at T0+30d, grace follows
        val jumped = ev(t, T0 + 200 * DAY); assertEquals(LicenseStatus.EXPIRED, jumped.state.status)
        val corrected = ev(t, T0 + 10 * DAY, last = jumped.highWater)
        assertEquals(LicenseStatus.EXPIRED, corrected.state.status)
        assertEquals(T0 + 200 * DAY, corrected.highWater)
    }
    @Test fun renewalReplacesTheOldTokenOnTheSameDevice() {
        val old = token(); val renewed = token(exp = T0 + 60 * DAY)
        assertEquals(LicenseStatus.GRACE, ev(old, T0 + 31 * DAY).state.status)
        assertEquals(LicenseStatus.ACTIVE, ev(renewed, T0 + 31 * DAY).state.status)
    }
    @Test fun periodOverOneHundredYearsIsRejected() {
        assertEquals(LicenseStatus.INVALID, ev(token(exp = T0 + 101L * 366 * DAY), T0 + DAY).state.status)
        assertEquals(LicenseStatus.ACTIVE, ev(token(exp = T0 + 36500L * DAY), T0 + DAY).state.status)
    }
}
