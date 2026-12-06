package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the instrumented test decides that the PIN pad took a digit. Every case here is a real shape from the pad's trace: the pad logs
 * "key accepted: digits held=N of L" as it takes each digit, then clears them ("entry complete: digits cleared") so the last count in a
 * working run is 0, and a wrong PIN clears them while the pad stays, leaving the earlier attempt's lines in the same window.
 */
class PadLogTest {

    private val atWarning = "logcat -d -s QAYYID_PIN:W"
    private val atVerbose = "logcat -d -s QAYYID_PIN:V"

    /** A logcat line as the emulator writes it, so the parsing is exercised against the real shape and not a bare sentence. */
    private fun line(msg: String) = "12-06 15:52:01.123  1234  5678 W QAYYID_PIN: " + msg + "\n"

    private fun composition() = line("pad entered composition (length=4)")
    private fun accepted(n: Int, of: Int = 4) = line("key accepted: digits held=" + n + " of " + of)

    /** The first attempt answered, so the second was never run. */
    private fun read(text: String?, expected: Int, from: String) =
        PadLog.read(PadLog.Attempt(atWarning, text), PadLog.Attempt(atVerbose, null), expected, from)

    @Test fun aDigitCountsOnlyOnceThePadHasAcceptedIt() {
        val beforeTap = composition() + accepted(1) + accepted(2)
        val afterTap = beforeTap + accepted(3)
        assertTrue(read(afterTap, 3, beforeTap).accepted)
        assertFalse("the pad has not taken the third digit yet", read(beforeTap, 3, beforeTap).accepted)
    }

    @Test fun theLastDigitCountsEvenThoughThePadHasAlreadyClearedItsDigits() {
        val beforeTap = composition() + accepted(1) + accepted(2) + accepted(3)
        val afterTap = beforeTap + accepted(4) + line("entry complete: digits cleared") +
            line("pad left composition or was reset: digits held=0")
        val got = read(afterTap, 4, beforeTap)
        assertTrue("the fourth digit was taken, then the pad cleared itself", got.accepted)
        assertEquals("the failure message must never say 0 for a pad that held 4", 4, got.highestHeld)
    }

    @Test fun theEarlierAttemptDoesNotAnswerForTheRetryInsideTheSameComposition() {
        val firstAttempt = composition() + accepted(1) + accepted(2) + accepted(3) + accepted(4) +
            line("pin rejected: digits cleared")
        val retryFirstDigit = firstAttempt + accepted(1)
        assertTrue("the retry's own first digit", read(retryFirstDigit, 1, firstAttempt).accepted)
        assertFalse("the retry has not reached a second digit", read(retryFirstDigit, 2, firstAttempt).accepted)
    }

    @Test fun aTraceThatCouldNotBeReadIsNotAPass() {
        val nothing = read(null, 1, "")
        assertFalse(nothing.accepted)
        assertNull("nothing was read, so there is no count to report", nothing.highestHeld)
        assertNull("no attempt answered, so there is no attempt to name", nothing.used)
        assertFalse(read("", 1, "").accepted)
    }

    @Test fun theHighestCountComesFromAnyLineAndReportsWhatThePadDidHold() {
        val trace = composition() + accepted(1) + accepted(2)
        assertEquals(2, read(trace, 3, "").highestHeld)
    }

    @Test fun whenTheFirstReadIsEmptyTheSecondOneIsUsedAndNamed() {
        val trace = composition() + accepted(1)
        val got = PadLog.read(PadLog.Attempt(atWarning, ""), PadLog.Attempt(atVerbose, trace), 1, "")
        assertTrue(got.accepted)
        assertEquals("the reading must name the attempt that answered", atVerbose, got.used?.command)
        assertTrue("a failure message must say which attempt answered", got.used!!.describe().endsWith(" bytes"))
    }

    @Test fun aFailureSaysWhatEachAttemptReturned() {
        val bothEmpty = PadLog.attempts(PadLog.Attempt(atWarning, ""), PadLog.Attempt(atVerbose, "   \n"))
        assertEquals(atWarning + ": empty; " + atVerbose + ": empty", bothEmpty)
        val secondNotRun = PadLog.attempts(PadLog.Attempt(atWarning, composition()), PadLog.Attempt(atVerbose, null))
        assertTrue("an attempt that was not run says so instead of claiming a size", secondNotRun.endsWith(atVerbose + ": not run"))
        val sized = PadLog.attempts(PadLog.Attempt(atWarning, "abc"), PadLog.Attempt(atVerbose, null))
        assertEquals(atWarning + ": 3 bytes; " + atVerbose + ": not run", sized)
    }

    @Test fun anEarlierCompositionInTheBufferDoesNotAnswerForThisOne() {
        // The whole buffer as one logcat read returns it: an earlier PIN that was entered and cleared, then the pad on screen now.
        val earlier = composition() + accepted(1) + accepted(2) + accepted(3) + accepted(4) +
            line("entry complete: digits cleared") + line("pad left composition or was reset: digits held=0")
        val bufferBeforeTap = earlier + composition()
        assertFalse(
            "an earlier composition's held=1 line is not this tap's acceptance",
            read(bufferBeforeTap, 1, bufferBeforeTap).accepted
        )
        val afterTap = bufferBeforeTap + accepted(1)
        assertTrue("this tap's own acceptance line", read(afterTap, 1, bufferBeforeTap).accepted)
        assertEquals(
            "the highest count must come from the composition on screen, not from the earlier one",
            1, read(afterTap, 2, bufferBeforeTap).highestHeld
        )
    }

    @Test fun aBufferAndASliceOfItAreJudgedOnTheSameWindow() {
        // What the instrumented test handed over: the whole buffer as the trace, and the window after the last composition as the
        // starting point. Counting each side over a different window made an old held=1 line answer for the tap that had not happened.
        val earlier = composition() + accepted(1) + line("entry complete: digits cleared")
        val current = composition()
        val bufferBeforeTap = earlier + current
        val sliceBeforeTap = bufferBeforeTap.substringAfterLast("pad entered composition", "")
        assertFalse(read(bufferBeforeTap, 1, sliceBeforeTap).accepted)
        assertEquals(
            "no count from the earlier composition may reach the failure message",
            null, read(bufferBeforeTap, 1, sliceBeforeTap).highestHeld
        )
        assertTrue(read(bufferBeforeTap + accepted(1), 1, sliceBeforeTap).accepted)
    }
}
