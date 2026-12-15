package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The book after a restart: close the database, reopen the same bytes, and read what the merchant would see.
 *
 * This is the case the whole promise rests on - the phone is closed mid-shift and opened the next morning - and an in-memory book cannot
 * prove it, because nothing in it survives a close. So the database here is a real file with the app's own triggers and migrations, and
 * every assertion is made through a repository built after the reopen, not against objects the first repository left in memory.
 *
 * The audit chain is asserted as a chain, not as a count: the same rows in the same order, each hash still linking to the row before it,
 * which is what a restart that wrote anything on open (a repair, a re-stamp, a migration that re-inserted a row) would break.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestartPersistenceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val R = Side.RECEIVABLE
    private var tick = 1_000L
    private var db: QayyidDatabase? = null
    private lateinit var file: File

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    /** A repository over the book as it stands on disk now, exactly as opening the app would make one. */
    private fun openBook(): LedgerRepository {
        db?.close()
        val opened = QayyidDatabaseFactory.fileForTests(ctx, file)
        db = opened
        return LedgerRepository(opened, clock = { TestClock.at(++tick) }, bookTag = "business")
    }

    @After fun tearDown() { db?.close() }

    @Test fun balanceAndAuditChainAndAReversedRowAllSurviveACloseAndReopen() {
        file = File(tmp.root, "restart-book.db")
        val first = openBook()
        first.setupBusiness("متجر الأمل", "YE", listOf("YER")).ok()
        val ali = first.addParty("علي", "777", true, false).ok()

        val debt = first.recordDebt(ali, R, "YER", Minor(100_000), "2026-01-01").ok() // 1,000.00 owed to the shop
        val pay = first.recordPayment(ali, R, "YER", Minor(40_000), "2026-01-02").ok() // 400.00 paid
        first.allocate(pay.id, debt.id, Minor(40_000)).ok()
        // A row that is written and then reversed before the close: it stays in the book, it just stops counting.
        val mistake = first.recordDebt(ali, R, "YER", Minor(25_000), "2026-01-03").ok()
        first.reverse(mistake.id, "2026-01-04", "خطأ في الإدخال").ok()

        val balanceBefore = first.balance(ali, R, "YER")
        val statementBefore = first.statement(ali, R, "YER", "2026-01-01", "2026-12-31")
        val chainBefore = db!!.ledgerDao().auditAll()
        val entriesBefore = db!!.ledgerDao().allEntries().map { it.id to it.type }
        assertNull("the chain is intact before the close", first.auditBroken())
        assertTrue("the book really has a chain to protect", chainBefore.size >= 6)

        val reopened = openBook()

        assertEquals("the balance is the same after the restart", balanceBefore, reopened.balance(ali, R, "YER"))
        assertEquals("1,000 owed less 400 paid, and the reversed row counts for nothing", 60_000L, reopened.balance(ali, R, "YER"))
        assertEquals("the statement's opening and period effect are the same", statementBefore, reopened.statement(ali, R, "YER", "2026-01-01", "2026-12-31"))
        assertEquals("every entry is still there, in the same order, with the same type", entriesBefore, db!!.ledgerDao().allEntries().map { it.id to it.type })
        assertNotNull("the reversed row still exists", db!!.ledgerDao().entry(mistake.id))
        assertTrue("and it is still marked reversed", db!!.ledgerDao().isReversed(mistake.id))
        val reversal = db!!.ledgerDao().allEntries().firstOrNull { it.reversesEntryId == mistake.id }
        assertNotNull("the reversal row that cancelled it survived too", reversal)
        assertEquals("and it is still a reversal, not re-typed by anything on open", "REVERSAL", reversal!!.type)

        val chainAfter = db!!.ledgerDao().auditAll()
        assertNull("the chain still verifies after the restart", reopened.auditBroken())
        assertEquals("no audit row was added or lost by opening the book", chainBefore.size, chainAfter.size)
        assertEquals(
            "every audit row is the same row: same sequence, same hash, same link to the row before it",
            chainBefore.map { listOf(it.seq, it.at, it.action, it.hash.toList(), it.prevHash.toList()) },
            chainAfter.map { listOf(it.seq, it.at, it.action, it.hash.toList(), it.prevHash.toList()) },
        )
    }

    @Test fun theRestartedBookStillRefusesASecondReversalAndKeepsItsChain() {
        file = File(tmp.root, "restart-refusal.db")
        val first = openBook()
        first.setupBusiness("متجر الأمل", "YE", listOf("YER")).ok()
        val ali = first.addParty("علي", "777", true, false).ok()
        val debt = first.recordDebt(ali, R, "YER", Minor(50_000), "2026-01-01").ok()
        first.reverse(debt.id, "2026-01-02", "خطأ").ok()
        val chainBefore = db!!.ledgerDao().auditAll()

        val reopened = openBook()

        // The refusal is the domain's own, not a raw SQLite unique-index error, which is what a restart used to turn it into.
        val second = reopened.reverse(debt.id, "2026-01-03", "مرة ثانية")
        assertTrue("a second reversal is refused", second is Result.Err)
        assertEquals(LedgerError.AlreadyReversed, (second as Result.Err).error)
        assertEquals("and the refusal wrote nothing", chainBefore.size, db!!.ledgerDao().auditAll().size)
        assertNull("the chain is intact", reopened.auditBroken())
    }
}
