package app.qayyid.domain

import app.qayyid.domain.BiometricRules.Result
import app.qayyid.domain.BiometricRules.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BiometricRulesTest {
    @Test fun onlyZeroMeansAStrongBiometricIsReady() {
        assertEquals(State.AVAILABLE, BiometricRules.state(0))
        assertEquals(State.NONE_ENROLLED, BiometricRules.state(11))
        for (c in listOf(12, 1, 15, -2, -1, 99, -7)) assertEquals(State.UNAVAILABLE, BiometricRules.state(c), "code $c")
    }

    @Test fun cancelAndNegativeButtonAndSystemCancelStayQuiet() {
        for (c in listOf(10, 13, 5)) assertEquals(Result.Dismissed, BiometricRules.fromError(c), "code $c")
    }

    @Test fun lockoutTemporaryAndPermanentBothSendTheUserToThePin() {
        assertEquals(Result.Locked, BiometricRules.fromError(7))
        assertEquals(Result.Locked, BiometricRules.fromError(9))
    }

    @Test fun missingSensorOrEnrolmentOrDeviceLockMeansUnavailable() {
        for (c in listOf(11, 12, 1, 14, 15)) assertEquals(Result.Unavailable, BiometricRules.fromError(c), "code $c")
    }

    @Test fun timeoutUnableToProcessVendorNoSpaceAndUnknownAreSensorErrors() {
        for (c in listOf(2, 3, 4, 8, 0, 6, 16, 1000, -1)) assertEquals(Result.SensorError, BiometricRules.fromError(c), "code $c")
    }

    @Test fun noErrorCodeEverMapsToSuccess() {
        for (c in -20..200) assertFalse(BiometricRules.fromError(c) == Result.Success, "code $c")
    }

    @Test fun offeredOnlyWhenSwitchedOnAndPinSetAndEnrolled() {
        for (sw in listOf(false, true)) for (pin in listOf(false, true)) for (st in State.values()) {
            val want = sw && pin && st == State.AVAILABLE
            assertEquals(want, BiometricRules.shouldOffer(sw, pin, st), "switch=$sw pin=$pin state=$st")
        }
    }

    @Test fun removingTheLastFingerprintStopsTheOfferWithoutChangingTheSwitch() {
        assertTrue(BiometricRules.shouldOffer(true, true, State.AVAILABLE))
        assertFalse(BiometricRules.shouldOffer(true, true, State.NONE_ENROLLED))
        assertTrue(BiometricRules.shouldOffer(true, true, BiometricRules.state(0)))
    }

    @Test fun switchCanBeTurnedOnOnlyWithPinAndEnrolment() {
        assertTrue(BiometricRules.canEnable(true, State.AVAILABLE))
        assertFalse(BiometricRules.canEnable(false, State.AVAILABLE))
        assertFalse(BiometricRules.canEnable(true, State.NONE_ENROLLED))
        assertFalse(BiometricRules.canEnable(true, State.UNAVAILABLE))
    }

    /**
     * A prompt that never reports must stop counting as on screen, because the flag it feeds is what stops the app from
     * deciding to re-lock. Stuck true, auto-lock stops working silently until the process is killed.
     */
    @Test fun aPromptThatNeverReportsStopsCountingSoAutoLockWorksAgain() {
        assertTrue(BiometricRules.promptOnScreen(1_000L, 1_001L, ownerGone = false), "a fresh prompt is on screen")
        assertTrue(BiometricRules.promptOnScreen(1_000L, 1_000L + BiometricRules.PROMPT_MAX_MS, ownerGone = false), "still inside the cap")
        assertFalse(BiometricRules.promptOnScreen(1_000L, 1_001L + BiometricRules.PROMPT_MAX_MS, ownerGone = false), "past the cap it must not count")
    }

    @Test fun aPromptWhoseActivityIsGoneStopsCountingAtOnce() {
        assertFalse(BiometricRules.promptOnScreen(1_000L, 1_001L, ownerGone = true))
        assertFalse(BiometricRules.promptOnScreen(0L, 0L, ownerGone = true))
    }
}
