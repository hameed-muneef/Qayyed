package app.qayyid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertFalse("no PIN, nothing to forget", PinReset.offered(hasPin = false, deviceSecure = true))
        assertFalse("no device credential, nothing to confirm with", PinReset.offered(hasPin = true, deviceSecure = false))
        assertFalse(PinReset.offered(hasPin = false, deviceSecure = false))
    }

    @Test
    fun aConfirmedResetClearsThePin() {
        val pin = FakePin()
        assertTrue(PinReset.apply(PinReset.RESULT_OK, pin))
        assertFalse("the PIN is gone", pin.hasPin)
        assertEquals("the reset asked the PIN to clear itself, once", listOf("clear"), pin.calls)
    }

    @Test
    fun anUnconfirmedResultChangesNothing() {
        for (code in listOf(0 /* RESULT_CANCELED */, 1, 2, -2)) {
            val pin = FakePin()
            assertFalse("result $code did not confirm the reset", PinReset.apply(code, pin))
            assertTrue("the PIN is still there after result $code", pin.hasPin)
            assertEquals("result $code touched the PIN", emptyList<String>(), pin.calls)
            assertEquals("the attempt counter is untouched", 3, pin.fails)
            assertEquals("the wait is untouched", 60_000L, pin.waitMs)
        }
    }
}
