package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A backup that carried no budgets clears the budgets file, and the backup itself worked: the result says so where he is
 * looking when it happens. The note used to live on the budgets screen, so a merchant who restored to fix a ledger and
 * never opened that screen was told nothing about the budgets that went.
 */
class RestoreResultLinesTest {
    @Test fun aBackupWithNoBudgetsSaysSoOnTheRestoreResult() {
        val lines = restoreDoneLines(cashbookApplied = true, budgetsCleared = true)
        assertEquals(S.restoredDone, lines.first())
        assertTrue(lines.contains(S.budgetsRestoreCleared))
    }

    @Test fun aBackupThatCarriedBudgetsSaysNothingAboutThem() {
        assertEquals(listOf(S.restoredDone), restoreDoneLines(cashbookApplied = true, budgetsCleared = false))
    }

    @Test fun aRestoreThatDidNotApplyItsCashbookStillReadsAsAFailureFirst() {
        val lines = restoreDoneLines(cashbookApplied = false, budgetsCleared = true)
        assertEquals(S.restoredCashNotApplied, lines.first())
        assertTrue(lines.contains(S.cashFileKept))
        assertTrue(lines.contains(S.budgetsRestoreCleared))
    }
}
