package app.qayyid.data

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.qayyid.domain.BiometricRules

/**
 * Android side of the fingerprint unlock (rules live in core/domain BiometricRules).
 * Class 3 (BIOMETRIC_STRONG) only. No CryptoObject and no stored key: the result only unlocks the screen lock, which is all it is for.
 * It never touches the PIN hash or the database key.
 */
object BiometricUnlock {
    /** True while the system prompt is on screen (MainActivity ignores stop/start caused by it). */
    @Volatile var active = false

    fun state(context: Context): BiometricRules.State =
        BiometricRules.state(BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG))

    /** The hosting FragmentActivity of a Compose context, or null (the prompt cannot be shown without one). */
    fun activityOf(context: Context): FragmentActivity? {
        var c: Context? = context
        while (c is ContextWrapper) { if (c is FragmentActivity) return c; c = c.baseContext }
        return null
    }

    /** Shows the system prompt. [onResult] is called once, on the main thread. A wrong finger keeps the prompt open (the system handles the retries and its own lockout). */
    fun prompt(activity: FragmentActivity, title: String, usePinText: String, onResult: (BiometricRules.Result) -> Unit) {
        var done = false
        active = true
        fun finish(r: BiometricRules.Result) { if (!done) { done = true; active = false; onResult(r) } }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = finish(BiometricRules.Result.Success)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish(BiometricRules.fromError(errorCode))
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText(usePinText)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        try {
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
        } catch (e: Exception) { finish(BiometricRules.Result.SensorError) }
    }
}
