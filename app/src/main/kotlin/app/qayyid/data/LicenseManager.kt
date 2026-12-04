package app.qayyid.data

import android.content.Context
import android.provider.Settings
import app.qayyid.QayyidApp
import app.qayyid.domain.LicenseState
import app.qayyid.domain.LicenseStatus
import app.qayyid.domain.LicenseVerifier
import java.security.MessageDigest

/**
 * Public keys the app trusts for licence tokens (kid to X.509 P-256 key). One key is present, kid "k1": a token signed by
 * the owner's private key verifies against it. A public key is not a secret and it is the only half that belongs in this
 * repository; the private key must never be here. The map is built from the constant below, so a build with no constant
 * would trust nothing and reject every token, which is the safe way round: nobody gets Pro by accident.
 */
object LicenseKeys {
    /**
     * The owner's PUBLIC key (base64, the line printed by `qayyid-issuer public`), never a private key. Replacing it
     * replaces the only key the app trusts; blanking it makes every licence token fail.
     */
    private const val K1_PUBLIC_SPKI_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfhW4PJ7hrCxhiyaOJcidRlxI2B8fub3VLbjbHY92NkwbZ8QfT7kUnGH33x+zaeH3eOxARNSeudd5r+/wVvge2w=="
    val PUBLIC_KEYS: Map<String, ByteArray> =
        if (K1_PUBLIC_SPKI_B64.isBlank()) emptyMap() else mapOf("k1" to java.util.Base64.getDecoder().decode(K1_PUBLIC_SPKI_B64))
}

/** Stores the licence token and keeps [Entitlement] up to date. Offline only: no network, nothing leaves the phone. */
class LicenseManager(private val app: QayyidApp, private val keys: () -> Map<String, ByteArray> = { LicenseKeys.PUBLIC_KEYS }, private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    private val sp = app.getSharedPreferences("qayyid_license", Context.MODE_PRIVATE)

    /** Short code the merchant sends with the payment so the key can be tied to this phone. Not reversible to the raw id. */
    fun deviceId(): String {
        val raw = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        val h = MessageDigest.getInstance("SHA-256").digest(("qayyid-did-v1|" + raw).toByteArray())
        return h.take(10).joinToString("") { "%02x".format(it) }
    }

    fun refresh(): LicenseState {
        val r = LicenseVerifier.evaluate(sp.getString("token", null), keys(), deviceId(), now(), sp.getLong("high_water", 0L))
        sp.edit().putLong("high_water", r.highWater).apply()
        Entitlement.state = r.state
        return r.state
    }

    /** Accepts a pasted token only if it is valid for this phone right now. The old token stays until the new one is checked and written. */
    fun activate(token: String): LicenseState {
        val r = LicenseVerifier.evaluate(token.filterNot { it.isWhitespace() }, keys(), deviceId(), now(), sp.getLong("high_water", 0L))
        if (r.state.status == LicenseStatus.ACTIVE || r.state.status == LicenseStatus.GRACE) {
            sp.edit().putString("token", token.filterNot { it.isWhitespace() }).putLong("high_water", r.highWater).commit()
            Entitlement.state = r.state
        }
        return r.state
    }
}
