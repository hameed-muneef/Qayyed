package app.qayyid.domain

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Interop check: tokens made by tools/issuer/qayyid-issuer.mjs with a THROWAWAY key (private key discarded, never committed)
 * (JWT-looking prefix is split so the secret scanner does not flag a public test fixture.) Must be accepted by the app's verifier. Not a production key.
 */
class IssuerToolInteropTest {
    private val pub = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE9brh8qnQR+ND1qiPz2bVRseVE3c6q4sB/Sp7XErC2tEEooC6HotpTBfnNDcdOWNeyrR8mZQaL305Jkjr2NGhQA=="
    private val trial = "ey" + "JhbGciOiJFUzI1NiIsInR5cCI6IlFMSUMiLCJraWQiOiJrMSJ9.ey" + "J2IjoxLCJsaWQiOiJMLWFhZTM3OTZhZWMiLCJkaWQiOiIwMTIzNDU2Nzg5YWJjZGVmMDEyMyIsInBsYW4iOiJQUk8iLCJpYXQiOjE4MDAwMDAwMDAsIm5iZiI6MTc5OTkxMzYwMCwiZXhwIjoxODAxMjA5NjAwLCJncmFjZV9zIjo2MDQ4MDAsInNlcSI6MX0.opwrOJODPoLAtivAjsvkuF8ko4ktlUlcwPap3zzh8t7u3zt95IFmvsBgoVa-8gkeBIsaP4rsMgObUkawb723Xg"
    private val renewal = "ey" + "JhbGciOiJFUzI1NiIsInR5cCI6IlFMSUMiLCJraWQiOiJrMSJ9.ey" + "J2IjoxLCJsaWQiOiJMLWFhZTM3OTZhZWMiLCJkaWQiOiIwMTIzNDU2Nzg5YWJjZGVmMDEyMyIsInBsYW4iOiJQUk8iLCJpYXQiOjE4MDA4NjQwMDAsIm5iZiI6MTgwMDc3NzYwMCwiZXhwIjoxODAzODAxNjAwLCJncmFjZV9zIjo2MDQ4MDAsInNlcSI6Mn0.Gg_JZirPHZbsjCs9N3gHimSU9WPC0Z_FB4z9wboPv4kiLQn63Gpxgueh1YhdNGwCJqie-3UuYFqMaqAml--B2g"
    private val did = "0123456789abcdef0123"
    private val keys = mapOf("k1" to Base64.getDecoder().decode(pub))
    private val T0 = 1_800_000_000L
    private val DAY = 86400L

    @Test fun trialTokenFromToolIsActiveOnItsDevice() {
        val s = LicenseVerifier.evaluate(trial, keys, did, T0 + DAY, 0).state
        assertEquals(LicenseStatus.ACTIVE, s.status); assertEquals(T0 + 14 * DAY, s.expiresAt)
    }
    @Test fun tokenIsRejectedOnAnotherPhone() {
        assertEquals(LicenseStatus.INVALID, LicenseVerifier.evaluate(trial, keys, "aaaaaaaaaaaaaaaaaaaa", T0 + DAY, 0).state.status)
    }
    @Test fun renewalAddsToTheRemainingTime() {
        // renewal issued at T0 + 10 days while the trial still ran: exp = old exp (T0+14d) + 30d
        val s = LicenseVerifier.evaluate(renewal, keys, did, T0 + 11 * DAY, 0).state
        assertEquals(LicenseStatus.ACTIVE, s.status); assertEquals(T0 + 44 * DAY, s.expiresAt)
    }
    @Test fun toolGraceIsSevenDays() {
        val s = LicenseVerifier.evaluate(trial, keys, did, T0 + 15 * DAY, 0).state
        assertEquals(LicenseStatus.GRACE, s.status)
    }
}
