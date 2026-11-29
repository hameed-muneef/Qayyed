package app.qayyid.domain

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** More licence cases: empty key list, boundaries, malformed parts. Throwaway keys made inside the test; no real key anywhere. */
class LicenseEdgeTest {
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val keys = mapOf("k1" to kp.public.encoded)
    private val DAY = 86400L
    private val T0 = 1_800_000_000L

    private fun derToRaw(der: ByteArray): ByteArray {
        var o = 2; if (der[1].toInt() and 0x80 != 0) o += 1
        fun rd(): ByteArray { val len = der[o + 1].toInt(); var v = der.copyOfRange(o + 2, o + 2 + len); o += 2 + len
            while (v.size > 32 && v[0] == 0.toByte()) v = v.copyOfRange(1, v.size); return ByteArray(32 - v.size) + v }
        return rd() + rd()
    }
    private fun sign(h: String, p: String): String {
        val s = Signature.getInstance("SHA256withECDSA").apply { initSign(kp.private); update("$h.$p".toByteArray()) }.sign()
        return b64.encodeToString(derToRaw(s))
    }
    private fun make(header: String = """{"alg":"ES256","typ":"QLIC","kid":"k1"}""",
                     payload: String = """{"v":1,"lid":"L1","did":"dev1","plan":"PRO","nbf":$T0,"exp":${T0 + 30 * DAY},"grace_s":${7 * DAY}}"""): String {
        val h = b64.encodeToString(header.toByteArray()); val p = b64.encodeToString(payload.toByteArray())
        return "$h.$p." + sign(h, p)
    }
    private fun ev(t: String?, now: Long = T0 + DAY, last: Long = 0, k: Map<String, ByteArray> = keys, did: String = "dev1") = LicenseVerifier.evaluate(t, k, did, now, last)

    // ---- what a build with NO public key does: every token is rejected, a blank token is just the free plan ----
    @Test fun emptyKeyListRejectsEvenAGoodToken() {
        val r = ev(make(), k = emptyMap())
        assertEquals(LicenseStatus.INVALID, r.state.status)
        assertFalse(r.state.pro)
    }
    @Test fun emptyKeyListWithNoTokenIsFreeNotInvalid() {
        assertEquals(LicenseStatus.FREE, ev(null, k = emptyMap()).state.status)
        assertEquals(LicenseStatus.FREE, ev("   ", k = emptyMap()).state.status)
    }

    // ---- time boundaries ----
    @Test fun validFromTheSecondItStarts() {
        val t = make()
        assertEquals(LicenseStatus.INVALID, ev(t, now = T0 - 1).state.status)
        assertEquals(LicenseStatus.ACTIVE, ev(t, now = T0).state.status)
    }
    @Test fun highWaterNeverGoesDown() {
        val r = ev(make(), now = T0 + 5 * DAY, last = T0 + 9 * DAY)
        assertEquals(T0 + 9 * DAY, r.highWater)
        assertEquals(T0 + 9 * DAY, ev(null, now = 10, last = T0 + 9 * DAY).highWater)
    }

    // ---- malformed or hostile parts ----
    @Test fun wrongTypIsInvalid() { assertEquals(LicenseStatus.INVALID, ev(make(header = """{"alg":"ES256","typ":"JWT","kid":"k1"}""")).state.status) }
    @Test fun missingFieldsAreInvalid() {
        for (drop in listOf("lid", "did", "plan", "nbf", "exp", "grace_s", "v")) {
            val all = linkedMapOf("v" to "1", "lid" to "\"L1\"", "did" to "\"dev1\"", "plan" to "\"PRO\"", "nbf" to "$T0", "exp" to "${T0 + 30 * DAY}", "grace_s" to "${7 * DAY}")
            all.remove(drop)
            val json = all.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
            assertEquals(LicenseStatus.INVALID, ev(make(payload = json)).state.status, "missing $drop")
        }
    }
    @Test fun graceOverThirtyDaysAndNegativeValuesAreInvalid() {
        fun p(nbf: Long = T0, exp: Long = T0 + 30 * DAY, grace: Long = 7 * DAY) = """{"v":1,"lid":"L1","did":"dev1","plan":"PRO","nbf":$nbf,"exp":$exp,"grace_s":$grace}"""
        assertEquals(LicenseStatus.INVALID, ev(make(payload = p(grace = 31 * DAY))).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(payload = p(grace = -1))).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(payload = p(nbf = -5))).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(payload = p(exp = T0))).state.status) // exp must be after nbf
        assertEquals(LicenseStatus.INVALID, ev(make(payload = p(exp = Long.MAX_VALUE))).state.status)
    }
    @Test fun floatsNestingAndTextNumbersAreInvalid() {
        assertEquals(LicenseStatus.INVALID, ev(make(payload = """{"v":1.0,"lid":"L1","did":"dev1","plan":"PRO","nbf":$T0,"exp":${T0 + DAY},"grace_s":0}""")).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(payload = """{"v":1,"lid":"L1","did":"dev1","plan":"PRO","nbf":"$T0","exp":${T0 + DAY},"grace_s":0}""")).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(payload = """{"v":1,"lid":["x"],"did":"dev1","plan":"PRO","nbf":$T0,"exp":${T0 + DAY},"grace_s":0}""")).state.status)
    }
    @Test fun badSignatureShapesAreInvalidAndNeverThrow() {
        val good = make(); val (h, p, _) = good.split('.')
        for (sig in listOf("", "AAAA", b64.encodeToString(ByteArray(64)), b64.encodeToString(ByteArray(63)), b64.encodeToString(ByteArray(65)), b64.encodeToString(ByteArray(64) { 0xFF.toByte() })))
            assertEquals(LicenseStatus.INVALID, ev("$h.$p.$sig").state.status, "sig=$sig")
    }
    @Test fun aGarbageKeyForTheKidIsInvalidNotACrash() {
        assertEquals(LicenseStatus.INVALID, ev(make(), k = mapOf("k1" to ByteArray(10))).state.status)
        assertEquals(LicenseStatus.INVALID, ev(make(), k = mapOf("k1" to ByteArray(0))).state.status)
    }
    @Test fun surroundingSpaceAndNewlinesInThePastedTokenAreTolerated() {
        assertEquals(LicenseStatus.ACTIVE, ev("  " + make() + "\n").state.status)
    }
    @Test fun activeTokenOnAnotherPhoneIsInvalid() {
        assertTrue(ev(make(), did = "dev1").state.pro)
        assertFalse(ev(make(), did = "dev2").state.pro)
        assertFalse(ev(make(), did = "").state.pro)
    }
    @Test fun planOtherThanProIsActiveButNotPro() {
        val r = ev(make(payload = """{"v":1,"lid":"L1","did":"dev1","plan":"BASIC","nbf":$T0,"exp":${T0 + 30 * DAY},"grace_s":0}"""))
        assertEquals(LicenseStatus.ACTIVE, r.state.status)
        assertFalse(r.state.pro)
    }
}
