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
    /** Whether this run made the book, so cleanup takes it away again: the next case on this device expects the books it seeds itself. */
    private var madeBusiness = false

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
        runCatching { budgetsFile(Mode.BUSINESS).delete() }
        runCatching { storeFor(Mode.BUSINESS).save(emptyList(), replaceUnreadable = true) }
        if (madeBusiness) {
            runCatching { qApp.closeForSwap(Mode.BUSINESS) }
            runCatching { ctx.deleteDatabase(QayyidApp.DB_NAME) }
            madeBusiness = false
        }
    }

    /**
     * The defect, stated as the behaviour that must replace it: with a budgets file that will not open, the backup is made, it carries
     * the ledger and the cashbook, it carries no budgets, and it says so.
     */
    @Test fun anUnreadableBudgetsFileNoLongerStopsTheBackupAndTheFileSaysTheBudgetsAreOut() {
        val qApp = ctx as QayyidApp
        // The shop book, made here when the device has none: a backup of a book is what this case is about, and the device this runs on
        // after a fresh install has no book at all (run 51078547922, shard 0: "mode business has no database").
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        val mode = Mode.BUSINESS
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

    /**
     * A restore whose backup carries NO budgets must not clear a budgets file it cannot read. The old path wrote an empty list over it
     * with replaceUnreadable = true, so the merchant's only copy of his budgets was destroyed and the result still said «تم».
     */
    @Test fun aRestoreWithNoBudgetsLeavesAnUnreadableBudgetsFileAlone() {
        val qApp = ctx as QayyidApp
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        val mode = Mode.BUSINESS
        val currency = seedCurrency(qApp, mode)
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 1_000L, today, "بقالة")

        // The backup is made while the budgets file cannot be read, so it carries the ledger and the cashbook and no budgets.
        val damaged = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)
        budgetsFile(mode).writeBytes(damaged)
        val ctl = BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        assertTrue(ctl.export({ buf }, pw, rk, { buf.toByteArray() }).verified)

        // Restored over the same unreadable file: the file must survive, byte for byte, and the result must say why.
        val staged = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
        assertNull("the backup carried budgets it could not have read", staged.summary.budgets)
        ctl.commit(staged)
        assertTrue("the restore cleared a budgets file it could not read: the merchant's only copy of his budgets is gone", budgetsFile(mode).isFile)
        assertEquals("the unreadable budgets file was written over by a restore whose backup carried none", damaged.toList(), budgetsFile(mode).readBytes().toList())
        assertTrue("the result does not record that the budgets file was left alone because it could not be read", ctl.lastBudgetsClearRefusedUnreadable)
        assertTrue("the restore's own lines do not say the file was kept because it could not be read",
            app.qayyid.ui.restoreDoneLines(true, budgetsCleared = false, budgetsRefusedUnreadable = true, budgetsClearRefusedUnreadable = true).contains(S.budgetsRestoreNotCleared))
    }

    /**
     * The other half: a backup that DOES carry budgets replaces a file that will not open. That is the one route back for a file that
     * cannot be read, and the confirm step says it before the tap, so it stays.
     */
    @Test fun aRestoreThatCarriesBudgetsReplacesAnUnreadableBudgetsFile() {
        val qApp = ctx as QayyidApp
        if (!qApp.modeExists(Mode.BUSINESS)) { qApp.createMode(Mode.BUSINESS); madeBusiness = true }
        val mode = Mode.BUSINESS
        val currency = seedCurrency(qApp, mode)
        val category = qApp.cashbookOf(mode).snapshot().categoriesFor(CashKind.EXPENSE).first()
        qApp.cashbookOf(mode).addEntry(CashKind.EXPENSE, category, currency, 1_000L, today, "بقالة")
        assertTrue(storeFor(mode).save(listOf(app.qayyid.domain.Budgets.Budget("b-1", "ميزانية البيت", currency,
            app.qayyid.domain.Budgets.monthOf(today), listOf(app.qayyid.domain.Budgets.Line(category, 10_000L, "", null))))))

        val ctl = BackupController(qApp, mode)
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        assertTrue(ctl.export({ buf }, pw, rk, { buf.toByteArray() }).verified)

        budgetsFile(mode).writeBytes(byteArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1))
        assertTrue("the case did not manage to damage the budgets file", storeFor(mode).unreadable())

        val staged = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
        ctl.commit(staged)
        val after = storeFor(mode).load()
        assertEquals("a restore that carried budgets did not put them back over a file that could not be read: the merchant has no route back for that file", 1, after.size)
        assertEquals("b-1", after.first().id)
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
