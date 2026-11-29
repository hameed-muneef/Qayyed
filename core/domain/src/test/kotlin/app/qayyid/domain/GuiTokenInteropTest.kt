package app.qayyid.domain

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * CI-only: the issuer-docker job creates a token through the real Docker image and GUI API (throwaway key made inside a temporary volume)
 * and passes the public key, token and device code through environment variables. Without them this test does nothing.
 */
class GuiTokenInteropTest {
    @Test fun tokenFromDockerGuiIsAcceptedByAppVerifier() {
        val pub = System.getenv("QAYYID_GUI_PUB") ?: return
        val token = System.getenv("QAYYID_GUI_TOKEN") ?: return
        val did = System.getenv("QAYYID_GUI_DID") ?: return
        val keys = mapOf("k1" to Base64.getDecoder().decode(pub.trim()))
        val now = System.currentTimeMillis() / 1000
        val s = LicenseVerifier.evaluate(token, keys, did, now, 0).state
        assertEquals(LicenseStatus.ACTIVE, s.status); assertEquals(true, s.pro)
        assertEquals(LicenseStatus.INVALID, LicenseVerifier.evaluate(token, keys, "aaaaaaaaaaaaaaaaaaaa", now, 0).state.status)
    }
}
