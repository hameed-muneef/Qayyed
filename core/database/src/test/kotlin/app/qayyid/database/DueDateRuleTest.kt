package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * One rule for a due date, on every path that can set one.
 *
 * recordDebt refused a due date before the debt's own date. editEntryDate checked only that the new date was a valid ISO date,
 * so moving a debt past its own due date produced exactly the row the write path refuses: a state the merchant cannot create
 * but could reach by editing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DueDateRuleTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val R = Side.RECEIVABLE

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        now += 1000
    }

    @After fun tearDown() { db.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Test fun aDueDateBeforeTheDebtIsRefusedOnCreate() {
        val p = repo.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val r = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-14", due = "2026-12-13")
        assertEquals(LedgerError.InvalidDate, (r as Result.Err).error)
        assertEquals("nothing was written", 0, db.ledgerDao().allEntries().size)
    }

    @Test fun movingADebtsDatePastItsOwnDueDateIsRefusedAndTheRowIsUnchanged() {
        val p = repo.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-14", due = "2026-12-20").ok(); now += 1000

        val r = repo.editEntryDate(debt.id, "2026-12-25")
        assertEquals("the edit would leave the due date before the debt", LedgerError.InvalidDate, (r as Result.Err).error)
        assertEquals("the row kept its date", "2026-12-14", db.ledgerDao().entry(debt.id)!!.entryDate)
        // and a date that still fits is allowed, so the rule is not a wall
        assertTrue(repo.editEntryDate(debt.id, "2026-12-18") is Result.Ok)
        assertEquals("2026-12-18", db.ledgerDao().entry(debt.id)!!.entryDate)
    }

    @Test fun aDebtWithNoDueDateCanMoveFreely() {
        val p = repo.addParty("بلا موعد", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-14").ok(); now += 1000
        assertTrue(repo.editEntryDate(debt.id, "2027-06-01") is Result.Ok)
    }
}
