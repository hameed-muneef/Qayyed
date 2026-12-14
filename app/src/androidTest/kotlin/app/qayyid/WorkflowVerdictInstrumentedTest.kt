package app.qayyid

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.CashbookAggregator
import app.qayyid.data.CashbookSnapshot
import app.qayyid.data.Mode
import app.qayyid.data.Snapshot
import app.qayyid.database.DatabaseKeyStore
import app.qayyid.database.DbSlot
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Verdict case 3: one shift, end to end, on a real device with the app's own encrypted books.
 *
 * The merchant's day: one customer owes 1,000.00; he pays it in three cash instalments (300, 200, 500); the debt reaches zero; the cashbox
 * shows exactly the 1,000 that came in. Then the phone is closed and opened again, and both figures are read again - the ledger's and the
 * cashbox's, each asserted on its own, because they answer different questions and a shared total would hide one of them going wrong. Then
 * the merchant switches to the personal book and must find nothing of the shop there, and switches back and finds his day intact.
 *
 * The cashbox figure is computed the way the app computes it (CashbookAggregator.unifiedItems over the ledger snapshot, then summarize), not
 * summed by this test: a test that adds the three payments itself would pass even if the app's own feed lost one.
 */
@RunWith(AndroidJUnit4::class)
class WorkflowVerdictInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val business = DbSlot("workflow-test-business.db", "workflow-test-business-key.bin", "workflow-test-business-staging.db")
    private val personal = DbSlot("workflow-test-personal.db", "workflow-test-personal-key.bin", "workflow-test-personal-staging.db")
    private val opened = mutableListOf<QayyidDatabase>()
    private var tick = 1_000L
    private val R = Side.RECEIVABLE

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    private fun open(slot: DbSlot, tag: String): Pair<QayyidDatabase, LedgerRepository> {
        val key = DatabaseKeyStore(ctx, dbName = slot.db, keyFileName = slot.keyFile).getOrCreate()
        val db = QayyidDatabaseFactory.openEncrypted(ctx, slot.db, key).also { opened += it }
        return db to LedgerRepository(db, clock = { TestClock.at(++tick) }, bookTag = tag)
    }

    private fun close() { opened.forEach { it.close() }; opened.clear() }

    @After fun tearDown() {
        close()
        listOf(business, personal).forEach { slot ->
            ctx.deleteDatabase(slot.db)
            File(ctx.noBackupFilesDir, slot.keyFile).delete()
        }
    }

    /** The ledger as the screens read it, built from the book itself rather than from anything this test kept in memory. */
    private fun snapshot(db: QayyidDatabase): Snapshot {
        val dao = db.ledgerDao()
        return Snapshot(dao.business(), listOf("YER"), dao.allParties(), dao.allEntries(), dao.allAllocations())
    }

    /** The cashbox inflow for the day, through the app's own feed and its own totals. */
    private fun cashIn(db: QayyidDatabase, mode: Mode): Long {
        val items = CashbookAggregator.unifiedItems(snapshot(db), CashbookSnapshot(emptyList(), mode = mode))
        return CashbookAggregator.summarize(items, "YER").incomeMinor
    }

    @Test fun aShiftOfThreeCashPaymentsZeroesTheDebtAndTheCashboxCountsTheSameThousand() {
        val (bDb, bRepo) = open(business, "business")
        bRepo.setupBusiness("متجر الأمل", "YE", listOf("YER")).ok()
        val ali = bRepo.addParty("علي", "777", true, false).ok()
        val debt = bRepo.recordDebt(ali, R, "YER", Minor(100_000), "2026-12-14").ok()
        assertEquals("he owes 1,000.00", 100_000L, bRepo.balance(ali, R, "YER"))

        // Three cash instalments, each placed on the debt as it is taken: 300, 200, 500.
        var paid = 0L
        for (amount in listOf(30_000L, 20_000L, 50_000L)) {
            val p = bRepo.recordPayment(ali, R, "YER", Minor(amount), "2026-12-14").ok()
            bRepo.allocate(p.id, debt.id, Minor(amount)).ok()
            paid += amount
        }

        // The ledger's answer and the cashbox's answer, asserted apart: the debt is settled, and the cash that came in is exactly 1,000.
        assertEquals("the debt is settled", 0L, bRepo.balance(ali, R, "YER"))
        assertEquals("three payments on the ledger, not one netted figure", paid, snapshot(bDb).flow("PAYMENT", R, "YER", "2026-01-01"))
        assertEquals("and the cashbox counted exactly the 1,000 that came in", 100_000L, cashIn(bDb, Mode.BUSINESS))

        // The phone is closed and opened again: both figures are read from the reopened book.
        close()
        val (b2, b2Repo) = open(business, "business")
        assertEquals("after the restart the debt is still settled", 0L, b2Repo.balance(ali, R, "YER"))
        assertEquals("and the cashbox still shows the same 1,000", 100_000L, cashIn(b2, Mode.BUSINESS))

        // The merchant switches to the personal book: nothing of the shop is there.
        close()
        val (pDb, pRepo) = open(personal, "personal")
        pRepo.setupBusiness("بيت", "YE", listOf("YER")).ok()
        assertNull("the shop's customer is not in the personal book", pDb.ledgerDao().party(ali))
        assertEquals("and no shop payment is in it", 0L, snapshot(pDb).flow("PAYMENT", R, "YER", "2026-01-01"))
        assertEquals("so its cashbox has nothing in it", 0L, cashIn(pDb, Mode.PERSONAL))

        // Back to the shop: the day is where he left it.
        close()
        val (b3, b3Repo) = open(business, "business")
        assertEquals("the debt is still settled after the round trip", 0L, b3Repo.balance(ali, R, "YER"))
        assertEquals("and the cashbox still holds the same 1,000", 100_000L, cashIn(b3, Mode.BUSINESS))
        assertTrue("the shop's book still verifies its own chain", b3Repo.auditBroken() == null)
    }
}
