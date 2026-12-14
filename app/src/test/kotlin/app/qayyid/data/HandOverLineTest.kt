package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The retry path's failure reaches the ring, and the line says which failure it was.
 *
 * A retry whose rename failed returned false with nothing recorded: the merchant saw the warning and the ring had nothing to identify the failure
 * by. The line is now built in one place for both hand-over paths, from a closed-set literal, with no message, no path and no file name.
 */
class HandOverLineTest {
    private val at = 1_767_000_000_000L

    @Test fun theLineCarriesTheClosedSetCodeAndNothingElse() {
        val line = WriteFailure.handOverLine("business", StagedCashbook.HandOverFailure.STAGED_NOT_MOVED.code, at)
        assertTrue("the code is in the line", line.contains(StagedCashbook.HandOverFailure.STAGED_NOT_MOVED.code))
        assertTrue("the book is named, so two books cannot be confused", line.contains("business"))
        assertFalse("no path", line.contains("/"))
        assertFalse("no file name", line.contains(".pending") || line.contains(".staged"))
        assertFalse("no message text", line.contains("Exception"))
    }

    @Test fun theTwoHandOverFailuresAreTwoDifferentLines() {
        val moved = WriteFailure.handOverLine("business", StagedCashbook.HandOverFailure.STAGED_NOT_MOVED.code, at)
        val unreadable = WriteFailure.handOverLine("business", StagedCashbook.HandOverFailure.PENDING_UNREADABLE.code, at)
        assertFalse("two different facts must not read the same", moved == unreadable)
        assertTrue(unreadable.contains(StagedCashbook.HandOverFailure.PENDING_UNREADABLE.code))
    }

    @Test fun theSameFailureIsTheSameLineInBothBooksButNamesTheBook() {
        val business = WriteFailure.handOverLine("business", StagedCashbook.HandOverFailure.STAGED_NOT_MOVED.code, at)
        val personal = WriteFailure.handOverLine("personal", StagedCashbook.HandOverFailure.STAGED_NOT_MOVED.code, at)
        assertFalse(business == personal)
        assertEquals(business.replace("business", "X"), personal.replace("personal", "X"))
    }
}
