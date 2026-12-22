package app.qayyid

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.data.BackupController
import app.qayyid.data.BudgetStore
import app.qayyid.data.CashKind
import app.qayyid.data.LocalClock
import app.qayyid.data.Mode
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.database.RestoreSummary
import app.qayyid.ui.BackupDoneBody
import app.qayyid.ui.QayyidTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A budgets file that will not open used to stop the whole backup, and that is the worst shape a fault can take here: the merchant
 * cannot copy the ledger or the cashbook because a plan file will not parse, and the restore that would repair the plan file needs a
 * backup he cannot make. BudgetStore.backupRecord() threw from BackupController.budgetsRecord(), which both the manual export and the
 * scheduled build called before the database was exported (main, 22 Dec 2026).
 *
 * These cases pin the shape of the repair: carry the ledger and the cashbook, leave the budgets out, and say which part is missing.
 * Against ed70a27b the first case fails on the throw, before any assertion runs, which is the point.
 */
@RunWith(AndroidJUnit4::class)
class BackupWithoutBudgetsTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today: String get() = LocalClock.today().toString()

    private fun storeFor(mode: Mode) = BudgetStore(ctx, mode, AndroidKeyWrapper("qayyid_budget_wrap"))

    /** The budgets file itself, so this case can damage it the way a kill during a save would: present, and not decodable. */
    private fun budgetsFile(mode: Mode): File = File(ctx.noBackupFilesDir, mode.budgetStem + ".enc")

    private fun seedCurrency(qApp: QayyidApp, mode: Mode): String {
        val store = qApp.store(mode, create = false)
        store.snapshot().activeCurrencies().firstOrNull()?.let { return it }
        val code = "YER"
        store.setCurrencyEnabled(code, true, cashbookRecords = 0)
        val after = qApp.store(mode, create = false).snapshot().activeCurrencies()
        assertTrue("the book still offers no currency after switching " + code + " on: " + after, after.contains(code))
        return code
    }

    @After fun cleanUp() {
        val qApp = ctx as QayyidApp
        // The damaged file is this case's own doing and would make every later case on this device read "budgets unreadable": put a
        // readable, empty one back. The cashbook entry the case writes stays, as it does in the budgets propagation cases: the app
        // refuses to switch off a currency that holds records, and a cancelled entry still counts as one.
        runCatching { budgetsFile(qApp.mode()).delete() }
        runCatching { storeFor(qApp.mode()).save(emptyList(), replaceUnreadable = true) }
    }

    /**
     * The defect, stated as the behaviour that must replace it: with a budgets file that will not open, the backup is made, it carries
     * the ledger and the cashbook, it carries no budgets, and it says so.
     */
    @Test fun anUnreadableBudgetsFileNoLongerStopsTheBackupAndTheFileSaysTheBudgetsAreOut() {
        val qApp = ctx as QayyidApp
        val mode = qApp.mode()
        val currency = seedCurrency(qApp, mode)
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 4_000L, today, "بقالة")
        val ledgerEntries = qApp.store(mode).snapshot().entries.size.toLong()

        // The budgets file is there and will not decode: bytes the wrapper cannot unwrap, which is what a kill during a save leaves.
        budgetsFile(mode).writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15))
        assertTrue("the case did not manage to make the budgets file unreadable, so it proves nothing", storeFor(mode).unreadable())

        val ctl = BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        // On ed70a27b this line throws IllegalStateException("budgets file is present and not readable") and no backup exists at all.
        val result = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
        assertTrue("the backup did not verify", result.verified)
        assertTrue("the backup was made with a budgets file that would not open and did not say the budgets were left out", result.budgetsOmitted)
        assertNull("the backup carried a budgets record read from a file that does not decode", result.summary.budgets)

        // The FILE, not the in-memory summary: stage reads it back the way a restore would.
        val staged = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
        assertNull("the file carries a budgets record although the budgets file does not decode", staged.summary.budgets)
        assertNotNull("the file carries no cashbook: one unreadable budgets file must not cost the cashbook", staged.summary.cashbook)
        assertEquals("the file's ledger count does not match the book it was taken from", ledgerEntries, staged.summary.counts["ledger_entry"])
    }

    /** The result says which part is missing, on the screen, next to the counts: not only in a status line on another screen. */
    @Test fun theResultShowsTheSentenceWhenTheBudgetsWereLeftOut() {
        rule.setContent {
            QayyidTheme {
                Column {
                    BackupDoneBody(BackupController.BackupResult(summary(), true, budgetsOmitted = true)) {}
                }
            }
        }
        rule.onNodeWithTag("backup_done").assertIsDisplayed()
        rule.onNodeWithTag("backup_budgets_omitted").assertIsDisplayed()
        rule.onNodeWithText(S.backupWithoutBudgets).assertIsDisplayed()
    }

    /** And a complete backup says nothing about budgets: a line that is always there tells him nothing. */
    @Test fun aCompleteBackupSaysNothingAboutBudgets() {
        rule.setContent {
            QayyidTheme {
                Column {
                    BackupDoneBody(BackupController.BackupResult(summary(), true, budgetsOmitted = false)) {}
                }
            }
        }
        rule.onNodeWithTag("backup_done").assertIsDisplayed()
        assertEquals("a backup that carried its budgets still shows the missing-part line", 0, rule.onAllNodesWithTag("backup_budgets_omitted").fetchSemanticsNodes().size)
    }

    private fun summary() = RestoreSummary(createdAt = 1L, counts = mapOf("ledger_entry" to 5L), accounts = 1, formatVersion = 1)
}
