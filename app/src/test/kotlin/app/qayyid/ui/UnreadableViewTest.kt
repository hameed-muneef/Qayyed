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
}
