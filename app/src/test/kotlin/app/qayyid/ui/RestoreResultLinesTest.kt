package app.qayyid.ui

import app.qayyid.S
import app.qayyid.database.RestoreSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /**
     * The value the line depends on, held directly: a summary that carried a budgets record did not clear anything, and
     * one with no record did. Inverted, this case goes red while every wording case above still passes - which is exactly
     * how the merchant came to be told nothing about budgets that went.
     */
    @Test fun theNoteFollowsTheSummarysOwnRecordAndNotTheScreen() {
        val withBudgets = RestoreSummary(createdAt = 0L, counts = emptyMap(), accounts = 1, budgets = mapOf("budgets" to emptyList<Any>()))
        val withoutBudgets = RestoreSummary(createdAt = 0L, counts = emptyMap(), accounts = 1, budgets = null)
        assertFalse(budgetsClearedByRestore(withBudgets))
        assertTrue(budgetsClearedByRestore(withoutBudgets))
    }

    @Test fun aRestoreThatDidNotApplyItsCashbookStillReadsAsAFailureFirst() {
        val lines = restoreDoneLines(cashbookApplied = false, budgetsCleared = true)
        assertEquals(S.restoredCashNotApplied, lines.first())
        assertTrue(lines.contains(S.cashFileKept))
        assertTrue(lines.contains(S.budgetsRestoreCleared))
    }
}
