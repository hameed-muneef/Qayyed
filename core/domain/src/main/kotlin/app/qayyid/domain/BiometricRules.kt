package app.qayyid.domain

/**
 * Fingerprint unlock rules, kept free of Android so they can be unit tested.
 *
 * The fingerprint is a convenience ON TOP of the PIN, never a replacement: it can only unlock the screen lock, it holds no key,
 * it changes nothing about how the PIN hash or the database key are stored, and every failure path ends at the PIN pad.
 * The int codes below are the values of androidx.biometric BiometricManager.BIOMETRIC_* and BiometricPrompt.ERROR_* constants.
 */
object BiometricRules {
    enum class State { AVAILABLE, NONE_ENROLLED, UNAVAILABLE }

    sealed interface Result {
        data object Success : Result
        /** The user closed the prompt, pressed "use PIN", or the system cancelled it (app went to background). Stay quiet, show the PIN pad. */
        data object Dismissed : Result
        /** Too many wrong fingers. The sensor is blocked for a while (or until the phone itself is unlocked). Use the PIN. */
        data object Locked : Result
        /** No sensor, none enrolled, security update needed or no device lock. Do not offer the fingerprint. */
        data object Unavailable : Result
        /** Timeout, could not process, vendor error. Say so once and let the user retry or use the PIN. */
        data object SensorError : Result
    }

    // BiometricManager.canAuthenticate(BIOMETRIC_STRONG) results
    const val CAN_SUCCESS = 0
    const val CAN_ERROR_NONE_ENROLLED = 11

    /** Maps the answer of BiometricManager.canAuthenticate(BIOMETRIC_STRONG). Only 0 means a strong biometric is enrolled and ready. */
    fun state(canAuthenticate: Int): State = when (canAuthenticate) {
        CAN_SUCCESS -> State.AVAILABLE
        CAN_ERROR_NONE_ENROLLED -> State.NONE_ENROLLED
        else -> State.UNAVAILABLE // no hardware (12), hardware unavailable (1), security update (15), unsupported (-2), unknown (-1), anything new
    }

    // BiometricPrompt.ERROR_* codes
    private const val E_HW_UNAVAILABLE = 1
    private const val E_CANCELED = 5
    private const val E_LOCKOUT = 7
    private const val E_LOCKOUT_PERMANENT = 9
    private const val E_USER_CANCELED = 10
    private const val E_NO_BIOMETRICS = 11
    private const val E_HW_NOT_PRESENT = 12
    private const val E_NEGATIVE_BUTTON = 13
    private const val E_NO_DEVICE_CREDENTIAL = 14
    private const val E_SECURITY_UPDATE_REQUIRED = 15

    /** Maps an authentication error code from the prompt. Unknown codes are treated as a sensor error, never as success. */
    fun fromError(code: Int): Result = when (code) {
        E_USER_CANCELED, E_NEGATIVE_BUTTON, E_CANCELED -> Result.Dismissed
        E_LOCKOUT, E_LOCKOUT_PERMANENT -> Result.Locked
        E_NO_BIOMETRICS, E_HW_NOT_PRESENT, E_HW_UNAVAILABLE, E_NO_DEVICE_CREDENTIAL, E_SECURITY_UPDATE_REQUIRED -> Result.Unavailable
        else -> Result.SensorError
    }

    /**
     * Whether the lock screen offers the fingerprint. All three must hold: the user switched it on, a PIN exists (the PIN is the fallback,
     * so no PIN means no fingerprint), and a strong biometric is enrolled right now. Enrolment is checked every time, so removing the last
     * fingerprint in the phone's settings stops the offer without any change here. The switch itself stays as the user set it.
     */
    fun shouldOffer(switchOn: Boolean, hasPin: Boolean, state: State): Boolean = switchOn && hasPin && state == State.AVAILABLE

    /**
     * How long a prompt may count as on screen without ever reporting. Android can lose the callback: the prompt is destroyed
     * with its activity, or a vendor build never answers. A flag that stays set stops onStart from deciding to re-lock, so
     * auto-lock would quietly stop working for the rest of the process.
     */
    const val PROMPT_MAX_MS = 120_000L

    /**
     * Whether a prompt that started at [startedAtMs] and whose activity is [ownerGone] still counts as on screen at [nowMs].
     * False once the activity is gone or the prompt has been up longer than [PROMPT_MAX_MS], which is what puts auto-lock back.
     */
    fun promptOnScreen(startedAtMs: Long, nowMs: Long, ownerGone: Boolean): Boolean =
        !ownerGone && nowMs >= startedAtMs && nowMs - startedAtMs <= PROMPT_MAX_MS

    /** Whether the switch in the Security screen can be turned ON now (turning it off is always possible). */
    fun canEnable(hasPin: Boolean, state: State): Boolean = hasPin && state == State.AVAILABLE
}
