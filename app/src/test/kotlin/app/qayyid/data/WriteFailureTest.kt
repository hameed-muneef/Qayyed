package app.qayyid.data

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A failed write says what kind of failure it was, shows the merchant a line he can act on, and keeps the reason for
 * later. The reason never reaches the screen: the exception's own words are written for whoever reads the code.
 */
class WriteFailureTest {
    private val tooBig = IllegalArgumentException("cash entry amount is above the limit")
    private val notPositive = IllegalArgumentException("cash entry amount must be positive")
    private val other = IllegalArgumentException("cash entry currency is empty")
    private val full = IOException("ENOSPC: no space left on device")
    private val unknown = IllegalStateException("boom")

    @Test fun theThreeKindsAreToldApart() {
        assertEquals(WriteFailureKind.REFUSED, WriteFailure.kindOf(tooBig))
        assertEquals(WriteFailureKind.REFUSED, WriteFailure.kindOf(other))
        assertEquals(WriteFailureKind.STORAGE, WriteFailure.kindOf(full))
        assertEquals(WriteFailureKind.OTHER, WriteFailure.kindOf(unknown))
    }

    @Test fun theMerchantGetsTheLineForWhatHappened() {
        assertEquals(S.errTooBig, WriteFailure.textOf(tooBig))
        assertEquals(S.errAmount, WriteFailure.textOf(notPositive))
        // No merchant wording exists for the rest yet, so they get the existing generic line, never the raw message.
        assertEquals(S.errGeneric, WriteFailure.textOf(other))
        assertEquals(S.errGeneric, WriteFailure.textOf(full))
        assertEquals(S.errGeneric, WriteFailure.textOf(unknown))
        for (t in listOf(tooBig, notPositive, other, full, unknown)) {
            val line = WriteFailure.textOf(t)
            assertFalse("the exception's own words must not reach the screen: $line", line.contains("cash entry"))
            assertFalse("nor an English word from a system exception: $line", line.contains("ENOSPC"))
        }
    }

    @Test fun theLogKeepsTheKindTheTimeAndTheReason() {
        val line = WriteFailure.logLine(full, 1_700_000_000_000L)
        assertTrue(line.startsWith("STORAGE 1700000000000 IOException: ENOSPC"), line)
        assertEquals(1, line.lines().size, "one line per failure, so a list can hold it")
        val multiline = WriteFailure.logLine(IOException("first\nsecond"), 1L)
        assertEquals(1, multiline.lines().size, "a message with a newline cannot break the list")
    }

    @Test fun onlyTheNewestTenAreKeptNewestFirst() {
        var log = emptyList<String>()
        for (i in 1..13) log = WriteFailure.appended(log, "OTHER $i X: y")
        assertEquals(10, log.size)
        assertEquals("OTHER 13 X: y", log.first())
        assertEquals("OTHER 4 X: y", log.last())
        assertFalse("the oldest fell off", log.any { it == "OTHER 3 X: y" })
    }

    @Test fun aBlankLineNeverEntersTheLog() {
        assertEquals(listOf("OTHER 1 X: y"), WriteFailure.appended(emptyList(), "   "))
    }
}
