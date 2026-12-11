package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The forgotten-PIN reset: offered only with a PIN and a device credential, and it clears the PIN and nothing else.
 *
 * "Nothing else" is checked by recording: the only surface the rule is given is [PinReset.Pin], and the test's fake logs
 * every call it receives, so a reset that tried to touch the attempt counter, the wait, the book or a backup would have to
 * appear in that log.
 */
class PinResetTest {
    private class FakePin(override var hasPin: Boolean = true) : PinReset.Pin {
        val calls = ArrayList<String>()
        var fails = 3
        var waitMs = 60_000L
        override fun clear() { calls += "clear"; hasPin = false }
    }

    @Test
    fun theWayBackIsOfferedOnlyWithAPinAndADeviceCredential() {
        assertTrue(PinReset.offered(hasPin = true, deviceSecure = true))
        assertFalse(PinReset.offered(hasPin = false, deviceSecure = true), "no PIN, nothing to forget")
        assertFalse(PinReset.offered(hasPin = true, deviceSecure = false), "no device credential, nothing to confirm with")
        assertFalse(PinReset.offered(hasPin = false, deviceSecure = false))
    }

    @Test
    fun aConfirmedResetClearsThePin() {
        val pin = FakePin()
        assertTrue(PinReset.apply(PinReset.RESULT_OK, pin))
        assertFalse(pin.hasPin, "the PIN is gone")
        assertEquals(listOf("clear"), pin.calls, "the reset asked the PIN to clear itself, once")
    }

    @Test
    fun anUnconfirmedResultChangesNothing() {
        for (code in listOf(0 /* RESULT_CANCELED */, 1, 2, -2)) {
            val pin = FakePin()
            assertFalse(PinReset.apply(code, pin), "result $code did not confirm the reset")
            assertTrue(pin.hasPin, "the PIN is still there after result $code")
            assertEquals(emptyList<String>(), pin.calls, "result $code touched the PIN")
            assertEquals(3, pin.fails, "the attempt counter is untouched")
            assertEquals(60_000L, pin.waitMs, "the wait is untouched")
        }
    }
}
