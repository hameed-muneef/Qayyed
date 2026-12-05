package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnreadableViewTest {
    @Test fun aRestoreThatWasNotAppliedHasNoCopyLineAndNoRestoreFromCopyAction() {
        for (hasCopy in listOf(true, false)) {
            val v = unreadableView(afterRestore = true, hasBackupCopy = hasCopy)
            assertEquals(S.cashRestoredNotApplied, v.body)
            assertFalse(v.showRestoreCopy); assertFalse(v.showNoCopyLine)
        }
    }

    @Test fun anUnreadableCashbookStillOffersTheCopyWhereItExists() {
        val withCopy = unreadableView(afterRestore = false, hasBackupCopy = true)
        assertEquals(S.cashUnreadableBody, withCopy.body); assertTrue(withCopy.showRestoreCopy); assertFalse(withCopy.showNoCopyLine)
        val without = unreadableView(afterRestore = false, hasBackupCopy = false)
        assertFalse(without.showRestoreCopy); assertTrue(without.showNoCopyLine)
    }

    @Test fun theNotAppliedTextDoesNotClaimTheBookIsDamagedOrOffersACopy() {
        assertFalse(S.cashRestoredNotApplied.contains("تالف"))
        assertTrue(S.cashRestoredNotApplied.contains("أغلق التطبيق"))
    }

    @Test fun theTitleMatchesTheState() {
        assertEquals(S.cashRestoredNotAppliedTitle, unreadableView(afterRestore = true, hasBackupCopy = false).title)
        assertFalse("the not-applied title does not say damaged", S.cashRestoredNotAppliedTitle.contains("تالف"))
        assertEquals(S.cashUnreadableTitle, unreadableView(afterRestore = false, hasBackupCopy = true).title)
    }

    @Test fun aCashbookThatCouldNotOpenAfterARestoreSaysTheRestoreWorkedAndOffersNoCopy() {
        val v = unreadableView(afterRestore = true, hasBackupCopy = true, openFailedAfterRestore = true)
        assertEquals(S.cashUnavailableTitle, v.title); assertEquals(S.cashUnavailableAfterRestore, v.body)
        assertFalse(v.showRestoreCopy); assertFalse(v.showNoCopyLine)
        assertTrue(S.cashUnavailableAfterRestore.contains("تمّت استعادة"))
        assertTrue("it promises a new attempt, not a result", S.cashUnavailableAfterRestore.contains("سيحاول"))
        assertFalse(S.cashUnavailableAfterRestore.contains("سيُحمَّل"))
        assertFalse(S.cashUnavailableTitle.contains("تالف"))
    }
}
