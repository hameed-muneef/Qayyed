package app.qayyid.data

import app.qayyid.backup.BackupMode
import app.qayyid.database.RestoreSummary
import app.qayyid.domain.Budgets
import app.qayyid.ui.restoreDoneLines
import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a restore does to the budget file, at the controller's own seam: a backup that carried budgets applies them, and
 * one with no record clears the file and the result says so. This is the path that deletes data, so it is held by a case
 * that needs no device rather than by a sentence on a screen he may never open.
 */
class BudgetRestoreDecisionTest {
    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private val shop = Budgets.Budget("shop-1", "ميزانية الدكان", "YER", december, listOf(Budgets.Line("بقالة", 50_000, "")))

    private fun summary(budgets: Map<String, Any?>?) = RestoreSummary(
        createdAt = 0L, counts = emptyMap(), accounts = 1, mode = BackupMode.BUSINESS, budgets = budgets,
    )

    @Test fun aBackupThatCarriedBudgetsAppliesThem() {
        val restored = BackupController.budgetsForRestore(summary(BudgetStore.toMap(listOf(shop))))
        assertEquals(listOf(shop), restored)
    }

    @Test fun aBackupWithNoBudgetsRecordClearsTheFileAndTheResultSaysSo() {
        assertNull("no record must mean a clear, not an empty list that looks like a merchant with no budgets", BackupController.budgetsForRestore(summary(null)))
        assertTrue(restoreDoneLines(cashbookApplied = true, budgetsCleared = true).contains(S.budgetsRestoreCleared))
    }

    @Test fun aDamagedRecordIsRefusedRatherThanReadAsAnEmptyBook() {
        val damaged = mapOf("budgets" to listOf(mapOf("id" to "x")))
        try {
            BackupController.budgetsForRestore(summary(damaged))
            throw AssertionError("a damaged budgets record was accepted")
        } catch (e: IllegalArgumentException) {
            // The restore refuses the record; it does not clear the merchant's budgets because it could not read the copy.
        }
    }
}
