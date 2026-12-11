package app.qayyid.domain

/**
 * The way back into a book whose PIN was forgotten.
 *
 * The PIN guards the screen, not the data: it is a salted hash and nothing is encrypted with it, so a merchant who forgets
 * it would otherwise be shut out of his own book for good. The way back is the phone's own credential, which is stronger
 * than the app's PIN and is the thing the phone already trusts to unlock the device.
 *
 * This object holds the whole rule, and it is deliberately small: the reset is offered only when there is a PIN to forget
 * and a device credential to confirm it, and it does nothing at all unless the device reported success. What it acts on is
 * the PIN alone ([Pin]); it cannot reach the book, the entries, the backup or the licence, because nothing else is handed
 * to it. The Android side ([app.qayyid.data.DeviceCredential]) only asks the system and returns the result code.
 */
object PinReset {
    /**
     * Android's `Activity.RESULT_OK`. Written here so the rule can be tested without the framework and so no caller
     * compares a raw -1.
     */
    const val RESULT_OK = -1

    /**
     * The one thing a reset may touch. [app.qayyid.data.PinManager] implements it; a test implements it to record every
     * call, which is how "it changes nothing else" is checked rather than asserted.
     */
    interface Pin {
        val hasPin: Boolean

        /** Removes the stored hash, salt and length. The book and its data are not part of this interface at all. */
        fun clear()
    }

    /**
     * Whether the lock screen shows the way back. No PIN means nothing to forget; no device credential means nothing to
     * confirm with, and then the action is not offered rather than offered and failing.
     */
    fun offered(hasPin: Boolean, deviceSecure: Boolean): Boolean = hasPin && deviceSecure

    /**
     * Applies the result the device credential returned: only [RESULT_OK] clears the PIN, and a dismissal, a back press or
     * a failed confirmation changes nothing, including the attempt counter and the wait the PIN already carries. Returns
     * true when the PIN was cleared.
     */
    fun apply(resultCode: Int, pin: Pin): Boolean {
        if (resultCode != RESULT_OK) return false
        pin.clear()
        return true
    }
}
