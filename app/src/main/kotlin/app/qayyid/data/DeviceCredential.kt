package app.qayyid.data

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent

/**
 * The phone's own credential, asked through the system and nothing else.
 *
 * This is the way back for a merchant who forgot the app's PIN. The confirmation is the device's own: its pattern, its PIN
 * or its fingerprint, whichever the phone is set to. The app never sees the credential, never stores anything from it, and
 * reads nothing back except the result code the activity returns; the reset itself is decided in
 * [app.qayyid.domain.PinReset], which only ever touches the app PIN.
 */
object DeviceCredential {
    /** The system's confirmation activity, or null when the phone has no secure lock to confirm with. */
    private fun keyguard(context: Context): KeyguardManager? =
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    /**
     * True only when the phone is secured (a pattern, a PIN or a password, with or without a fingerprint). Without one the
     * system cannot confirm anything, so the lock screen does not offer the way back at all.
     */
    fun available(context: Context): Boolean = keyguard(context)?.isDeviceSecure == true

    /** The confirmation intent, or null when it cannot be built (no device lock, or the system refused). */
    fun confirmIntent(context: Context, title: String, description: String): Intent? =
        keyguard(context)?.createConfirmDeviceCredentialIntent(title, description)
}
