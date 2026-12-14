package app.qayyid.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the box screen may say «السجل السابق غير معروف هنا.».
 *
 * The line was showing on a box this book had made itself: it read "no days sent" as "history unknown", and an empty history that
 * is known is not unknown (Fateh, 14 Dec 2026). The three states below are the whole rule.
 */
class BoxHistoryTest {
    @Test fun aBoxMadeHereSaysNothing() {
        assertTrue("a box this book created has a known, empty history", BoxHistory.isKnown(inBox = true, sentDays = emptySet(), createdHere = true))
    }

    @Test fun aBoxJoinedWithoutARestoreSaysIt() {
        assertFalse("a box joined by code, with no days behind it, is the case the line is for",
            BoxHistory.isKnown(inBox = true, sentDays = emptySet(), createdHere = false))
    }

    @Test fun aRestoredBookSaysNothing() {
        assertTrue("a restore carries the days, so the history is known", BoxHistory.isKnown(inBox = true, sentDays = setOf("2026-12-10"), createdHere = false))
    }

    @Test fun aBookInNoBoxSaysNothing() {
        assertTrue(BoxHistory.isKnown(inBox = false, sentDays = emptySet(), createdHere = false))
    }
}
