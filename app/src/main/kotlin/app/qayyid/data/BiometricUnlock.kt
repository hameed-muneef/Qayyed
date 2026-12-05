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
    /** Set while a prompt is up; only read through [active], which decides whether it still counts. */
    @Volatile private var showing = false
    private var promptStartedAt = 0L
    private var owner: java.lang.ref.WeakReference<FragmentActivity>? = null

    /**
     * True while the system prompt is on screen (MainActivity ignores stop/start caused by it).
     *
     * It used to be a plain flag cleared only when the prompt reported. Android can lose that report, and then the flag stayed
     * true for the rest of the process: onStop stopped recording when the app was left, and onStart returned before deciding, so
     * auto-lock silently stopped working until the app was killed. Reading it here clears it once the prompt's activity is gone
     * or the prompt has been up longer than [BiometricRules.PROMPT_MAX_MS]. Clearing it can only re-arm the lock, never disarm it.
     */
    val active: Boolean
        get() {
            if (!showing) return false
            val o = owner?.get()
            val gone = o == null || o.isDestroyed
            if (!BiometricRules.promptOnScreen(promptStartedAt, android.os.SystemClock.elapsedRealtime(), gone)) {
                showing = false
                owner = null
                return false
            }
            return true
        }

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
        showing = true
        owner = java.lang.ref.WeakReference(activity)
        promptStartedAt = android.os.SystemClock.elapsedRealtime()
        fun finish(r: BiometricRules.Result) { if (!done) { done = true; showing = false; owner = null; onResult(r) } }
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
