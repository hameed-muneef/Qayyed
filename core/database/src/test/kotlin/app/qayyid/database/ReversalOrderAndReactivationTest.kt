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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Two rules the reversal path was missing (22 Dec 2026), held to the same standard as the future-date refusal: a state the app
 * refuses to create must not be reachable by typing a date, and a party that gets money back must not stay hidden from the lists.
 *
 * Both cases fail on the code before this change: the first accepted a reversal dated before its own payment, and the second left
 * the reactivated party archived with a balance no list showed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReversalOrderAndReactivationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val R = Side.RECEIVABLE
    private val today = LocalDate.parse("2026-12-20")
    private val todayMs = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { todayMs })
        repo.setupBusiness("متجر", "YE", listOf("YER")).ok()
    }

    @After fun tearDown() = db.close()

    @Test
    fun aReversalDatedBeforeItsPaymentIsRefusedAndNothingIsWritten() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val d = repo.recordDebt(p, R, "YER", Minor(10_000), "2026-12-10").ok()
        val pay = repo.recordPayment(p, R, "YER", Minor(4_000), "2026-12-12", allocs = mapOf(d.id to Minor(4_000))).ok()
        val before = db.ledgerDao().entryCount()
        val r = repo.reverse(pay.id, "2026-12-11")
        assertEquals(LedgerError.InvalidDate, (r as Result.Err).error)
        assertEquals("no row was written", before, db.ledgerDao().entryCount())
        assertEquals("and the balance is unchanged", 6_000L, repo.balance(p, R, "YER"))
    }

    @Test
    fun reversingThePaymentOfAnArchivedCustomerBringsHimBack() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val d = repo.recordDebt(p, R, "YER", Minor(5_000), "2026-12-10").ok()
        val pay = repo.recordPayment(p, R, "YER", Minor(5_000), "2026-12-12", allocs = mapOf(d.id to Minor(5_000))).ok()
        assertEquals(0L, repo.balance(p, R, "YER"))
        repo.deleteParty(p).ok()
        assertNotNull("the party is archived at zero", db.ledgerDao().party(p)!!.archivedAt)
        repo.reverse(pay.id, "2026-12-13").ok()
        assertEquals(5_000L, repo.balance(p, R, "YER"))
        assertNull("the money brought him back to the lists", db.ledgerDao().party(p)!!.archivedAt)
    }

    @Test
    fun editingThePaymentPastItsReversalIsRefused() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val d = repo.recordDebt(p, R, "YER", Minor(10_000), "2026-12-10").ok()
        val pay = repo.recordPayment(p, R, "YER", Minor(4_000), "2026-12-12", allocs = mapOf(d.id to Minor(4_000))).ok()
        repo.reverse(pay.id, "2026-12-13").ok()
        val r = repo.editEntryDate(pay.id, "2026-12-14")
        assertEquals(LedgerError.InvalidDate, (r as Result.Err).error)
        assertEquals("the payment keeps its date", "2026-12-12", db.ledgerDao().entry(pay.id)!!.entryDate)
    }

    @Test
    fun editingTheReversalBeforeItsPaymentIsRefused() {
        val p = repo.addParty("علي", "777", true, false).ok()
        val d = repo.recordDebt(p, R, "YER", Minor(10_000), "2026-12-10").ok()
        val pay = repo.recordPayment(p, R, "YER", Minor(4_000), "2026-12-12", allocs = mapOf(d.id to Minor(4_000))).ok()
        val rev = repo.reverse(pay.id, "2026-12-13").ok()
        val r = repo.editEntryDate(rev.id, "2026-12-11")
        assertEquals(LedgerError.InvalidDate, (r as Result.Err).error)
        assertEquals("the reversal keeps its date", "2026-12-13", db.ledgerDao().entry(rev.id)!!.entryDate)
    }
}
