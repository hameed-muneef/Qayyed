package app.qayyid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One rule for counting anything in Arabic: one, two, three to ten, then the singular again. The screens used to build these
 * sentences by hand, so a count of one read "1 حركة" and a count of two read "2 حركة".
 */
class CountWordsTest {
    private fun plain(s: String) = s.filter { it != '\u2066' && it != '\u2069' }

    @Test fun everyCountFollowsTheSameAgreement() {
        assertEquals("حركة واحدة", S.entriesCount(1))
        assertEquals("حركتان", S.entriesCount(2))
        assertEquals("3 حركات", plain(S.entriesCount(3)))
        assertEquals("10 حركات", plain(S.entriesCount(10)))
        assertEquals("11 حركة", plain(S.entriesCount(11)))
        assertEquals("100 حركة", plain(S.entriesCount(100)))
    }

    @Test fun theUnsentDaysLineAgreesWithItsCount() {
        assertTrue(S.boxUnsentDays(1).startsWith("يوم سابق"))
        assertTrue(S.boxUnsentDays(2).startsWith("يومان"))
        assertTrue(plain(S.boxUnsentDays(5)).startsWith("5 أيام"))
        assertTrue(plain(S.boxUnsentDays(12)).startsWith("12 يومًا"))
    }

    @Test fun theSharedBoxCountsUseTheSameRule() {
        // These were a second hand-built copy of the rule; they now come from the one function.
        assertEquals(S.entriesCount(1), S.boxExportReady(1).removePrefix("جاهز للإرسال: "))
        assertEquals(S.entriesCount(2), S.boxExportReady(2).removePrefix("جاهز للإرسال: "))
        assertEquals(S.entriesCount(4), S.boxExportReady(4).removePrefix("جاهز للإرسال: "))
    }

    @Test fun aCountedFigureIsIsolatedSoItReadsRightToLeft() {
        val s = S.entriesCount(7)
        assertTrue("a number inside Arabic text needs the isolate markers", s.startsWith("\u2066"))
        assertFalse(s.startsWith("7"))
    }
}
