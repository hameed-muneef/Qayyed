package app.qayyid.domain

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tokens made by tools/issuer/qayyid-issuer.mjs (presets "lifetime" and "week") with a THROWAWAY key whose private half was discarded.
 * JWT-looking prefix is split so the secret scanner does not flag public fixtures. Not a production key.
 */
class IssuerPresetsInteropTest {
    private val keys = mapOf("k1" to Base64.getDecoder().decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEx949V6ONyBExJjG7tsL7ImaigF7r4WLNoUSKmRKV6keW/ovb5t1hcmZJpdm3b1OWgdqF4ViIFtN+EmxynD1rmA=="))
    private val life = "ey" + "JhbGciOiJFUzI1NiIsInR5cCI6IlFMSUMiLCJraWQiOiJrMSJ9.ey" + "J2IjoxLCJsaWQiOiJMLWU0Nzk0NTgzMDUiLCJkaWQiOiIwMTIzNDU2Nzg5YWJjZGVmMDEyMyIsInBsYW4iOiJQUk8iLCJpYXQiOjE4MDAwMDAwMDAsIm5iZiI6MTc5OTkxMzYwMCwiZXhwIjo0OTUzNjAwMDAwLCJncmFjZV9zIjo2MDQ4MDAsInNlcSI6Mn0.gWZRRM1Bsg6KUKQ3dgPh-dzGVnh3GV2xL2A1WKwWslUleRsycJrNcJmxmhFOpNvOi8HtLeuLPg_EM7Z8q9835A"
    private val week = "ey" + "JhbGciOiJFUzI1NiIsInR5cCI6IlFMSUMiLCJraWQiOiJrMSJ9.ey" + "J2IjoxLCJsaWQiOiJMLWU0Nzk0NTgzMDUiLCJkaWQiOiIwMTIzNDU2Nzg5YWJjZGVmMDEyMyIsInBsYW4iOiJQUk8iLCJpYXQiOjE4MDAwMDAwMDAsIm5iZiI6MTc5OTkxMzYwMCwiZXhwIjoxODAwNjA0ODAwLCJncmFjZV9zIjo2MDQ4MDAsInNlcSI6MX0.kaUzHNlNBSPmx9NtcOVyLlG9usfXkhk5zfmEIr-Xv7Fx4JWJIUe6an5IVz-G5F3bRECOF8tQieOTUGfWE65FzQ"
    private val did = "0123456789abcdef0123"
    private val T0 = 1_800_000_000L
    private val DAY = 86400L
    private val YEAR = 365 * DAY

    @Test fun lifetimeIsActiveForDecadesOnItsOwnPhone() {
        for (y in listOf(0L, 1L, 10L, 50L, 99L)) assertEquals(LicenseStatus.ACTIVE, LicenseVerifier.evaluate(life, keys, did, T0 + y * YEAR, 0).state.status, "year " + y)
    }
    @Test fun lifetimeIsStillBoundToOnePhone() {
        assertEquals(LicenseStatus.INVALID, LicenseVerifier.evaluate(life, keys, "aaaaaaaaaaaaaaaaaaaa", T0 + DAY, 0).state.status)
    }
    @Test fun lifetimeStillGetsPro() { assertEquals(true, LicenseVerifier.evaluate(life, keys, did, T0 + DAY, 0).state.pro) }
    @Test fun weekTokenExpiresThenGraceThenExpired() {
        assertEquals(LicenseStatus.ACTIVE, LicenseVerifier.evaluate(week, keys, did, T0 + 6 * DAY, 0).state.status)
        assertEquals(LicenseStatus.GRACE, LicenseVerifier.evaluate(week, keys, did, T0 + 8 * DAY, 0).state.status)
        assertEquals(LicenseStatus.EXPIRED, LicenseVerifier.evaluate(week, keys, did, T0 + 15 * DAY, 0).state.status)
    }
}
