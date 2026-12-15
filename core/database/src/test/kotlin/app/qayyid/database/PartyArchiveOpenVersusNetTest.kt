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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Archiving a party is refused on what the screens read, not on the net.
 *
 * Every surface - the open-debt lists, the «ديون» total, the credit line, the customer count, the wallet - is built from the OPEN
 * amounts and the credit separately. The net is their difference, so a party whose open debt equals the credit he holds nets to
 * zero and used to be archived: both figures then left every screen while the rows stayed in the book.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartyArchiveOpenVersusNetTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val R = Side.RECEIVABLE
    private val P = Side.PAYABLE

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        now += 1000
    }

    @After fun tearDown() { db.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    /** The case: a debt of 1,000 with a payment of 1,000 that the merchant placed 400 of on that debt. 600 open, 600 credit, net zero. */
    @Test fun aCustomerWhoseOpenDebtEqualsHisCreditIsNotArchived() {
        val p = repo.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-01").ok(); now += 1000
        repo.recordPayment(p, R, "YER", Minor(1_000), "2026-12-02", allocs = mapOf(debt.id to Minor(400))).ok(); now += 1000

        assertEquals("the net is zero, which is why the old guard let this through", 0L, db.ledgerDao().balance(p, "RECEIVABLE", "YER"))
        val before = repo.walletState(p, Side.RECEIVABLE, "YER")
        assertEquals("600 still open", 600L, before.openDebts.sumOf { it.second })
        assertEquals("600 held as credit", 600L, before.total)

        val r = repo.deleteParty(p)
        assertTrue("archiving was allowed: $r", r is Result.Err)
        assertEquals(LedgerError.PartyHasBalance, (r as Result.Err).error)
        assertNull("the party is still active", db.ledgerDao().party(p)!!.archivedAt)
        // Nothing was changed by the refusal: both figures are still there, which is the whole point of refusing.
        val after = repo.walletState(p, Side.RECEIVABLE, "YER")
        assertEquals(600L, after.openDebts.sumOf { it.second })
        assertEquals(600L, after.total)
    }

    /** The same shape on the supplier side, because the rule is the side's, not the customer's. */
    @Test fun aSupplierWhoseOpenBillEqualsHisCreditIsNotArchived() {
        val s = repo.addParty("مورد", null, isCustomer = false, isSupplier = true).ok(); now += 1000
        val bill = repo.recordDebt(s, P, "YER", Minor(2_000), "2026-12-01").ok(); now += 1000
        repo.recordPayment(s, P, "YER", Minor(2_000), "2026-12-02", allocs = mapOf(bill.id to Minor(500))).ok(); now += 1000

        assertEquals(0L, db.ledgerDao().balance(s, "PAYABLE", "YER"))
        val r = repo.deleteParty(s)
        assertEquals(LedgerError.PartyHasBalance, (r as Result.Err).error)
        assertNull(db.ledgerDao().party(s)!!.archivedAt)
    }

    /** Nothing is refused for a party that really is settled: the guard must not turn every archive into a refusal. */
    @Test fun aFullySettledPartyIsStillArchived() {
        val p = repo.addParty("منتهي", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-01").ok(); now += 1000
        repo.recordPayment(p, R, "YER", Minor(1_000), "2026-12-02", allocs = mapOf(debt.id to Minor(1_000))).ok(); now += 1000

        val r = repo.deleteParty(p)
        assertTrue("a settled party must still be archivable: $r", r is Result.Ok)
        assertNotNull("archived", db.ledgerDao().party(p)!!.archivedAt)
        // and archiving twice is still a no-op rather than an error
        assertTrue(repo.deleteParty(p) is Result.Ok)
    }

    /**
     * The other half of the same class: a party a file leaves archived, with open equal to credit and so a net of zero, must still be
     * brought back to the lists. A reactivation decided on the net left him archived and his money on no screen at all.
     */
    @Test fun aPartyArchivedWithOpenEqualToCreditComesBackToTheLists() {
        val p = repo.addParty("مرتجع", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = repo.recordDebt(p, R, "YER", Minor(1_000), "2026-12-01").ok(); now += 1000
        repo.recordPayment(p, R, "YER", Minor(1_000), "2026-12-02", allocs = mapOf(debt.id to Minor(400))).ok(); now += 1000
        db.ledgerDao().archiveParty(p, now) // as a file from an older build left him

        val brought = repo.reactivateArchivedWithBalanceIds(null, "import")
        assertEquals(listOf(p), brought.map { it.first })
        assertNull("back on the lists", db.ledgerDao().party(p)!!.archivedAt)
    }

    /** Credit with nothing open nets negative, which the net guard already refused; it is here so the pair stays covered. */
    @Test fun aPartyHoldingOnlyCreditIsNotArchived() {
        val p = repo.addParty("دائن", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        repo.recordPayment(p, R, "YER", Minor(500), "2026-12-02").ok(); now += 1000

        val r = repo.deleteParty(p)
        assertEquals(LedgerError.PartyHasBalance, (r as Result.Err).error)
        assertNull(db.ledgerDao().party(p)!!.archivedAt)
    }
}
