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
        // A refusal with no line of its own keeps the generic one; the phone's own failure has its own, because a retry
        // cannot clear a full disk or a corrupt file.
        assertEquals(S.errGeneric, WriteFailure.textOf(other))
        assertEquals(S.errStorageSave, WriteFailure.textOf(full))
        assertEquals(S.errGeneric, WriteFailure.textOf(unknown))
        for (t in listOf(tooBig, notPositive, other, full, unknown)) {
            val line = WriteFailure.textOf(t)
            assertFalse("the exception's own words must not reach the screen: $line", line.contains("cash entry"))
            assertFalse("nor an English word from a system exception: $line", line.contains("ENOSPC"))
        }
    }

    @Test fun theLogKeepsTheKindTheTimeAndTheReason() {
        val line = WriteFailure.logLine(full, 1_700_000_000_000L)
        // Kind, class and code: the message that used to follow the class is what the buffer may not carry.
        assertTrue(line, line.startsWith("STORAGE 1700000000000 IOException io"))
        assertEquals("one line per failure, so a list can hold it", 1, line.lines().size)
        val multiline = WriteFailure.logLine(IOException("first\nsecond"), 1L)
        assertEquals("a message with a newline cannot break the list", 1, multiline.lines().size)
    }

    @Test fun onlyTheNewestTenAreKeptNewestFirst() {
        var log = emptyList<String>()
        for (i in 1..13) log = WriteFailure.appended(log, "OTHER $i X: y$i")
        assertEquals(10, log.size)
        assertEquals("OTHER 13 X: y13", log.first())
        assertEquals("OTHER 4 X: y4", log.last())
        assertFalse("the oldest fell off", log.any { it == "OTHER 3 X: y3" })
    }

    @Test fun aBlankLineNeverEntersTheLog() {
        assertEquals("a blank line is not a log line", emptyList<String>(), WriteFailure.appended(emptyList(), "   "))
    }

    @Test fun theSameFailureAgainIsNotAddedButADifferentOneIs() {
        val first = WriteFailure.appended(emptyList(), "REFUSED 1000 SQLiteConstraintException: refused")
        val again = WriteFailure.appended(first, "REFUSED 2000 SQLiteConstraintException: refused")
        assertEquals("a repeat of the newest line, apart from its time, adds nothing", first, again)
        val other = WriteFailure.appended(again, "STORAGE 3000 SQLiteFullException: full")
        assertEquals(2, other.size)
        val back = WriteFailure.appended(other, "REFUSED 4000 SQLiteConstraintException: refused")
        assertEquals("it is only the newest line that is compared, so an older repeat is a new event", 3, back.size)
    }

    @Test fun aRepeatedStartupFailureIsNotAddedAgainButAnotherTaskIs() {
        val a = WriteFailure.appended(emptyList(), "license REFUSED 1000 IOException: down")
        val again = WriteFailure.appended(a, "license REFUSED 2000 IOException: down")
        assertEquals(listOf("license REFUSED 1000 IOException: down"), again)
        val other = WriteFailure.appended(again, "nightly backup REFUSED 3000 IOException: down")
        assertEquals(2, other.size)
        val backup = WriteFailure.appended(other, "nightly backup REFUSED 4000 IOException: down")
        assertEquals(2, backup.size)
    }

    @Test fun alternatingFailuresAreAllKeptBecauseOnlyTheNewestLineIsCompared() {
        var log = emptyList<String>()
        for (i in 1..6) log = WriteFailure.appended(log, (if (i % 2 == 1) "STORAGE " else "OTHER ") + i + " X: y")
        assertEquals(6, log.size)
    }

    @Test fun aFailedWriteIsRecordedAndGetsTheLineForItsKind() {
        val seen = mutableListOf<Throwable>()
        val full = IllegalArgumentException("amount is above the limit")
        assertEquals(S.errTooBig, WriteFailure.report(full) { seen += it })
        val other = IllegalStateException("x")
        assertEquals(S.errGeneric, WriteFailure.report(other) { seen += it })
        assertEquals(listOf<Throwable>(full, other), seen)
    }
}
